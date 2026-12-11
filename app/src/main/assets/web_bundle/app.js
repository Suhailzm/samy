(function () {
  "use strict";

  var PAGE_SIZE = 25;
  var STAGE_FILTERS = [
    { key: "", countKey: "ALL", label: "Sab" },
    { key: "EDITING_CHAL_RAHI_HAI", countKey: "EDITING_CHAL_RAHI_HAI", label: "Editing chal rahi hai" },
    { key: "EDITED", countKey: "EDITED", label: "Edited" },
    { key: "CLIENT_KO_BHEJA", countKey: "CLIENT_KO_BHEJA", label: "Client ko bheja" },
    { key: "CLIENT_NE_CHANGES_DIYE", countKey: "CLIENT_NE_CHANGES_DIYE", label: "Client ne changes diye" },
    { key: "CHANGES_HO_GAYE", countKey: "CHANGES_HO_GAYE", label: "Changes ho gaye" },
    { key: "PROJECT_CLOSE", countKey: "PROJECT_CLOSE", label: "Project close" }
  ];

  var MONTH_NAMES = [
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December"
  ];
  var state = null;
  var accountMenuOpen = false;
  var activeModal = null; // { type: 'project'|'shoot'|'payment'|'workflow'|'backup_restore'|'confirm_delete', ... }
  var expandedHistoryIds = {};
  var limits = { edited: PAGE_SIZE, general: PAGE_SIZE, shoots: PAGE_SIZE, payments: PAGE_SIZE };
  var lastSearchKey = "";
  var pricingListExpanded = false;
  var pickerYearOverride = 0;

  function native() {
    return window.SamygrapherNative || null;
  }

  function escapeHtml(value) {
    if (value === null || value === undefined) return "";
    return String(value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function syncModalBackState() {
    var hasOverlay = Boolean(activeModal) || accountMenuOpen;
    if (native() && typeof native().setModalOpen === "function") {
      native().setModalOpen(hasOverlay);
    }
  }

  function closeOverlays() {
    var had = Boolean(activeModal) || accountMenuOpen;
    activeModal = null;
    accountMenuOpen = false;
    syncModalBackState();
    renderModal();
    renderAccountMenu();
    return had;
  }

  function getTodayIso() {
    if (state && state.todayIso) return state.todayIso;
    var d = new Date();
    return d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0") + "-" + String(d.getDate()).padStart(2, "0");
  }

  function getNowTime24() {
    if (state && state.nowTime24) return state.nowTime24;
    var d = new Date();
    return String(d.getHours()).padStart(2, "0") + ":" + String(d.getMinutes()).padStart(2, "0");
  }

  function findProjectById(id) {
    if (!state) return null;
    var list = (state.commonEditedProjects || []).concat(state.generalProjects || []);
    for (var i = 0; i < list.length; i++) {
      if (list[i].id === id) return list[i];
    }
    return null;
  }

  function findShootById(id) {
    if (!state) return null;
    var list = state.filteredShoots || [];
    for (var i = 0; i < list.length; i++) {
      if (list[i].id === id) return list[i];
    }
    return null;
  }

  function findPaymentById(id) {
    if (!state) return null;
    var list = state.filteredPayments || [];
    for (var i = 0; i < list.length; i++) {
      if (list[i].id === id) return list[i];
    }
    return null;
  }

  function renderProjectCard(p, isEditedSection) {
    var histOpen = Boolean(expandedHistoryIds[p.id]);
    var metaParts = [];
    metaParts.push('<span class="meta-item">Qty: <strong>' + escapeHtml(p.quantity) + "</strong></span>");
    if (isEditedSection && p.editedDisplay) {
      metaParts.push('<span class="meta-item">Edited: <strong>' + escapeHtml(p.editedDisplay) + "</strong></span>");
    } else {
      metaParts.push('<span class="meta-item">Edit date: <strong>' + escapeHtml(p.editDateDisplay) + "</strong></span>");
      if (p.editedDisplay) {
        metaParts.push('<span class="meta-item">Edited: <strong>' + escapeHtml(p.editedDisplay) + "</strong></span>");
      }
    }
    if (p.sentToClientDisplay) {
      metaParts.push('<span class="meta-item">Bheja: <strong>' + escapeHtml(p.sentToClientDisplay) + "</strong></span>");
    }
    if (p.changesRequestedDisplay) {
      metaParts.push('<span class="meta-item">Changes mile: <strong>' + escapeHtml(p.changesRequestedDisplay) + "</strong></span>");
    }
    if (p.changesDoneDisplay) {
      metaParts.push('<span class="meta-item">Changes done: <strong>' + escapeHtml(p.changesDoneDisplay) + "</strong></span>");
    }
    if (p.closedDisplay) {
      metaParts.push('<span class="meta-item">Closed: <strong>' + escapeHtml(p.closedDisplay) + "</strong></span>");
    }
    if (p.driveNumber) {
      metaParts.push('<span class="meta-item">Drive: <strong>' + escapeHtml(p.driveNumber) + "</strong></span>");
    }

    var actionsHtml = "";
    if (p.nextStage && p.nextActionLabel) {
      var btnClass = p.nextStage === "EDITED" ? "btn teal flex1" : "btn primary flex1";
      actionsHtml +=
        '<button type="button" class="' + btnClass + '" data-action="workflow-next" data-id="' + escapeHtml(p.id) + '">' +
        escapeHtml(p.nextActionLabel) +
        "</button>";
    }
    if (p.canDirectClose) {
      actionsHtml +=
        '<button type="button" class="btn soft-orange" data-action="workflow-direct-close" data-id="' + escapeHtml(p.id) + '">' +
        "Seedha close (no changes)" +
        "</button>";
    }
    if (p.canUndo) {
      actionsHtml +=
        '<button type="button" class="btn" data-action="workflow-undo" data-id="' + escapeHtml(p.id) + '">' +
        "&#8592; Pichhla step" +
        "</button>";
    }

    var histHtml = "";
    if (histOpen && p.history && p.history.length) {
      var items = p.history.slice().reverse().map(function (h) {
        return (
          '<div class="history-item">' +
          '<div class="h-action">' + escapeHtml(h.action) + "</div>" +
          (h.note ? "<div>" + escapeHtml(h.note) + "</div>" : "") +
          (h.timestamp ? '<div class="h-time">' + escapeHtml(h.timestamp) + "</div>" : "") +
          "</div>"
        );
      }).join("");
      histHtml = '<div class="history-box">' + items + "</div>";
    }

    return (
      '<article class="card" data-project-id="' + escapeHtml(p.id) + '">' +
      '<div class="card-top">' +
      '  <div style="min-width:0;flex:1">' +
      '    <h3 class="card-title">' + escapeHtml(p.projectName) + "</h3>" +
      '    <p class="card-subtitle">' + escapeHtml(p.client) + "</p>" +
      "  </div>" +
      '  <button type="button" class="amount-btn" data-action="unlock-amount">' + escapeHtml(p.displayAmount) + "</button>" +
      "</div>" +
      '<div class="badge-row">' +
      '  <span class="badge stage-' + escapeHtml(p.status) + '">' + escapeHtml(p.statusLabel) + "</span>" +
      '  <span class="badge pay-' + escapeHtml(p.paymentStatus) + '">' + escapeHtml(p.paymentStatusLabel) + "</span>" +
      "</div>" +
      '<div class="meta-grid">' + metaParts.join("") + "</div>" +
      (p.notes ? '<div class="note-box">' + escapeHtml(p.notes) + "</div>" : "") +
      (actionsHtml ? '<div class="card-actions">' + actionsHtml + "</div>" : "") +
      '<hr class="dashed-divider" />' +
      '<div class="card-actions" style="margin-top:0">' +
      '  <button type="button" class="btn whatsapp-btn" data-action="whatsapp-project" data-id="' + escapeHtml(p.id) + '">&#128172; WhatsApp</button>' +
      '  <button type="button" class="btn" data-action="toggle-history" data-id="' + escapeHtml(p.id) + '">' +
      (histOpen ? "History chhupao" : "History (" + (p.history ? p.history.length : 0) + ")") +
      "  </button>" +
      '  <button type="button" class="btn" data-action="edit-project" data-id="' + escapeHtml(p.id) + '">Edit</button>' +
      '  <button type="button" class="btn danger-outline" data-action="delete-project" data-id="' + escapeHtml(p.id) + '">Delete</button>' +
      "</div>" +
      histHtml +
      "</article>"
    );
  }

  function renderShootCard(s) {
    return (
      '<article class="card">' +
      '<div class="card-top">' +
      '  <div style="min-width:0;flex:1">' +
      '    <h3 class="card-title">' + escapeHtml(s.functionName) + "</h3>" +
      '    <p class="card-subtitle">' + escapeHtml(s.client) + "</p>" +
      "  </div>" +
      '  <button type="button" class="amount-btn c-blue" data-action="unlock-amount">' + escapeHtml(s.displayAmount) + "</button>" +
      "</div>" +
      '<div class="meta-grid">' +
      '  <span class="meta-item">Date: <strong>' + escapeHtml(s.shootDateDisplay) + "</strong></span>" +
      '  <span class="meta-item">Duration: <strong>' + escapeHtml(s.durationLabel) + "</strong></span>" +
      '  <span class="meta-item">Style: <strong>' + escapeHtml(s.styleLabel) + "</strong></span>" +
      (s.venue ? '  <span class="meta-item">Venue: <strong>' + escapeHtml(s.venue) + "</strong></span>" : "") +
      "</div>" +
      (s.notes ? '<div class="note-box">' + escapeHtml(s.notes) + "</div>" : "") +
      '<div class="card-actions">' +
      '  <button type="button" class="btn" data-action="edit-shoot" data-id="' + escapeHtml(s.id) + '">Edit</button>' +
      '  <button type="button" class="btn danger-outline" data-action="delete-shoot" data-id="' + escapeHtml(s.id) + '">Delete</button>' +
      "</div>" +
      "</article>"
    );
  }

  function renderPaymentCard(pay) {
    return (
      '<article class="card">' +
      '<div class="card-top">' +
      '  <div style="min-width:0;flex:1">' +
      '    <div class="badge-row" style="margin-top:0">' +
      '      <span class="badge cat-' + escapeHtml(pay.category) + '">' + escapeHtml(pay.categoryLabel) + "</span>" +
      '      <span class="meta-item">' + escapeHtml(pay.dateDisplay) + "</span>" +
      "    </div>" +
      (pay.note ? '<p class="card-subtitle" style="margin-top:6px">' + escapeHtml(pay.note) + "</p>" : "") +
      "  </div>" +
      '  <button type="button" class="amount-btn c-green" data-action="unlock-amount">' + escapeHtml(pay.displayAmount) + "</button>" +
      "</div>" +
      '<div class="card-actions">' +
      '  <button type="button" class="btn" data-action="edit-payment" data-id="' + escapeHtml(pay.id) + '">Edit</button>' +
      '  <button type="button" class="btn danger-outline" data-action="delete-payment" data-id="' + escapeHtml(pay.id) + '">Delete</button>' +
      "</div>" +
      "</article>"
    );
  }

  function renderAccountMenu() {
    var slot = document.getElementById("account-menu-slot");
    if (!slot || !state) return;
    if (!accountMenuOpen) {
      slot.innerHTML = "";
      return;
    }
    var u = state.user || {};
    slot.innerHTML =
      '<div class="account-menu" role="menu">' +
      '  <div class="account-menu-head">' +
      '    <div class="account-name">' + escapeHtml(u.displayName || "Studio Owner") + "</div>" +
      '    <div class="account-email">' + escapeHtml(u.email || "") + "</div>" +
      "  </div>" +
      '  <button type="button" class="account-menu-item" data-action="open-lock-settings">&#128274; Lock Settings</button>' +
      '  <button type="button" class="account-menu-item danger" data-action="sign-out">&#8618; Sign Out</button>' +
      "</div>";
  }

  function renderApp() {
    var root = document.getElementById("app");
    if (!root || !state) return;

    document.documentElement.setAttribute("data-theme", state.isDarkTheme ? "dark" : "light");

    var selMonthKey = state.selectedMonthFilter ? (state.selectedMonthFilter.year + "-" + state.selectedMonthFilter.month) : "ALL";
    var currentSearchKey =
      (state.searchQuery || "") + "|" +
      (state.selectedStageFilter || "") + "|" +
      selMonthKey + "|" +
      (state.dateRangeStart || "") + "|" +
      (state.dateRangeEnd || "");
    if (currentSearchKey !== lastSearchKey) {
      lastSearchKey = currentSearchKey;
      limits.edited = PAGE_SIZE;
      limits.general = PAGE_SIZE;
      limits.shoots = PAGE_SIZE;
      limits.payments = PAGE_SIZE;
    }

    var searchInputFocused = document.activeElement && document.activeElement.id === "search-input";
    var selStart = searchInputFocused ? document.activeElement.selectionStart : null;
    var selEnd = searchInputFocused ? document.activeElement.selectionEnd : null;
    var prevScrollX = window.scrollX || window.pageXOffset || 0;
    var prevScrollY = window.scrollY || window.pageYOffset || 0;

    var dEdit = state.dashboard.editing;
    var dShoot = state.dashboard.shoot;
    var u = state.user || {};
    var initialLetter = (u.displayName || "S").trim().charAt(0).toUpperCase() || "S";

    var filterHtml = STAGE_FILTERS.map(function (f) {
      var active = (state.selectedStageFilter || "") === f.key;
      var count = (state.stageCounts && state.stageCounts[f.countKey]) || 0;
      return (
        '<button type="button" class="filter-pill' + (active ? " active" : "") + '" ' +
        'data-action="select-filter" data-stage="' + escapeHtml(f.key) + '">' +
        escapeHtml(f.label) + " (" + count + ")" +
        "</button>"
      );
    }).join("");

    var editedList = state.commonEditedProjects || [];
    var generalList = state.generalProjects || [];
    var shootsList = state.filteredShoots || [];
    var paymentsList = state.filteredPayments || [];

    var editedVisible = editedList.slice(0, limits.edited);
    var generalVisible = generalList.slice(0, limits.general);
    var shootsVisible = shootsList.slice(0, limits.shoots);
    var paymentsVisible = paymentsList.slice(0, limits.payments);

    var editedSectionHtml = "";
    if (state.showCommonEditedSection) {
      editedSectionHtml =
        '<div class="section-header">' +
        '  <h2 class="section-title">Edited</h2>' +
        '  <span class="count-pill">' + editedList.length + "</span>" +
        "</div>" +
        (editedVisible.length
          ? editedVisible.map(function (p) { return renderProjectCard(p, true); }).join("")
          : '<div class="card empty-card">Abhi koi Edited project nahi hai.</div>') +
        (editedList.length > editedVisible.length
          ? '<button type="button" class="btn full" data-action="load-more" data-list="edited">Aur Edited projects dekho (' + (editedList.length - editedVisible.length) + " baaki)</button>"
          : "");
    }

    var generalSectionHtml = "";
    if (state.showGeneralProjectsSection) {
      generalSectionHtml =
        '<div class="section-header">' +
        '  <h2 class="section-title">Projects</h2>' +
        '  <span class="count-pill">' + generalList.length + "</span>" +
        "</div>" +
        (generalVisible.length
          ? generalVisible.map(function (p) { return renderProjectCard(p, false); }).join("")
          : '<div class="card empty-card">Koi project nahi mila.</div>') +
        (generalList.length > generalVisible.length
          ? '<button type="button" class="btn full" data-action="load-more" data-list="general">Aur Projects dekho (' + (generalList.length - generalVisible.length) + " baaki)</button>"
          : "");
    }

    var shootsSectionHtml =
      '<div class="section-header">' +
      '  <h2 class="section-title">Shoots</h2>' +
      '  <span class="count-pill">' + shootsList.length + "</span>" +
      "</div>" +
      (shootsVisible.length
        ? shootsVisible.map(renderShootCard).join("")
        : '<div class="card empty-card">Abhi koi shoot record nahi hai.</div>') +
      (shootsList.length > shootsVisible.length
        ? '<button type="button" class="btn full" data-action="load-more" data-list="shoots">Aur Shoots dekho (' + (shootsList.length - shootsVisible.length) + " baaki)</button>"
        : "");

    var paymentsSectionHtml =
      '<div class="section-header">' +
      '  <h2 class="section-title">Payments History</h2>' +
      '  <span class="count-pill">' + paymentsList.length + "</span>" +
      "</div>" +
      (paymentsVisible.length
        ? paymentsVisible.map(renderPaymentCard).join("")
        : '<div class="card empty-card">Abhi koi payment record nahi hai.</div>') +
      (paymentsList.length > paymentsVisible.length
        ? '<button type="button" class="btn full" data-action="load-more" data-list="payments">Aur Payments dekho (' + (paymentsList.length - paymentsVisible.length) + " baaki)</button>"
        : "");

    root.innerHTML =
      '<header class="top-header">' +
      '  <div class="brand-wrap">' +
      '    <h1 class="brand-title">SAMYGRAPHER</h1>' +
      '    <p class="brand-subtitle">' + (state.amountsUnlocked ? "Amounts visible &bull; Auto-lock on" : "Amounts hidden") + "</p>" +
      "  </div>" +
      '  <div class="header-actions">' +
      (state.pendingApkUpdate
        ? '    <button type="button" class="icon-btn update-header-btn" data-action="open-apk-update" aria-label="Update available v' +
          escapeHtml(state.pendingApkUpdate.versionName) + '" title="Update v' +
          escapeHtml(state.pendingApkUpdate.versionName) + ' available">&#8681;<span class="update-badge-dot" aria-hidden="true"></span></button>'
        : "") +
      '    <button type="button" class="icon-btn quick-header-btn" data-action="open-quick-update" aria-label="Quick Voice and Batch Update">&#127908;</button>' +
      '    <button type="button" class="icon-btn' + (state.amountsUnlocked ? " unlocked" : "") + '" data-action="toggle-lock" aria-label="Toggle amounts visibility">' +
      (state.amountsUnlocked ? "&#128065;" : "&#128274;") +
      "    </button>" +
      '    <button type="button" class="avatar-btn" data-action="toggle-account-menu" aria-label="Account menu">' +
      (u.photoUrl ? '<img src="' + escapeHtml(u.photoUrl) + '" alt="Profile" />' : escapeHtml(initialLetter)) +
      "    </button>" +
      '    <div id="account-menu-slot"></div>' +
      "  </div>" +
      "</header>" +

      // A0. Monthly Dashboard Bar (automatically defaults to current calendar month)
      renderMonthlyDashboardBar() +

      // A0b. Smart Quick Project Update CTA (1-tap Voice / Batch)
      '<button type="button" class="quick-update-bar" data-action="open-quick-update" aria-label="Quick Project Update">' +
      '  <span class="quick-update-icon">&#127908;</span>' +
      '  <span class="quick-update-text">' +
      '    <span class="quick-update-title">Quick Update (Voice / Batch)</span>' +
      '    <span class="quick-update-sub">Hindi/Hinglish bolkar ya 1-tap batch status badlein</span>' +
      "  </span>" +
      '  <span class="quick-update-bolt">&#9889;</span>' +
      "</button>" +

      // A1. Separate Total Editing Earnings & Advance Accounting Section
      '<section class="earnings-section" aria-label="Editing Accounting">' +
      '  <div class="section-dot-title"><span class="dot orange"></span>Editing Accounting' + renderActiveMonthScopeTag() + "</div>" +
      '  <div class="summary-grid">' +
      '    <div class="summary-card"><span class="summary-card-label">Total projects</span><span class="summary-card-value c-ink">' + escapeHtml(dEdit.totalProjects) + "</span></div>" +
      '    <div class="summary-card"><span class="summary-card-label">Edited projects</span><span class="summary-card-value c-orange">' + escapeHtml(dEdit.editedProjectsCount) + "</span></div>" +
      '    <button type="button" class="summary-card" data-action="unlock-amount">' +
      '      <span class="summary-card-label">Editing Advance Received</span>' +
      '      <span class="summary-card-value c-green">' + escapeHtml(dEdit.editingPaisaReceived) + "</span>" +
      (state.monthlyEditingReport ? '<span class="summary-card-sub">This month: +' + escapeHtml(dEdit.periodEditingPaymentsReceived) + "</span>" : "") +
      "    </button>" +
      '    <button type="button" class="summary-card" data-action="unlock-amount">' +
      '      <span class="summary-card-label">Editing Work Completed</span>' +
      '      <span class="summary-card-value c-orange">' + escapeHtml(dEdit.totalEditingEarnings) + "</span>" +
      (state.monthlyEditingReport ? '<span class="summary-card-sub">This month: ' + escapeHtml(dEdit.periodEditingWorkCompleted) + "</span>" : "") +
      "    </button>" +
      '    <button type="button" class="summary-card" data-action="unlock-amount">' +
      '      <span class="summary-card-label">Editing Advance Balance Remaining</span>' +
      '      <span class="summary-card-value ' + (dEdit.hasAdvanceBalance ? "c-teal" : "c-ink") + '">' + escapeHtml(dEdit.editingAdvanceReceived) + "</span>" +
      '      <span class="summary-card-sub">Client advance left (not due)</span>' +
      "    </button>" +
      '    <button type="button" class="summary-card" data-action="unlock-amount">' +
      '      <span class="summary-card-label">Edit pending (abhi chal raha)</span>' +
      '      <span class="summary-card-value c-amber">' + escapeHtml(dEdit.editPending) + "</span>" +
      "    </button>" +
      "  </div>" +
      '  <button type="button" class="remaining-row-card" data-action="unlock-amount">' +
      '    <span class="remaining-label">Editing Payment Due</span>' +
      '    <span class="remaining-value ' + (dEdit.hasPaymentDue ? "c-orange" : "c-green") + '">' + escapeHtml(dEdit.editingRemaining) + "</span>" +
      "  </button>" +
      renderMonthlyEditingLedgerCard() +
      renderEditingAuditNotice() +
      "</section>" +

      // A2. Separate Shoot Earnings Section
      '<section class="earnings-section" aria-label="Shoot Earnings">' +
      '  <div class="section-dot-title"><span class="dot blue"></span>Shoot Earnings' + renderActiveMonthScopeTag() + "</div>" +
      '  <div class="summary-grid">' +
      '    <div class="summary-card"><span class="summary-card-label">Total shoots</span><span class="summary-card-value c-blue">' + escapeHtml(dShoot.totalShoots) + "</span></div>" +
      '    <button type="button" class="summary-card" data-action="unlock-amount"><span class="summary-card-label">Shoot se kamaya</span><span class="summary-card-value c-blue">' + escapeHtml(dShoot.shootTotalEarned) + "</span></button>" +
      '    <button type="button" class="summary-card" data-action="unlock-amount"><span class="summary-card-label">Shoot paisa mil gaya</span><span class="summary-card-value c-green">' + escapeHtml(dShoot.shootPaisaReceived) + "</span></button>" +
      '    <button type="button" class="summary-card" data-action="unlock-amount"><span class="summary-card-label">Shoot advance received</span><span class="summary-card-value c-teal">' + escapeHtml(dShoot.shootAdvanceReceived) + "</span></button>" +
      "  </div>" +
      '  <button type="button" class="remaining-row-card" data-action="unlock-amount">' +
      '    <span class="remaining-label">Shoot ka itna paisa lena hai</span>' +
      '    <span class="remaining-value c-blue">' + escapeHtml(dShoot.shootRemaining) + "</span>" +
      "  </button>" +
      "</section>" +

      // B. Search
      '<div class="search-wrap">' +
      '  <span class="search-icon">&#128269;</span>' +
      '  <input id="search-input" class="search-input" type="search" placeholder="Drive no, client, project ya shoot search karein..." value="' + escapeHtml(state.searchQuery || "") + '" />' +
      (state.searchQuery ? '<button type="button" class="search-clear" data-action="clear-search" aria-label="Clear search">&times;</button>' : "") +
      "</div>" +

      // C. Filters
      '<div class="filter-row">' + filterHtml + "</div>" +

      // D. Main Action Buttons
      '<div class="actions-row">' +
      '  <button type="button" class="main-action-btn orange" data-action="new-project">+ Naya Project</button>' +
      '  <button type="button" class="main-action-btn blue" data-action="new-shoot">+ Shoot</button>' +
      '  <button type="button" class="main-action-btn green" data-action="new-payment">+ Paisa mila</button>' +
      "</div>" +

      // D2. Month-wise Sorting, Custom Date Range Filter & Invoice Generator
      renderMonthAndDateRangeSection() +

      editedSectionHtml +
      generalSectionHtml +
      shootsSectionHtml +
      paymentsSectionHtml +

      // Backup & Wipe All Data Section
      '<section class="card" aria-label="Backup">' +
      '  <h2 class="section-title" style="font-size:16px">Backup</h2>' +
      '  <p class="card-subtitle">Apne projects, shoots aur payments ka JSON backup copy ya restore karein.</p>' +
      '  <div class="backup-row">' +
      '    <button type="button" class="btn" data-action="backup-copy" style="min-height:44px">Backup copy karo</button>' +
      '    <button type="button" class="btn soft-orange" data-action="backup-restore" style="min-height:44px">Backup wapas lao</button>' +
      "  </div>" +
      '  <hr class="solid-divider" />' +
      '  <button type="button" class="btn danger-outline full" data-action="wipe-all-data"' + (state.isSubmitting ? " disabled" : "") + '>Wipe All Data</button>' +
      '  <div class="bundle-meta">UI v' + escapeHtml(state.bundleVersion || "1.0.0") + " &bull; Offline ready</div>" +
      "</section>";

    renderAccountMenu();

    var searchEl = document.getElementById("search-input");
    if (searchEl) {
      searchEl.addEventListener("input", function (ev) {
        if (native()) native().updateSearchQuery(ev.target.value);
      });
      if (searchInputFocused) {
        searchEl.focus();
        if (selStart !== null && selEnd !== null) {
          try { searchEl.setSelectionRange(selStart, selEnd); } catch (_) {}
        }
      }
    }

    var monthSelectEl = document.getElementById("month-filter-select");
    if (monthSelectEl) {
      monthSelectEl.addEventListener("change", function (ev) {
        var mVal = parseInt(ev.target.value, 10) || 0;
        var yEl = document.getElementById("year-filter-select");
        var yVal = yEl ? (parseInt(yEl.value, 10) || getDefaultPickerYear()) : getDefaultPickerYear();
        if (native() && typeof native().selectMonthFilter === "function") {
          if (mVal <= 0) native().selectMonthFilter(0, 0);
          else native().selectMonthFilter(yVal, mVal);
        }
      });
    }

    var yearSelectEl = document.getElementById("year-filter-select");
    if (yearSelectEl) {
      yearSelectEl.addEventListener("change", function (ev) {
        var yVal = parseInt(ev.target.value, 10) || getDefaultPickerYear();
        pickerYearOverride = yVal;
        var mEl = document.getElementById("month-filter-select");
        var mVal = mEl ? (parseInt(mEl.value, 10) || 0) : 0;
        if (mVal > 0 && native() && typeof native().selectMonthFilter === "function") {
          native().selectMonthFilter(yVal, mVal);
        }
      });
    }

    var rangeStartEl = document.getElementById("range-start-input");
    var rangeEndEl = document.getElementById("range-end-input");
    if (rangeStartEl) {
      rangeStartEl.addEventListener("change", function () {
        var s = rangeStartEl.value || "";
        var e = (rangeEndEl && rangeEndEl.value) ? rangeEndEl.value : s;
        if (native() && typeof native().updateDateRange === "function") {
          native().updateDateRange(s, e);
        }
      });
    }
    if (rangeEndEl) {
      rangeEndEl.addEventListener("change", function () {
        var e = rangeEndEl.value || "";
        var s = (rangeStartEl && rangeStartEl.value) ? rangeStartEl.value : e;
        if (native() && typeof native().updateDateRange === "function") {
          native().updateDateRange(s, e);
        }
      });
    }

    if (prevScrollX > 0 || prevScrollY > 0) {
      window.scrollTo(prevScrollX, prevScrollY);
    }
  }

  function getDefaultPickerYear() {
    if (state && state.selectedMonthFilter && state.selectedMonthFilter.year) {
      return state.selectedMonthFilter.year;
    }
    if (pickerYearOverride > 0) return pickerYearOverride;
    if (state && state.availableYears && state.availableYears.length > 0) {
      return state.availableYears[0];
    }
    var today = getTodayIso();
    var yr = parseInt(today.slice(0, 4), 10);
    return isFinite(yr) ? yr : 2026;
  }

  function renderActiveMonthScopeTag() {
    var sel = state && state.selectedMonthFilter ? state.selectedMonthFilter : null;
    var label = sel ? sel.label : "All Months";
    return ' <span class="month-scope-tag">&bull; ' + escapeHtml(label) + "</span>";
  }

  function renderMonthlyDashboardBar() {
    var sel = state && state.selectedMonthFilter ? state.selectedMonthFilter : null;
    var cur = state && state.currentCalendarMonth ? state.currentCalendarMonth : null;
    var isCurrent = Boolean(state && state.isViewingCurrentMonth);
    var titleText = sel ? (sel.fullLabel || sel.label) : "All Months";
    var badgeHtml = "";
    if (isCurrent) {
      badgeHtml = '<span class="month-status-pill current">Current Month</span>';
    } else if (cur) {
      badgeHtml =
        '<button type="button" class="month-return-btn" data-action="select-current-month">' +
        "This Month (" + escapeHtml(cur.label) + ")" +
        "</button>";
    }

    return (
      '<section class="month-dashboard-bar" aria-label="Monthly Dashboard">' +
      '  <button type="button" class="month-nav-btn" data-action="step-month" data-delta="-1" aria-label="Previous month">&#8249;</button>' +
      '  <div class="month-dashboard-center">' +
      '    <div class="month-dashboard-title">' + escapeHtml(titleText) + "</div>" +
      '    <div class="month-dashboard-sub">' + badgeHtml + "</div>" +
      "  </div>" +
      '  <button type="button" class="month-nav-btn" data-action="step-month" data-delta="1" aria-label="Next month">&#8250;</button>' +
      "</section>"
    );
  }

  function renderMonthlyEditingLedgerCard() {
    var rep = state && state.monthlyEditingReport ? state.monthlyEditingReport : null;
    if (!rep) return "";
    var monthLabel = state.selectedMonthFilter ? state.selectedMonthFilter.label : "Selected Month";
    return (
      '<div class="ledger-card" aria-label="Monthly Editing Accounting Report">' +
      '  <div class="ledger-card-head">' +
      '    <span class="ledger-card-title">Monthly Editing Report (' + escapeHtml(monthLabel) + ")</span>" +
      (rep.hasOpeningDue ? '<span class="badge stage-CLIENT_NE_CHANGES_DIYE">Opening Due: ' + escapeHtml(rep.openingPaymentDue) + "</span>" : "") +
      "  </div>" +
      '  <div class="range-metrics-grid">' +
      '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Opening Advance Balance</span><span class="range-metric-val c-teal">' + escapeHtml(rep.openingAdvanceBalance) + "</span></button>" +
      '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Advance Received During Period</span><span class="range-metric-val c-green">' + escapeHtml(rep.advanceReceivedDuringPeriod) + "</span></button>" +
      '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Editing Work Completed During Period</span><span class="range-metric-val c-orange">' + escapeHtml(rep.editingWorkCompletedDuringPeriod) + "</span></button>" +
      '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Payments Adjusted</span><span class="range-metric-val c-ink">' + escapeHtml(rep.paymentsAdjusted) + "</span></button>" +
      '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Closing Advance Balance</span><span class="range-metric-val ' + (rep.hasClosingAdvance ? "c-teal" : "c-ink") + '">' + escapeHtml(rep.closingAdvanceBalance) + "</span></button>" +
      '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Closing Payment Due</span><span class="range-metric-val ' + (rep.hasClosingDue ? "c-orange" : "c-green") + '">' + escapeHtml(rep.closingPaymentDue) + "</span></button>" +
      "  </div>" +
      "</div>"
    );
  }

  function renderEditingAuditNotice() {
    var audit = state && state.editingAudit ? state.editingAudit : null;
    if (!audit || !audit.hasIssues || !audit.summaryMessage) return "";
    return (
      '<div class="audit-banner" role="status">' +
      '  <strong>Data Audit Notice:</strong> ' + escapeHtml(audit.summaryMessage) +
      "</div>"
    );
  }

  function renderMonthAndDateRangeSection() {
    var selMonth = state.selectedMonthFilter || null;
    var availMonths = state.availableMonths || [];
    var availYears = state.availableYears || [];
    var activeYear = getDefaultPickerYear();

    var yearMap = {};
    for (var i = 0; i < availYears.length; i++) yearMap[availYears[i]] = true;
    for (var offset = -3; offset <= 1; offset++) {
      var candidate = activeYear + offset;
      if (candidate >= 2020 && candidate <= 2035) yearMap[candidate] = true;
    }
    var yearsList = Object.keys(yearMap).map(function (k) { return parseInt(k, 10); }).sort(function (a, b) { return b - a; });

    var quickChipsHtml =
      '<button type="button" class="filter-pill' + (!selMonth ? " active" : "") + '" data-action="select-month-chip" data-year="0" data-month="0">All Months</button>' +
      availMonths.map(function (ym) {
        var isAct = selMonth && selMonth.year === ym.year && selMonth.month === ym.month;
        return (
          '<button type="button" class="filter-pill' + (isAct ? " active" : "") + '" ' +
          'data-action="select-month-chip" data-year="' + ym.year + '" data-month="' + ym.month + '">' +
          escapeHtml(ym.label) +
          "</button>"
        );
      }).join("");

    var monthOptionsHtml = '<option value="0"' + (!selMonth ? " selected" : "") + ">All Months</option>";
    for (var m = 1; m <= 12; m++) {
      var mSel = selMonth && selMonth.month === m;
      monthOptionsHtml += '<option value="' + m + '"' + (mSel ? " selected" : "") + ">" + MONTH_NAMES[m - 1] + "</option>";
    }

    var yearOptionsHtml = yearsList.map(function (yr) {
      return '<option value="' + yr + '"' + (yr === activeYear ? " selected" : "") + ">" + yr + "</option>";
    }).join("");

    var startVal = state.dateRangeStart || "";
    var endVal = state.dateRangeEnd || "";
    var hasRangeInputs = Boolean(startVal || endVal);
    var summary = state.dateRangeSummary || null;

    var summaryHtml = "";
    if (summary) {
      if (!summary.isValidRange) {
        if (summary.errorMessage) {
          summaryHtml = '<div class="form-error" style="margin-top:8px">' + escapeHtml(summary.errorMessage) + "</div>";
        }
      } else {
        var completedCnt = summary.completedProjectCount != null ? summary.completedProjectCount : summary.projectCount;
        summaryHtml =
          '<div class="range-summary-box">' +
          '  <div class="range-summary-head">' +
          '    <span class="range-period-label">' + escapeHtml(summary.startDateDisplay) + " &ndash; " + escapeHtml(summary.endDateDisplay) + "</span>" +
          '    <span class="badge stage-EDITED">' + escapeHtml(completedCnt) + " Completed</span>" +
          "  </div>" +
          (summary.hasOpeningDue
            ? '<div class="ledger-opening-due-note">Opening Payment Due before range: <strong>' + escapeHtml(summary.openingPaymentDue) + "</strong></div>"
            : "") +
          '  <div class="range-metrics-grid">' +
          '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Opening Advance Balance</span><span class="range-metric-val c-teal">' + escapeHtml(summary.openingAdvanceBalance) + "</span></button>" +
          '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Advance Received During Period</span><span class="range-metric-val c-green">' + escapeHtml(summary.paymentReceived) + "</span></button>" +
          '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Editing Work Completed During Period</span><span class="range-metric-val c-orange">' + escapeHtml(summary.totalWorkAmount) + "</span></button>" +
          '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Payments Adjusted</span><span class="range-metric-val c-ink">' + escapeHtml(summary.paymentsAdjusted) + "</span></button>" +
          '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Closing Advance Balance</span><span class="range-metric-val ' + (summary.hasExtraAdvance ? "c-teal" : "c-ink") + '">' + escapeHtml(summary.advanceAmount) + "</span></button>" +
          '    <button type="button" class="range-metric" data-action="unlock-amount"><span class="range-metric-label">Closing Payment Due</span><span class="range-metric-val ' + (summary.hasRemainingBalance ? "c-orange" : "c-green") + '">' + escapeHtml(summary.remainingBalance) + "</span></button>" +
          "  </div>" +
          '  <button type="button" class="btn primary full invoice-cta-btn" data-action="open-invoice-dialog">&#128196; Custom Range Invoice &amp; Work Report</button>' +
          "</div>";
      }
    }

    return (
      '<section class="card filter-panel-card" aria-label="Month and Date Range Filters">' +
      '  <div class="filter-panel-head">' +
      '    <span class="filter-panel-title">&#128197; Month-wise Filter</span>' +
      (selMonth ? '<span class="badge stage-EDITING_CHAL_RAHI_HAI">' + escapeHtml(selMonth.label) + "</span>" : "") +
      "  </div>" +
      '  <div class="filter-row" style="margin-top:8px">' + quickChipsHtml + "</div>" +
      '  <div class="field-row-2" style="margin-top:8px">' +
      '    <div class="field"><label for="month-filter-select">Month</label><select id="month-filter-select">' + monthOptionsHtml + "</select></div>" +
      '    <div class="field"><label for="year-filter-select">Year</label><select id="year-filter-select">' + yearOptionsHtml + "</select></div>" +
      "  </div>" +
      (selMonth
        ? '<button type="button" class="btn primary full invoice-cta-btn" style="margin-top:10px" data-action="open-monthly-invoice-dialog">&#128196; Monthly Invoice &amp; Work Report (' + escapeHtml(selMonth.label) + ")</button>"
        : "") +
      '  <hr class="solid-divider" style="margin:12px 0" />' +
      '  <div class="filter-panel-head">' +
      '    <span class="filter-panel-title">&#128198; Custom Date Range &amp; Invoice</span>' +
      (hasRangeInputs ? '<button type="button" class="clear-link-btn" data-action="clear-date-range">Clear</button>' : "") +
      "  </div>" +
      '  <div class="field-row-2" style="margin-top:8px">' +
      '    <div class="field"><label for="range-start-input">Start Date</label><input id="range-start-input" type="date" value="' + escapeHtml(startVal) + '" /></div>' +
      '    <div class="field"><label for="range-end-input">End Date</label><input id="range-end-input" type="date" value="' + escapeHtml(endVal) + '" /></div>' +
      "  </div>" +
      summaryHtml +
      "</section>"
    );
  }

  function renderModal() {
    var modalRoot = document.getElementById("modal-root");
    if (!modalRoot) return;
    if (!activeModal || !state) {
      modalRoot.innerHTML = "";
      syncModalBackState();
      return;
    }

    var m = activeModal;
    var submitting = Boolean(state.isSubmitting);
    var html = "";

    if (m.type === "project") {
      var catalog = state.videoPricingCatalog || [];
      var pricingItemsHtml = catalog.map(function (item) {
        var isSel = m.projectName === item.name;
        return (
          '<button type="button" class="pricing-item' + (isSel ? " selected" : "") + '" ' +
          'data-action="pick-video-type" data-name="' + escapeHtml(item.name) + '" data-price="' + escapeHtml(item.price) + '">' +
          "<span>" + item.number + ". " + escapeHtml(item.name) + "</span>" +
          "</button>"
        );
      }).join("");

      html =
        '<div class="modal-backdrop" data-action="modal-backdrop">' +
        '  <form class="modal-sheet" id="project-form">' +
        '    <h2 class="modal-title">' + (m.id ? "Project Edit Karein" : "Naya Project") + "</h2>" +
        '    <div class="field"><label for="pf-client">Client Name *</label><input id="pf-client" required value="' + escapeHtml(m.client) + '" placeholder="Client ka naam" /></div>' +
        '    <div class="field">' +
        '      <label for="pf-name">Video Name / Project Name *</label>' +
        '      <input id="pf-name" required value="' + escapeHtml(m.projectName) + '" placeholder="Select from list or type video name" />' +
        '      <button type="button" class="btn soft-orange" data-action="toggle-pricing-list" style="margin-top:4px">' +
        (pricingListExpanded ? "Video Pricing List chhupao" : "Video Pricing List dekho / select karo (9 types)") +
        "      </button>" +
        (pricingListExpanded ? '<div class="pricing-list">' + pricingItemsHtml + "</div>" : "") +
        "    </div>" +
        '    <div class="field-row-2">' +
        '      <div class="field"><label for="pf-qty">Quantity</label><input id="pf-qty" type="number" min="1" max="10000" value="' + escapeHtml(m.quantity) + '" /></div>' +
        '      <div class="field"><label for="pf-amount">Amount (&#8377;)</label><input id="pf-amount" type="number" min="0" step="0.01" value="' + escapeHtml(m.amount) + '" /></div>' +
        "    </div>" +
        '    <div class="field-row-2">' +
        '      <div class="field"><label for="pf-date">Edit Date</label><input id="pf-date" type="date" value="' + escapeHtml(m.editDate) + '" /></div>' +
        '      <div class="field"><label for="pf-drive">Drive Number</label><input id="pf-drive" value="' + escapeHtml(m.driveNumber) + '" placeholder="Optional" /></div>' +
        "    </div>" +
        '    <div class="field"><label for="pf-notes">Notes</label><textarea id="pf-notes" placeholder="Optional details">' + escapeHtml(m.notes) + "</textarea></div>" +
        (m.error ? '<div class="form-error">' + escapeHtml(m.error) + "</div>" : "") +
        '    <div class="modal-actions">' +
        '      <button type="button" class="btn" data-action="close-modal"' + (submitting ? " disabled" : "") + ">Cancel</button>" +
        '      <button type="submit" class="btn primary"' + (submitting ? " disabled" : "") + ">" + (submitting ? "Saving..." : "Save Project") + "</button>" +
        "    </div>" +
        "  </form>" +
        "</div>";
    } else if (m.type === "workflow") {
      html =
        '<div class="modal-backdrop" data-action="modal-backdrop">' +
        '  <form class="modal-sheet" id="workflow-form">' +
        '    <h2 class="modal-title">' + escapeHtml(m.title) + "</h2>" +
        '    <p class="modal-desc">' + escapeHtml(m.question) + "</p>" +
        '    <p class="modal-desc" style="font-size:12px;color:var(--ink-muted)">Project: <strong>' + escapeHtml(m.projectName) + "</strong> (" + escapeHtml(m.client) + ")</p>" +
        '    <div class="field-row-2">' +
        '      <div class="field"><label for="wf-date">Date *</label><input id="wf-date" type="date" required value="' + escapeHtml(m.dateIso) + '" /></div>' +
        '      <div class="field"><label for="wf-time">Time *</label><input id="wf-time" type="time" required value="' + escapeHtml(m.time24) + '" /></div>' +
        "    </div>" +
        '    <div class="modal-actions">' +
        '      <button type="button" class="btn" data-action="close-modal"' + (submitting ? " disabled" : "") + ">Cancel</button>" +
        '      <button type="submit" class="btn primary"' + (submitting ? " disabled" : "") + ">" + (submitting ? "Updating..." : "Confirm") + "</button>" +
        "    </div>" +
        "  </form>" +
        "</div>";
    } else if (m.type === "shoot") {
      html =
        '<div class="modal-backdrop" data-action="modal-backdrop">' +
        '  <form class="modal-sheet" id="shoot-form">' +
        '    <h2 class="modal-title">' + (m.id ? "Shoot Edit Karein" : "Naya Shoot") + "</h2>" +
        '    <div class="field"><label for="sf-client">Client Name *</label><input id="sf-client" required value="' + escapeHtml(m.client) + '" /></div>' +
        '    <div class="field"><label for="sf-fn">Function Name *</label><input id="sf-fn" required value="' + escapeHtml(m.functionName) + '" placeholder="Wedding / Haldi / Reception" /></div>' +
        '    <div class="field-row-2">' +
        '      <div class="field"><label for="sf-date">Shoot Date</label><input id="sf-date" type="date" value="' + escapeHtml(m.shootDate) + '" /></div>' +
        '      <div class="field"><label for="sf-amount">Amount (&#8377;)</label><input id="sf-amount" type="number" min="0" step="0.01" value="' + escapeHtml(m.amount) + '" /></div>' +
        "    </div>" +
        '    <div class="field-row-2">' +
        '      <div class="field"><label for="sf-dur">Duration</label><select id="sf-dur">' +
        '        <option value="FULL_DAY"' + (m.duration === "FULL_DAY" ? " selected" : "") + ">Full Day</option>" +
        '        <option value="HALF_DAY"' + (m.duration === "HALF_DAY" ? " selected" : "") + ">Half Day</option>" +
        "      </select></div>" +
        '      <div class="field"><label for="sf-style">Style</label><select id="sf-style">' +
        '        <option value="CANDID"' + (m.style === "CANDID" ? " selected" : "") + ">Candid</option>" +
        '        <option value="TRADITIONAL"' + (m.style === "TRADITIONAL" ? " selected" : "") + ">Traditional</option>" +
        '        <option value="CANDID_TRAD"' + (m.style === "CANDID_TRAD" ? " selected" : "") + ">Candid + Trad</option>" +
        "      </select></div>" +
        "    </div>" +
        '    <div class="field"><label for="sf-venue">Venue</label><input id="sf-venue" value="' + escapeHtml(m.venue) + '" placeholder="Optional" /></div>' +
        '    <div class="field"><label for="sf-notes">Notes</label><textarea id="sf-notes" placeholder="Optional">' + escapeHtml(m.notes) + "</textarea></div>" +
        '    <div class="modal-actions">' +
        '      <button type="button" class="btn" data-action="close-modal"' + (submitting ? " disabled" : "") + ">Cancel</button>" +
        '      <button type="submit" class="btn blue"' + (submitting ? " disabled" : "") + ">" + (submitting ? "Saving..." : "Save Shoot") + "</button>" +
        "    </div>" +
        "  </form>" +
        "</div>";
    } else if (m.type === "payment") {
      html =
        '<div class="modal-backdrop" data-action="modal-backdrop">' +
        '  <form class="modal-sheet" id="payment-form">' +
        '    <h2 class="modal-title">' + (m.id ? "Payment Edit Karein" : "Paisa Mila") + "</h2>" +
        '    <div class="field">' +
        '      <label>Category *</label>' +
        '      <div class="segment-row">' +
        '        <button type="button" class="segment-btn' + (m.category === "EDITING" ? " active" : "") + '" data-action="pick-pay-cat" data-cat="EDITING">Editing Payment</button>' +
        '        <button type="button" class="segment-btn' + (m.category === "SHOOT" ? " active blue" : "") + '" data-action="pick-pay-cat" data-cat="SHOOT">Shoot Payment</button>' +
        "      </div>" +
        "    </div>" +
        '    <div class="field-row-2">' +
        '      <div class="field"><label for="pay-amount">Amount (&#8377;) *</label><input id="pay-amount" type="number" min="0.01" step="0.01" required value="' + escapeHtml(m.amount) + '" /></div>' +
        '      <div class="field"><label for="pay-date">Date</label><input id="pay-date" type="date" value="' + escapeHtml(m.date) + '" /></div>' +
        "    </div>" +
        '    <div class="field"><label for="pay-note">Note / Client</label><textarea id="pay-note" placeholder="e.g., Advance / Client name">' + escapeHtml(m.note) + "</textarea></div>" +
        '    <div class="modal-actions">' +
        '      <button type="button" class="btn" data-action="close-modal"' + (submitting ? " disabled" : "") + ">Cancel</button>" +
        '      <button type="submit" class="btn green"' + (submitting ? " disabled" : "") + ">" + (submitting ? "Saving..." : "Save Payment") + "</button>" +
        "    </div>" +
        "  </form>" +
        "</div>";
    } else if (m.type === "backup_restore") {
      html =
        '<div class="modal-backdrop" data-action="modal-backdrop">' +
        '  <form class="modal-sheet" id="restore-form">' +
        '    <h2 class="modal-title">Backup wapas lao</h2>' +
        '    <p class="modal-desc">Apna exported JSON backup niche paste karein.</p>' +
        '    <div class="field"><label for="br-json">Backup JSON *</label><textarea id="br-json" required placeholder=\'{"projects":[], "shoots":[], "payments":[]}\'>' + escapeHtml(m.rawJson || "") + "</textarea></div>" +
        '    <label class="checkbox-row"><input id="br-replace" type="checkbox"' + (m.replaceExisting ? " checked" : "") + " /> Purana data replace karein (optional)</label>" +
        '    <div class="modal-actions">' +
        '      <button type="button" class="btn" data-action="close-modal"' + (submitting ? " disabled" : "") + ">Cancel</button>" +
        '      <button type="submit" class="btn primary"' + (submitting ? " disabled" : "") + ">" + (submitting ? "Restoring..." : "Restore Backup") + "</button>" +
        "    </div>" +
        "  </form>" +
        "</div>";
    } else if (m.type === "confirm_delete") {
      html =
        '<div class="modal-backdrop" data-action="modal-backdrop">' +
        '  <div class="modal-sheet">' +
        '    <h2 class="modal-title">' + escapeHtml(m.title) + "</h2>" +
        '    <p class="modal-desc">' + escapeHtml(m.message) + "</p>" +
        '    <div class="modal-actions">' +
        '      <button type="button" class="btn" data-action="close-modal">Cancel</button>' +
        '      <button type="button" class="btn danger-solid" data-action="execute-delete">Delete</button>' +
        "    </div>" +
        "  </div>" +
        "</div>";
    }

    modalRoot.innerHTML = html;
    syncModalBackState();
    wireModalFormHandlers();
  }

  function wireModalFormHandlers() {
    var pf = document.getElementById("project-form");
    if (pf) {
      var qtyEl = document.getElementById("pf-qty");
      if (qtyEl) {
        qtyEl.addEventListener("input", function () {
          if (activeModal && activeModal.unitPrice > 0) {
            var q = Math.max(1, parseInt(qtyEl.value, 10) || 1);
            var amtEl = document.getElementById("pf-amount");
            if (amtEl) amtEl.value = String(activeModal.unitPrice * q);
          }
        });
      }
      pf.addEventListener("submit", function (ev) {
        ev.preventDefault();
        var client = document.getElementById("pf-client").value.trim();
        var projectName = document.getElementById("pf-name").value.trim();
        var qty = Math.max(1, parseInt(document.getElementById("pf-qty").value, 10) || 1);
        var amount = parseFloat(document.getElementById("pf-amount").value);
        if (!client || !projectName) {
          activeModal.error = "Client aur Video Name zaroori hai.";
          renderModal();
          return;
        }
        var payload = {
          id: activeModal.id || "",
          client: client,
          projectName: projectName,
          quantity: qty,
          amount: isFinite(amount) && amount >= 0 ? amount : 0,
          editDate: document.getElementById("pf-date").value || getTodayIso(),
          driveNumber: document.getElementById("pf-drive").value.trim(),
          notes: document.getElementById("pf-notes").value.trim()
        };
        if (native()) native().saveProject(JSON.stringify(payload));
      });
    }

    var wf = document.getElementById("workflow-form");
    if (wf) {
      wf.addEventListener("submit", function (ev) {
        ev.preventDefault();
        var dateIso = document.getElementById("wf-date").value || getTodayIso();
        var time24 = document.getElementById("wf-time").value || getNowTime24();
        if (native()) {
          native().confirmWorkflowTransition(
            activeModal.projectId,
            activeModal.targetStage,
            dateIso,
            time24,
            Boolean(activeModal.isDirectClose)
          );
        }
      });
    }

    var sf = document.getElementById("shoot-form");
    if (sf) {
      sf.addEventListener("submit", function (ev) {
        ev.preventDefault();
        var amount = parseFloat(document.getElementById("sf-amount").value);
        var payload = {
          id: activeModal.id || "",
          client: document.getElementById("sf-client").value.trim(),
          functionName: document.getElementById("sf-fn").value.trim(),
          shootDate: document.getElementById("sf-date").value || getTodayIso(),
          amount: isFinite(amount) && amount >= 0 ? amount : 0,
          duration: document.getElementById("sf-dur").value,
          style: document.getElementById("sf-style").value,
          venue: document.getElementById("sf-venue").value.trim(),
          notes: document.getElementById("sf-notes").value.trim()
        };
        if (native()) native().saveShoot(JSON.stringify(payload));
      });
    }

    var payf = document.getElementById("payment-form");
    if (payf) {
      payf.addEventListener("submit", function (ev) {
        ev.preventDefault();
        var amount = parseFloat(document.getElementById("pay-amount").value);
        var payload = {
          id: activeModal.id || "",
          category: activeModal.category || "EDITING",
          amount: isFinite(amount) ? amount : 0,
          date: document.getElementById("pay-date").value || getTodayIso(),
          note: document.getElementById("pay-note").value.trim()
        };
        if (native()) native().savePayment(JSON.stringify(payload));
      });
    }

    var brf = document.getElementById("restore-form");
    if (brf) {
      brf.addEventListener("submit", function (ev) {
        ev.preventDefault();
        var raw = document.getElementById("br-json").value;
        var replace = Boolean(document.getElementById("br-replace").checked);
        if (native()) native().restoreBackupJson(raw, replace);
      });
    }
  }

  document.addEventListener("click", function (ev) {
    var target = ev.target.closest("[data-action]");
    if (!target) {
      if (accountMenuOpen && !ev.target.closest(".account-menu") && !ev.target.closest(".avatar-btn")) {
        accountMenuOpen = false;
        syncModalBackState();
        renderAccountMenu();
      }
      return;
    }

    var action = target.getAttribute("data-action");
    if (native() && action !== "modal-backdrop") {
      native().recordUserActivity();
    }

    if (action === "modal-backdrop") {
      if (ev.target === target && !(state && state.isSubmitting)) {
        activeModal = null;
        renderModal();
      }
      return;
    }
    if (action === "close-modal") {
      if (!(state && state.isSubmitting)) {
        activeModal = null;
        renderModal();
      }
      return;
    }
    if (action === "open-apk-update") {
      if (native() && typeof native().openApkUpdate === "function") {
        native().openApkUpdate();
      }
      return;
    }
    if (action === "toggle-lock") {
      if (native()) native().toggleAmountLock();
      return;
    }
    if (action === "unlock-amount") {
      if (native()) native().requestUnlock();
      return;
    }
    if (action === "toggle-account-menu") {
      accountMenuOpen = !accountMenuOpen;
      syncModalBackState();
      renderAccountMenu();
      return;
    }
    if (action === "open-lock-settings") {
      accountMenuOpen = false;
      syncModalBackState();
      renderAccountMenu();
      if (native()) native().openLockSettings();
      return;
    }
    if (action === "sign-out") {
      accountMenuOpen = false;
      syncModalBackState();
      renderAccountMenu();
      if (native()) native().signOut();
      return;
    }
    if (action === "clear-search") {
      if (native()) native().updateSearchQuery("");
      return;
    }
    if (action === "select-filter") {
      if (native()) native().selectStageFilter(target.getAttribute("data-stage") || "");
      return;
    }
    if (action === "select-month-chip") {
      var yr = parseInt(target.getAttribute("data-year"), 10) || 0;
      var mo = parseInt(target.getAttribute("data-month"), 10) || 0;
      if (yr > 0) pickerYearOverride = yr;
      if (native() && typeof native().selectMonthFilter === "function") {
        native().selectMonthFilter(yr, mo);
      }
      return;
    }
    if (action === "step-month") {
      var delta = parseInt(target.getAttribute("data-delta"), 10) || 0;
      if (delta !== 0 && native() && typeof native().stepDashboardMonth === "function") {
        native().stepDashboardMonth(delta);
      }
      return;
    }
    if (action === "select-current-month") {
      if (native() && typeof native().selectCurrentMonth === "function") {
        native().selectCurrentMonth();
      }
      return;
    }
    if (action === "clear-date-range") {
      if (native() && typeof native().clearDateRange === "function") {
        native().clearDateRange();
      }
      return;
    }
    if (action === "open-invoice-dialog") {
      if (native() && typeof native().openInvoiceDialog === "function") {
        native().openInvoiceDialog();
      }
      return;
    }
    if (action === "load-more") {
      var listKey = target.getAttribute("data-list");
      if (limits[listKey] !== undefined) {
        limits[listKey] += PAGE_SIZE;
        renderApp();
      }
      return;
    }
    if (action === "new-project") {
      pricingListExpanded = true;
      activeModal = {
        type: "project",
        id: "",
        client: "",
        projectName: "",
        quantity: 1,
        amount: "",
        unitPrice: 0,
        editDate: getTodayIso(),
        driveNumber: "",
        notes: "",
        error: ""
      };
      renderModal();
      return;
    }
    if (action === "edit-project") {
      if (!state.amountsUnlocked) {
        if (native()) {
          native().showMessage("Edit karne ke liye pehle amounts unlock karein.");
          native().requestUnlock();
        }
        return;
      }
      var p = findProjectById(target.getAttribute("data-id"));
      if (!p) return;
      pricingListExpanded = false;
      activeModal = {
        type: "project",
        id: p.id,
        client: p.client,
        projectName: p.projectName,
        quantity: p.quantity || 1,
        amount: p.amount !== undefined ? String(p.amount) : "",
        unitPrice: 0,
        editDate: p.editDate || getTodayIso(),
        driveNumber: p.driveNumber || "",
        notes: p.notes || "",
        error: ""
      };
      renderModal();
      return;
    }
    if (action === "toggle-pricing-list") {
      if (activeModal && activeModal.type === "project") {
        // Preserve in-progress field values before re-rendering modal
        var cEl = document.getElementById("pf-client");
        var nEl = document.getElementById("pf-name");
        var qEl = document.getElementById("pf-qty");
        var aEl = document.getElementById("pf-amount");
        var dEl = document.getElementById("pf-date");
        var drEl = document.getElementById("pf-drive");
        var noEl = document.getElementById("pf-notes");
        if (cEl) activeModal.client = cEl.value;
        if (nEl) activeModal.projectName = nEl.value;
        if (qEl) activeModal.quantity = Math.max(1, parseInt(qEl.value, 10) || 1);
        if (aEl) activeModal.amount = aEl.value;
        if (dEl) activeModal.editDate = dEl.value;
        if (drEl) activeModal.driveNumber = drEl.value;
        if (noEl) activeModal.notes = noEl.value;
        pricingListExpanded = !pricingListExpanded;
        renderModal();
      }
      return;
    }
    if (action === "pick-video-type") {
      if (activeModal && activeModal.type === "project") {
        var cEl2 = document.getElementById("pf-client");
        var qEl2 = document.getElementById("pf-qty");
        var dEl2 = document.getElementById("pf-date");
        var drEl2 = document.getElementById("pf-drive");
        var noEl2 = document.getElementById("pf-notes");
        var nameOnly = target.getAttribute("data-name") || "";
        var price = parseFloat(target.getAttribute("data-price")) || 0;
        var qty = qEl2 ? Math.max(1, parseInt(qEl2.value, 10) || 1) : 1;
        if (cEl2) activeModal.client = cEl2.value;
        if (dEl2) activeModal.editDate = dEl2.value;
        if (drEl2) activeModal.driveNumber = drEl2.value;
        if (noEl2) activeModal.notes = noEl2.value;
        activeModal.projectName = nameOnly;
        activeModal.quantity = qty;
        activeModal.unitPrice = price;
        activeModal.amount = String(price * qty);
        pricingListExpanded = false;
        renderModal();
      }
      return;
    }
    if (action === "workflow-next" || action === "workflow-direct-close") {
      var proj = findProjectById(target.getAttribute("data-id"));
      if (!proj) return;
      var isDirect = action === "workflow-direct-close";
      var targetStage = isDirect ? "PROJECT_CLOSE" : proj.nextStage;
      if (!targetStage) return;
      activeModal = {
        type: "workflow",
        projectId: proj.id,
        projectName: proj.projectName,
        client: proj.client,
        targetStage: targetStage,
        isDirectClose: isDirect,
        title: isDirect ? "Seedha close — Date & Time" : (proj.nextActionLabel + " — Date & Time"),
        question: isDirect ? "Project kis date aur time ko close hua?" : proj.nextPromptQuestion,
        dateIso: getTodayIso(),
        time24: getNowTime24()
      };
      renderModal();
      return;
    }
    if (action === "workflow-undo") {
      if (native()) native().revertProjectStage(target.getAttribute("data-id") || "");
      return;
    }
    if (action === "whatsapp-project") {
      var wpId = target.getAttribute("data-id") || "";
      if (wpId && native() && typeof native().openWhatsAppDelivery === "function") {
        native().openWhatsAppDelivery(wpId);
      }
      return;
    }
    if (action === "toggle-history") {
      var pid = target.getAttribute("data-id");
      expandedHistoryIds[pid] = !expandedHistoryIds[pid];
      renderApp();
      return;
    }
    if (action === "delete-project") {
      var delP = findProjectById(target.getAttribute("data-id"));
      if (!delP) return;
      activeModal = {
        type: "confirm_delete",
        entity: "project",
        id: delP.id,
        title: "Project delete karein?",
        message: '"' + delP.projectName + '" (' + delP.client + ") permanently delete ho jayega."
      };
      renderModal();
      return;
    }
    if (action === "new-shoot") {
      activeModal = {
        type: "shoot",
        id: "",
        client: "",
        functionName: "",
        shootDate: getTodayIso(),
        amount: "",
        duration: "FULL_DAY",
        style: "CANDID",
        venue: "",
        notes: ""
      };
      renderModal();
      return;
    }
    if (action === "edit-shoot") {
      if (!state.amountsUnlocked) {
        if (native()) {
          native().showMessage("Edit karne ke liye pehle amounts unlock karein.");
          native().requestUnlock();
        }
        return;
      }
      var s = findShootById(target.getAttribute("data-id"));
      if (!s) return;
      activeModal = {
        type: "shoot",
        id: s.id,
        client: s.client,
        functionName: s.functionName,
        shootDate: s.shootDate || getTodayIso(),
        amount: s.amount !== undefined ? String(s.amount) : "",
        duration: s.duration || "FULL_DAY",
        style: s.style || "CANDID",
        venue: s.venue || "",
        notes: s.notes || ""
      };
      renderModal();
      return;
    }
    if (action === "delete-shoot") {
      var delS = findShootById(target.getAttribute("data-id"));
      if (!delS) return;
      activeModal = {
        type: "confirm_delete",
        entity: "shoot",
        id: delS.id,
        title: "Shoot delete karein?",
        message: '"' + delS.functionName + '" (' + delS.client + ") permanently delete ho jayega."
      };
      renderModal();
      return;
    }
    if (action === "new-payment") {
      activeModal = {
        type: "payment",
        id: "",
        category: "EDITING",
        amount: "",
        date: getTodayIso(),
        note: ""
      };
      renderModal();
      return;
    }
    if (action === "edit-payment") {
      if (!state.amountsUnlocked) {
        if (native()) {
          native().showMessage("Edit karne ke liye pehle amounts unlock karein.");
          native().requestUnlock();
        }
        return;
      }
      var pay = findPaymentById(target.getAttribute("data-id"));
      if (!pay) return;
      activeModal = {
        type: "payment",
        id: pay.id,
        category: pay.category || "EDITING",
        amount: pay.amount !== undefined ? String(pay.amount) : "",
        date: pay.date || getTodayIso(),
        note: pay.note || ""
      };
      renderModal();
      return;
    }
    if (action === "pick-pay-cat") {
      if (activeModal && activeModal.type === "payment") {
        var pa = document.getElementById("pay-amount");
        var pd = document.getElementById("pay-date");
        var pn = document.getElementById("pay-note");
        if (pa) activeModal.amount = pa.value;
        if (pd) activeModal.date = pd.value;
        if (pn) activeModal.note = pn.value;
        activeModal.category = target.getAttribute("data-cat") || "EDITING";
        renderModal();
      }
      return;
    }
    if (action === "delete-payment") {
      var delPay = findPaymentById(target.getAttribute("data-id"));
      if (!delPay) return;
      activeModal = {
        type: "confirm_delete",
        entity: "payment",
        id: delPay.id,
        title: "Payment delete karein?",
        message: "Yeh payment entry (" + delPay.dateDisplay + ") delete ho jayegi."
      };
      renderModal();
      return;
    }
    if (action === "execute-delete") {
      if (activeModal && activeModal.type === "confirm_delete" && native()) {
        if (activeModal.entity === "project") native().deleteProject(activeModal.id);
        else if (activeModal.entity === "shoot") native().deleteShoot(activeModal.id);
        else if (activeModal.entity === "payment") native().deletePayment(activeModal.id);
      }
      activeModal = null;
      renderModal();
      return;
    }
    if (action === "backup-copy") {
      if (native()) native().copyBackupJson();
      return;
    }
    if (action === "backup-restore") {
      activeModal = { type: "backup_restore", rawJson: "", replaceExisting: false };
      renderModal();
      return;
    }
    if (action === "wipe-all-data") {
      if (native()) native().openWipeAllData();
      return;
    }
    if (action === "open-quick-update") {
      accountMenuOpen = false;
      renderAccountMenu();
      if (native() && native().openQuickUpdate) native().openQuickUpdate();
      return;
    }
    if (action === "open-monthly-invoice-dialog") {
      if (native() && native().openMonthlyInvoiceDialog) native().openMonthlyInvoiceDialog();
      return;
    }
  });

  function captureActiveModalInputs() {
    if (!activeModal) return;
    if (activeModal.type === "project") {
      var cEl = document.getElementById("pf-client");
      var nEl = document.getElementById("pf-name");
      var qEl = document.getElementById("pf-qty");
      var aEl = document.getElementById("pf-amount");
      var dEl = document.getElementById("pf-date");
      var drEl = document.getElementById("pf-drive");
      var noEl = document.getElementById("pf-notes");
      if (cEl) activeModal.client = cEl.value;
      if (nEl) activeModal.projectName = nEl.value;
      if (qEl) activeModal.quantity = qEl.value;
      if (aEl) activeModal.amount = aEl.value;
      if (dEl) activeModal.editDate = dEl.value;
      if (drEl) activeModal.driveNumber = drEl.value;
      if (noEl) activeModal.notes = noEl.value;
    } else if (activeModal.type === "workflow") {
      var wd = document.getElementById("wf-date");
      var wt = document.getElementById("wf-time");
      if (wd) activeModal.dateIso = wd.value;
      if (wt) activeModal.time24 = wt.value;
    } else if (activeModal.type === "shoot") {
      var sc = document.getElementById("sf-client");
      var sf = document.getElementById("sf-fn");
      var sd = document.getElementById("sf-date");
      var sa = document.getElementById("sf-amount");
      var sdu = document.getElementById("sf-dur");
      var ss = document.getElementById("sf-style");
      var sv = document.getElementById("sf-venue");
      var sn = document.getElementById("sf-notes");
      if (sc) activeModal.client = sc.value;
      if (sf) activeModal.functionName = sf.value;
      if (sd) activeModal.shootDate = sd.value;
      if (sa) activeModal.amount = sa.value;
      if (sdu) activeModal.duration = sdu.value;
      if (ss) activeModal.style = ss.value;
      if (sv) activeModal.venue = sv.value;
      if (sn) activeModal.notes = sn.value;
    } else if (activeModal.type === "payment") {
      var pa = document.getElementById("pay-amount");
      var pd = document.getElementById("pay-date");
      var pn = document.getElementById("pay-note");
      if (pa) activeModal.amount = pa.value;
      if (pd) activeModal.date = pd.value;
      if (pn) activeModal.note = pn.value;
    } else if (activeModal.type === "backup_restore") {
      var bj = document.getElementById("br-json");
      var br = document.getElementById("br-replace");
      if (bj) activeModal.rawJson = bj.value;
      if (br) activeModal.replaceExisting = Boolean(br.checked);
    }
  }

  window.__SAMYGRAPHER__ = {
    render: function (nextState) {
      var prevSubmitting = state ? Boolean(state.isSubmitting) : null;
      state = nextState;
      renderApp();
      if (activeModal) {
        var nextSubmitting = Boolean(nextState && nextState.isSubmitting);
        var modalRoot = document.getElementById("modal-root");
        var modalAlreadyMounted = modalRoot && modalRoot.children.length > 0;
        if (!modalAlreadyMounted || prevSubmitting !== nextSubmitting) {
          captureActiveModalInputs();
          var focused = document.activeElement;
          var focusedId = focused && modalRoot && modalRoot.contains(focused) ? focused.id : null;
          var selStart = focusedId && typeof focused.selectionStart === "number" ? focused.selectionStart : null;
          var selEnd = focusedId && typeof focused.selectionEnd === "number" ? focused.selectionEnd : null;
          var sheet = modalRoot ? modalRoot.querySelector(".modal-sheet") : null;
          var sheetScrollTop = sheet ? sheet.scrollTop : 0;
          renderModal();
          var newSheet = modalRoot ? modalRoot.querySelector(".modal-sheet") : null;
          if (newSheet && sheetScrollTop > 0) newSheet.scrollTop = sheetScrollTop;
          if (focusedId) {
            var restored = document.getElementById(focusedId);
            if (restored && typeof restored.focus === "function") {
              restored.focus();
              if (selStart !== null && selEnd !== null && typeof restored.setSelectionRange === "function") {
                try { restored.setSelectionRange(selStart, selEnd); } catch (_) {}
              }
            }
          }
        }
      }
    },
    onNativeEvent: function (eventName) {
      if (
        eventName === "project_saved" ||
        eventName === "workflow_updated" ||
        eventName === "shoot_saved" ||
        eventName === "payment_saved" ||
        eventName === "backup_restored"
      ) {
        activeModal = null;
        renderModal();
      } else if (eventName === "data_wiped") {
        activeModal = null;
        accountMenuOpen = false;
        expandedHistoryIds = {};
        limits = { edited: PAGE_SIZE, general: PAGE_SIZE, shoots: PAGE_SIZE, payments: PAGE_SIZE };
        renderModal();
        renderAccountMenu();
        window.scrollTo({ top: 0, behavior: "smooth" });
      }
    },
    handleBack: function () {
      return closeOverlays();
    }
  };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", function () {
      if (native()) native().onAppReady();
    });
  } else {
    if (native()) native().onAppReady();
  }
})();
