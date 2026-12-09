/* Shared helpers: theme, REST client, toasts. No frameworks. */
'use strict';

/* ---------- Theme (the ONLY thing stored in localStorage) ---------- */
const Theme = (() => {
  const KEY = 'et.theme';
  function read() {
    try { return localStorage.getItem(KEY); } catch (e) { return null; }
  }
  function apply(theme) {
    document.documentElement.setAttribute('data-theme', theme);
  }
  function current() {
    return read() || (window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');
  }
  function toggle() {
    const next = document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
    apply(next);
    try { localStorage.setItem(KEY, next); } catch (e) { /* storage unavailable: theme still applies for this page */ }
    return next;
  }
  apply(current()); // runs immediately (script is loaded in <head>) so there is no theme flash
  return { toggle, apply, current };
})();

/* ---------- Tenant selection (per-tab sessionStorage; backend re-validates on every request) ---------- */
const TenantStore = {
  get() {
    try {
      const id = sessionStorage.getItem('et.tenantId');
      return id ? { tenantId: id, tenantName: sessionStorage.getItem('et.tenantName') || '', role: sessionStorage.getItem('et.role') || '' } : null;
    } catch (e) { return null; }
  },
  set(t) {
    try {
      sessionStorage.setItem('et.tenantId', t.tenantId);
      sessionStorage.setItem('et.tenantName', t.tenantName || '');
      sessionStorage.setItem('et.role', t.role || '');
    } catch (e) { /* ignore */ }
  },
  clear() {
    try { ['et.tenantId', 'et.tenantName', 'et.role'].forEach((k) => sessionStorage.removeItem(k)); } catch (e) { /* ignore */ }
  }
};

/* ---------- REST client ---------- */
class ApiError extends Error {
  constructor(status, code, message, fieldErrors) {
    super(message);
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors || null;
  }
}

const Api = (() => {
  function cookie(name) {
    const m = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'));
    return m ? decodeURIComponent(m[1]) : null;
  }

  async function request(method, path, body, opts) {
    const o = Object.assign({ tenant: false, redirectOn401: true }, opts || {});
    const headers = { Accept: 'application/json' };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const xsrf = cookie('XSRF-TOKEN');
    if (xsrf && method !== 'GET') headers['X-XSRF-TOKEN'] = xsrf;
    if (o.tenant) {
      const t = TenantStore.get();
      if (!t) { window.location.href = 'login.html?select=1'; throw new ApiError(400, 'NO_TENANT', 'No workspace selected.'); }
      headers['X-Tenant-ID'] = t.tenantId;
    }
    let res;
    try {
      res = await fetch(path, {
        method, headers, credentials: 'same-origin',
        body: body !== undefined ? JSON.stringify(body) : undefined
      });
    } catch (e) {
      throw new ApiError(0, 'NETWORK', 'Cannot reach the server. Check your connection and try again.');
    }
    let payload = null;
    try { payload = await res.json(); } catch (e) { /* non-JSON body */ }
    if (res.ok) return payload;
    if (res.status === 401 && o.redirectOn401) {
      TenantStore.clear();
      window.location.href = 'login.html';
    }
    const message = (payload && payload.message) || 'Something went wrong. Please try again.';
    throw new ApiError(res.status, payload && payload.error, message, payload && payload.fieldErrors);
  }

  return {
    get: (p, o) => request('GET', p, undefined, o),
    post: (p, b, o) => request('POST', p, b === undefined ? {} : b, o),
    del: (p, o) => request('DELETE', p, undefined, o)
  };
})();

/* ---------- Toasts (textContent only: never inject server text as HTML) ---------- */
const Toast = {
  show(message, type) {
    let host = document.getElementById('toasts');
    if (!host) { host = document.createElement('div'); host.id = 'toasts'; host.setAttribute('aria-live', 'polite'); document.body.appendChild(host); }
    const el = document.createElement('div');
    el.className = 'toast toast-' + (type || 'info');
    el.setAttribute('role', type === 'error' ? 'alert' : 'status');
    el.textContent = message;
    host.appendChild(el);
    setTimeout(() => el.classList.add('toast-hide'), 3500);
    setTimeout(() => el.remove(), 4000);
  },
  success(m) { Toast.show(m, 'success'); },
  error(m) { Toast.show(m, 'error'); }
};
