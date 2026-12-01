/* Login, registration and workspace selection. Server text is only ever written with textContent. */
'use strict';

(() => {
  const page = document.body.dataset.page;
  const themeBtn = document.getElementById('themeToggle');
  if (themeBtn) themeBtn.addEventListener('click', Theme.toggle);

  function setBusy(btn, busy, label) {
    btn.disabled = busy;
    btn.textContent = busy ? 'Please wait…' : label;
  }
  function clearErrors(form) {
    form.querySelectorAll('[data-error-for]').forEach((e) => { e.textContent = ''; });
    form.querySelectorAll('input').forEach((i) => i.removeAttribute('aria-invalid'));
  }
  function fieldError(form, name, msg) {
    const slot = form.querySelector('[data-error-for="' + name + '"]');
    const input = form.elements[name];
    if (slot) slot.textContent = msg;
    if (input) input.setAttribute('aria-invalid', 'true');
  }
  function showAlert(el, msg, ok) {
    el.textContent = msg;
    el.classList.toggle('ok', !!ok);
    el.hidden = false;
  }
  function applyServerErrors(form, err) {
    if (err.fieldErrors) Object.entries(err.fieldErrors).forEach(([f, m]) => fieldError(form, f, m));
  }
  const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

  /* ---------------- Register ---------------- */
  if (page === 'register') {
    const form = document.getElementById('registerForm');
    const alertBox = document.getElementById('registerAlert');
    const btn = document.getElementById('registerBtn');
    form.addEventListener('submit', async (ev) => {
      ev.preventDefault();
      clearErrors(form); alertBox.hidden = true;
      const v = Object.fromEntries(new FormData(form).entries());
      let bad = false;
      if (!v.fullName.trim()) { fieldError(form, 'fullName', 'Full name is required'); bad = true; }
      if (!EMAIL_RE.test(v.email.trim())) { fieldError(form, 'email', 'Enter a valid email address'); bad = true; }
      if (v.password.length < 8 || v.password.length > 72) { fieldError(form, 'password', 'Password must be 8 to 72 characters'); bad = true; }
      if (v.fullName.trim().length < 2) { fieldError(form, 'fullName', 'Name must be at least 2 characters'); bad = true; }
      if (bad) return;
      setBusy(btn, true, 'Create account');
      try {
        await Api.post('/api/auth/register', v, { redirectOn401: false });
        showAlert(alertBox, 'Account created! Redirecting to sign in…', true);
        form.reset();
        setTimeout(() => { window.location.href = 'login.html'; }, 1200);
      } catch (e) {
        applyServerErrors(form, e);
        showAlert(alertBox, e.message);
        setBusy(btn, false, 'Create account');
      }
      if (!alertBox.classList.contains('ok')) setBusy(btn, false, 'Create account');
    });
    return;
  }

  /* ---------------- Login ---------------- */
  const loginForm = document.getElementById('loginForm');
  const loginAlert = document.getElementById('loginAlert');
  const loginBtn = document.getElementById('loginBtn');

  function enterApp(t) {
    TenantStore.set(t);
    window.location.href = 'index.html';
  }

  loginForm.addEventListener('submit', async (ev) => {
    ev.preventDefault();
    clearErrors(loginForm); loginAlert.hidden = true;
    const v = Object.fromEntries(new FormData(loginForm).entries());
    let bad = false;
    if (!EMAIL_RE.test(v.email.trim())) { fieldError(loginForm, 'email', 'Enter a valid email address'); bad = true; }
    if (!v.password) { fieldError(loginForm, 'password', 'Password is required'); bad = true; }
    if (bad) return;
    setBusy(loginBtn, true, 'Sign in');
    try {
      const res = await Api.post('/api/auth/login', v, { redirectOn401: false });
      if (res.data.selectedTenant) { enterApp(res.data.selectedTenant); return; }
      showAlert(loginAlert, 'Your account is not ready yet. Please try again in a moment or contact support.');
    } catch (e) {
      showAlert(loginAlert, e.message);
      applyServerErrors(loginForm, e);
    }
    setBusy(loginBtn, false, 'Sign in');
  });

  // Already signed in (valid cookie)? Skip the form.
  (async () => {
    try {
      await Api.get('/api/auth/me', { redirectOn401: false });
      const res = await Api.get('/api/auth/tenants');
      const active = res.data.find((t) => t.status === 'ACTIVE');
      if (active) enterApp(active);
    } catch (e) { /* not signed in: show the login form */ }
  })();
})();
