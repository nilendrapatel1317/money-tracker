/* Trash: trashed expenses grouped by month, with days-left chip, restore and delete-forever. */
'use strict';

(() => {
  const rupee = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' });
  const $ = (id) => document.getElementById(id);
  const groupsEl = $('trashGroups'), emptyEl = $('emptyState'), loader = $('loader');
  const dlg = $('confirmDialog');
  const requestedType = new URLSearchParams(window.location.search).get('type');
  const expenseType = requestedType === 'DIET' ? 'DIET' : 'DAILY';
  const categoryLabel = expenseType === 'DIET' ? 'Diet' : 'Daily';

  function withExpenseType(path) {
    return path + (path.includes('?') ? '&' : '?') + 'type=' + encodeURIComponent(expenseType);
  }

  function monthLabel(iso) {
    const [y, m] = iso.split('-').map(Number);
    return new Date(y, m - 1, 1).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' });
  }
  function dateLabel(iso) {
    const [y, m, d] = iso.split('-').map(Number);
    return new Date(y, m - 1, d).toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric' });
  }

  function confirmAction(title, text) {
    return new Promise((resolve) => {
      $('confirmTitle').textContent = title;
      $('confirmText').textContent = text;
      const done = (v) => {
        $('confirmOk').removeEventListener('click', ok);
        $('confirmCancel').removeEventListener('click', no);
        dlg.removeEventListener('close', no);
        if (dlg.open) dlg.close();
        resolve(v);
      };
      const ok = () => done(true), no = () => done(false);
      $('confirmOk').addEventListener('click', ok);
      $('confirmCancel').addEventListener('click', no);
      dlg.addEventListener('close', no);
      dlg.showModal();
    });
  }

  function handleError(e) {
    if (e.status === 403 && (e.code === 'TENANT_ACCESS_DENIED' || e.code === 'TENANT_NOT_ACTIVE')) {
      TenantStore.clear();
      window.location.href = 'login.html';
      return;
    }
    Toast.error(e.message);
  }

  function row(e) {
    const tr = document.createElement('tr');
    const cell = (cls, label) => { const td = document.createElement('td'); if (cls) td.className = cls; td.dataset.label = label; return td; };
    const d = cell('desc', 'Description'); d.textContent = e.description;
    const dt = cell('', 'Date'); dt.textContent = dateLabel(e.expenseDate);
    const am = cell('amount', 'Amount'); am.textContent = rupee.format(e.amount);
    const left = cell('', 'Deletes in');
    const chip = document.createElement('span');
    chip.className = 'chip' + (e.daysRemaining <= 3 ? ' chip-warn' : '');
    chip.textContent = e.daysRemaining + (e.daysRemaining === 1 ? ' day left' : ' days left');
    left.appendChild(chip);
    const act = cell('actions', '');
    const wrap = document.createElement('div');
    wrap.className = 'trash-actions';
    const restore = document.createElement('button');
    restore.type = 'button'; restore.className = 'btn btn-sm'; restore.textContent = 'Restore';
    restore.addEventListener('click', () => restoreItem(e));
    const del = document.createElement('button');
    del.type = 'button'; del.className = 'btn btn-sm btn-danger'; del.textContent = 'Delete';
    del.setAttribute('aria-label', 'Delete permanently: ' + e.description);
    del.addEventListener('click', () => deleteItem(e));
    wrap.append(restore, del);
    act.appendChild(wrap);
    tr.append(d, dt, am, left, act);
    return tr;
  }

  function render(items) {
    groupsEl.replaceChildren();
    emptyEl.hidden = items.length > 0;
    const groups = new Map(); // API is sorted newest first, so insertion order = newest month first
    items.forEach((e) => {
      const key = e.expenseDate.slice(0, 7);
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(e);
    });
    groups.forEach((list, key) => {
      const section = document.createElement('section');
      section.className = 'card trash-group';
      const h = document.createElement('h2');
      h.className = 'trash-month';
      h.textContent = monthLabel(key);
      const table = document.createElement('table');
      const thead = document.createElement('thead');
      const hr = document.createElement('tr');
      ['Description', 'Date', 'Amount', 'Deletes in', ''].forEach((t, i) => {
        const th = document.createElement('th');
        th.textContent = t;
        if (i === 2) th.className = 'amount';
        if (i === 4) th.className = 'actions';
        hr.appendChild(th);
      });
      thead.appendChild(hr);
      const tbody = document.createElement('tbody');
      list.forEach((e) => tbody.appendChild(row(e)));
      table.append(thead, tbody);
      section.append(h, table);
      groupsEl.appendChild(section);
    });
  }

  async function load() {
    loader.hidden = false;
    try {
      render((await Api.get(withExpenseType('/api/expenses/trash'), { tenant: true })).data);
    } catch (e) { handleError(e); } finally { loader.hidden = true; }
  }

  async function restoreItem(e) {
    try {
      await Api.post(withExpenseType('/api/expenses/' + encodeURIComponent(e.id) + '/restore'), {}, { tenant: true });
      Toast.success('Expense restored');
      await load();
    } catch (err) { handleError(err); }
  }

  async function deleteItem(e) {
    const ok = await confirmAction('Delete permanently?', '“' + e.description + '” (' + rupee.format(e.amount) + ') will be removed from Trash and can no longer be restored.');
    if (!ok) return;
    try {
      await Api.del(withExpenseType('/api/expenses/trash/' + encodeURIComponent(e.id)), { tenant: true });
      Toast.success('Expense deleted');
      await load();
    } catch (err) { handleError(err); }
  }

  $('themeToggle').addEventListener('click', Theme.toggle);
  $('trashTitle').textContent = categoryLabel + ' Expense Trash';
  $('backToExpenses').href = withExpenseType('index.html');
  $('backToExpenses').title = 'Back to ' + categoryLabel.toLowerCase() + ' expenses';
  $('backToExpenses').setAttribute('aria-label', 'Back to ' + categoryLabel.toLowerCase() + ' expenses');
  document.title = categoryLabel + ' Expense Trash · Expense Tracker';
  $('logoutBtn').addEventListener('click', async () => {
    TenantStore.clear();
    try { await Api.post('/api/auth/logout', undefined, { redirectOn401: false }); } catch (e) { /* ignore */ }
    window.location.href = 'login.html';
  });

  if (!TenantStore.get()) { window.location.href = 'login.html'; return; }
  load();
})();
