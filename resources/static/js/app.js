/* Expense dashboard. All data comes from the REST API; nothing but the theme is persisted in the browser. */
'use strict';

(() => {
  const rupee = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' });
  const $ = (id) => document.getElementById(id);
  const requestedType = new URLSearchParams(window.location.search).get('type');
  const pageType = requestedType === 'DIET' ? 'DIET' : 'DAILY';
  const pageLabel = pageType === 'DIET' ? 'Diet' : 'Daily';

  const els = {
    tenantName: $('tenantName'), today: $('todayLabel'), pageTitle: $('pageTitle'),
    menu: $('headerMenu'), menuToggle: $('headerMenuToggle'), dailyLink: $('dailyExpenseLink'),
    dietLink: $('dietExpenseLink'), trashLink: $('trashLink'), dietToggle: $('dietExpenseToggle'),
    addTitle: $('addTitle'),
    sumMonth: $('sumMonth'), sumTotal: $('sumTotal'),
    totalToggle: $('toggleTotalVisibility'), totalVisibleIcon: $('totalVisibleIcon'), totalHiddenIcon: $('totalHiddenIcon'),
    form: $('expenseForm'), addBtn: $('addBtn'), month: $('monthPicker'), body: $('expenseBody'), table: $('expenseTable'),
    exportPdf: $('exportPdfBtn'),
    pdfReport: $('pdfReport'), pdfUserName: $('pdfUserName'), pdfTotal: $('pdfTotal'), pdfBody: $('pdfExpenseBody'),
    pdfTableTotal: $('pdfTableTotal'),
    empty: $('emptyState'), loader: $('loader'), clearAll: $('clearAllBtn'), logout: $('logoutBtn'),
    dialog: $('confirmDialog'), confirmTitle: $('confirmTitle'), confirmText: $('confirmText'), confirmOk: $('confirmOk'), confirmCancel: $('confirmCancel')
  };

  let isAdmin = false;
  let loadSeq = 0;
  let currentExpenses = [];
  let currentSummary = null;
  let isTotalHidden = false;

  function currentMonthValue() {
    const d = new Date();
    return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0');
  }
  function withPageType(path) {
    return path + (path.includes('?') ? '&' : '?') + 'type=' + encodeURIComponent(pageType);
  }
  function monthLabel(ym) {
    const [y, m] = ym.split('-').map(Number);
    return new Date(y, m - 1, 1).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' });
  }
  function dateLabel(iso) {
    const [y, m, d] = iso.split('-').map(Number);
    return new Date(y, m - 1, d).toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric' });
  }

  function confirmAction({ title, text, okLabel }) {
    return new Promise((resolve) => {
      els.confirmTitle.textContent = title;
      els.confirmText.textContent = text;
      els.confirmOk.textContent = okLabel;
      const done = (value) => {
        els.confirmOk.removeEventListener('click', onOk);
        els.confirmCancel.removeEventListener('click', onCancel);
        els.dialog.removeEventListener('close', onCancel);
        if (els.dialog.open) els.dialog.close();
        resolve(value);
      };
      const onOk = () => done(true);
      const onCancel = () => done(false);
      els.confirmOk.addEventListener('click', onOk);
      els.confirmCancel.addEventListener('click', onCancel);
      els.dialog.addEventListener('close', onCancel);
      els.dialog.showModal();
    });
  }

  function setLoading(on) { els.loader.hidden = !on; }

  function renderTotal() {
    els.sumTotal.textContent = isTotalHidden
      ? '₹ ----.--'
      : currentSummary ? rupee.format(currentSummary.totalAmount) : '–';
    els.totalVisibleIcon.hidden = isTotalHidden;
    els.totalHiddenIcon.hidden = !isTotalHidden;
    const label = isTotalHidden ? 'Show monthly total' : 'Hide monthly total';
    els.totalToggle.setAttribute('aria-label', label);
    els.totalToggle.title = label;
  }

  function render(expenses) {
    els.body.replaceChildren();
    els.empty.hidden = expenses.length > 0;
    els.table.hidden = expenses.length === 0;
    expenses.forEach((e) => {
      const tr = document.createElement('tr');
      const cell = (cls, label, text) => {
        const td = document.createElement('td');
        if (cls) td.className = cls;
        td.dataset.label = label;
        td.textContent = text;
        return td;
      };
      tr.appendChild(cell('desc', 'Description', e.description));
      tr.appendChild(cell('date', 'Date', dateLabel(e.expenseDate)));
      tr.appendChild(cell('amount', 'Amount', rupee.format(e.amount)));
      const actions = document.createElement('td');
      actions.className = 'actions';
      const del = document.createElement('button');
      del.type = 'button';
      del.className = 'btn btn-danger btn-icon';
      del.setAttribute('aria-label', 'Delete expense ' + e.description);
      del.title = 'Delete expense';
      const deleteIcon = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
      deleteIcon.setAttribute('viewBox', '0 0 24 24');
      deleteIcon.setAttribute('aria-hidden', 'true');
      const deletePath = document.createElementNS('http://www.w3.org/2000/svg', 'path');
      deletePath.setAttribute('d', 'M3 6h18M8 6V4h8v2M6 6l1 14h10l1-14M10 11v6M14 11v6');
      deleteIcon.appendChild(deletePath);
      del.appendChild(deleteIcon);
      del.addEventListener('click', () => deleteExpense(e));
      actions.appendChild(del);
      tr.appendChild(actions);
      els.body.appendChild(tr);
    });
  }

  async function load() {
    const month = els.month.value || currentMonthValue();
    const seq = ++loadSeq;
    setLoading(true);
    els.exportPdf.disabled = true;
    try {
      const q = '?type=' + encodeURIComponent(pageType) + '&month=' + encodeURIComponent(month);
      const [list, summary] = await Promise.all([
        Api.get('/api/expenses' + q, { tenant: true }),
        Api.get('/api/expenses/summary' + q, { tenant: true })
      ]);
      if (seq !== loadSeq) return; // a newer request superseded this one
      currentExpenses = list.data;
      currentSummary = summary.data;
      render(list.data);
      els.sumMonth.textContent = monthLabel(summary.data.month);
      renderTotal();
      els.exportPdf.disabled = false;
    } catch (e) {
      handleError(e);
    } finally {
      if (seq === loadSeq) setLoading(false);
    }
  }

  function handleError(e) {
    if (e.status === 403 && (e.code === 'TENANT_ACCESS_DENIED' || e.code === 'TENANT_NOT_ACTIVE')) {
      Toast.error(e.message);
      TenantStore.clear();
      setTimeout(() => { window.location.href = 'login.html'; }, 1200);
      return;
    }
    Toast.error(e.message);
  }

  async function deleteExpense(e) {
    const ok = await confirmAction({ title: 'Move to Trash?', text: '“' + e.description + '” (' + rupee.format(e.amount) + ') will be moved to Trash. You can restore it within 30 days.', okLabel: 'Move to Trash' });
    if (!ok) return;
    try {
      await Api.del(withPageType('/api/expenses/' + encodeURIComponent(e.id)), { tenant: true });
      Toast.success('Moved to Trash');
      await load();
    } catch (err) { handleError(err); }
  }

  async function clearAll() {
    const ok = await confirmAction({
      title: 'Clear all ' + pageLabel.toLowerCase() + ' expenses?',
      text: 'Every ' + pageLabel + ' expense, across all months, will be moved to Trash. You can restore items within 30 days.',
      okLabel: 'Move all to Trash'
    });
    if (!ok) return;
    try {
      const res = await Api.del(withPageType('/api/expenses'), { tenant: true });
      Toast.success(res.data.trashedCount + ' expense(s) moved to Trash');
      await load();
    } catch (err) { handleError(err); }
  }

  function exportPdf() {
    if (!currentSummary) {
      Toast.error('Expense data is not ready to export. Please try again.');
      return;
    }
    const userName = els.tenantName.textContent.trim();
    if (!userName || userName === '…') {
      Toast.error('User details are not ready to export. Please try again.');
      return;
    }

    els.pdfUserName.textContent = userName;
    els.pdfTotal.textContent = 'Total ' + pageLabel.toLowerCase() + ' expenses of ' + monthLabel(currentSummary.month) + ' : '
      + rupee.format(currentSummary.totalAmount);
    els.pdfTableTotal.textContent = rupee.format(currentSummary.totalAmount);
    els.pdfBody.replaceChildren();
    currentExpenses.forEach((expense) => {
      const row = document.createElement('tr');
      [expense.description, dateLabel(expense.expenseDate), rupee.format(expense.amount)].forEach((value, index) => {
        const cell = document.createElement('td');
        cell.textContent = value;
        if (index === 2) cell.className = 'amount';
        row.appendChild(cell);
      });
      els.pdfBody.appendChild(row);
    });
    if (currentExpenses.length === 0) {
      const row = document.createElement('tr');
      const cell = document.createElement('td');
      cell.colSpan = 2;
      cell.textContent = 'No expenses for this month';
      row.appendChild(cell);
      els.pdfBody.appendChild(row);
    }

    const previousTitle = document.title;
    document.title = pageLabel.toLowerCase() + '-expenses-' + currentSummary.month;
    els.pdfReport.setAttribute('aria-hidden', 'false');
    window.addEventListener('afterprint', () => {
      els.pdfReport.setAttribute('aria-hidden', 'true');
      document.title = previousTitle;
    }, { once: true });

    try {
      window.print();
    } catch (err) {
      els.pdfReport.setAttribute('aria-hidden', 'true');
      document.title = previousTitle;
      console.error('PDF print failed:', err);
      Toast.error('Could not open the print dialog. Please try again.');
    }
  }

  function clearFieldErrors() {
    els.form.querySelectorAll('[data-error-for]').forEach((s) => { s.textContent = ''; });
    els.form.querySelectorAll('input').forEach((i) => i.removeAttribute('aria-invalid'));
  }
  function fieldError(name, msg) {
    els.form.querySelector('[data-error-for="' + name + '"]').textContent = msg;
    els.form.elements[name].setAttribute('aria-invalid', 'true');
  }

  els.form.addEventListener('submit', async (ev) => {
    ev.preventDefault();
    clearFieldErrors();
    const description = els.form.elements.description.value.trim();
    const raw = els.form.elements.amount.value;
    const amount = Number(raw);
    let bad = false;
    if (!description) { fieldError('description', 'Description is required'); bad = true; }
    if (!raw || !(amount >= 0.01)) { fieldError('amount', 'Enter an amount of at least 0.01'); bad = true; }
    else if (!/^\d+(\.\d{1,2})?$/.test(raw)) { fieldError('amount', 'Use at most 2 decimal places'); bad = true; }
    if (bad) return;
    els.addBtn.disabled = true;
    try {
      // No date is sent: the backend stamps today's date, even while a previous month is being viewed.
      const expenseType = els.dietToggle.checked ? 'DIET' : 'DAILY';
      await Api.post('/api/expenses', { description, amount, expenseType }, { tenant: true });
      els.form.reset();
      els.dietToggle.checked = pageType === 'DIET';
      if (expenseType === pageType) {
        Toast.success(pageLabel + ' expense added');
      } else {
        const destination = expenseType === 'DIET' ? 'Diet' : 'Daily';
        Toast.success('Added to ' + destination + ' Expenses. Switch views to see it.');
      }
      if (els.month.value !== currentMonthValue()) Toast.show('Saved under today\'s date, in the current month.', 'info');
      await load();
    } catch (e) {
      if (e.fieldErrors) Object.entries(e.fieldErrors).forEach(([f, m]) => { if (els.form.elements[f]) fieldError(f, m); });
      handleError(e);
    } finally {
      els.addBtn.disabled = false;
    }
  });

  els.month.addEventListener('change', () => {
    if (!els.month.value) els.month.value = currentMonthValue();
    load();
  });
  els.totalToggle.addEventListener('click', () => {
    isTotalHidden = !isTotalHidden;
    renderTotal();
  });
  function setMenuOpen(open) {
    els.menu.hidden = !open;
    els.menuToggle.setAttribute('aria-expanded', String(open));
  }
  els.menuToggle.addEventListener('click', () => setMenuOpen(els.menu.hidden));
  els.menu.addEventListener('click', () => setMenuOpen(false));
  document.addEventListener('click', (ev) => {
    if (!els.menu.hidden && !els.menu.contains(ev.target) && !els.menuToggle.contains(ev.target)) {
      setMenuOpen(false);
    }
  });
  document.addEventListener('keydown', (ev) => {
    if (ev.key === 'Escape' && !els.menu.hidden) {
      setMenuOpen(false);
      els.menuToggle.focus();
    }
  });
  els.clearAll.addEventListener('click', clearAll);
  els.exportPdf.addEventListener('click', exportPdf);
  $('themeToggle').addEventListener('click', Theme.toggle);
  els.logout.addEventListener('click', async () => {
    TenantStore.clear();
    try { await Api.post('/api/auth/logout', undefined, { redirectOn401: false }); } catch (e) { /* ignore */ }
    window.location.href = 'login.html';
  });

  async function init() {
    els.pageTitle.textContent = pageLabel + ' Expense';
    els.addTitle.textContent = 'Add ' + pageLabel + ' expense';
    els.addBtn.textContent = 'Add ' + pageLabel + ' Expense';
    els.clearAll.title = 'Clear all ' + pageLabel.toLowerCase() + ' expenses';
    els.clearAll.setAttribute('aria-label', els.clearAll.title);
    els.dietToggle.checked = pageType === 'DIET';
    (pageType === 'DIET' ? els.dietLink : els.dailyLink).setAttribute('aria-current', 'page');
    els.trashLink.href = withPageType('trash.html');
    document.title = pageLabel + ' Expense · Expense Tracker';
    els.today.textContent = new Date().toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' });
    els.month.value = currentMonthValue(); // current month by default
    if (!TenantStore.get()) { window.location.href = 'login.html'; return; }
    try {
      // Server-side validation of identity + membership + status, and the source of truth for name/role.
      const sel = await Api.post('/api/auth/select-tenant', { tenantId: TenantStore.get().tenantId });
      TenantStore.set(sel.data);
      const me = await Api.get('/api/auth/me');
      els.tenantName.textContent = me.data.user.fullName; // the user's name is shown; no workspace concept in the UI
      isAdmin = sel.data.role === 'TENANT_ADMIN';
      els.clearAll.hidden = !isAdmin;
    } catch (e) {
      if (e.status === 403 || e.status === 400) { TenantStore.clear(); window.location.href = 'login.html'; }
      return;
    }
    await load();
  }
  init();
})();
