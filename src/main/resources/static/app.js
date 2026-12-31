(() => {
  'use strict';

  const DEMO_DEFAULT_PWD = 'ServiceDesk@2026';
  const STORAGE_TOKEN_KEY = 'sd_access_token';
  const STORAGE_USER_KEY = 'sd_current_user';

  let state = {
    token: sessionStorage.getItem(STORAGE_TOKEN_KEY) || null,
    user: JSON.parse(sessionStorage.getItem(STORAGE_USER_KEY) || 'null'),
    categories: [],
    assets: [],
    technicians: [],
    currentTicketId: null,
    chatMessages: [],
    chatReadReceipts: [],
    chatCanSend: false,
    chatCanSendInternal: false,
    stompClient: null,
    typingTimer: null,
    typingClearTimers: new Map(),
    notifiedSlaIds: new Set()
  };

  function requestNotificationPermission() {
    if (!('Notification' in window)) return;
    if (Notification.permission === 'default') {
      Notification.requestPermission().catch(() => {});
    }
  }

  function notifyDesktop(title, body) {
    if (!('Notification' in window) || Notification.permission !== 'granted') return;
    try {
      new Notification(title, { body });
    } catch (_) {
      // ignora em ambientes sem suporte a toast nativo
    }
  }

  // Utilitários seguros de DOM (zero innerHTML com dados dinâmicos)
  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined && text !== null) node.textContent = String(text);
    return node;
  }

  function clearChildren(node) {
    while (node.firstChild) {
      node.removeChild(node.firstChild);
    }
  }

  function formatDateTime(iso) {
    if (!iso) return '—';
    const d = new Date(iso);
    return Number.isNaN(d.getTime()) ? String(iso) : d.toLocaleString('pt-BR');
  }

  function showToast(message, isError = false) {
    const region = document.getElementById('toast-region');
    const item = el('div', isError ? 'toast error' : 'toast', message);
    region.appendChild(item);
    setTimeout(() => item.remove(), 4500);
  }

  async function apiFetch(path, options = {}) {
    const headers = { 'Accept': 'application/json', ...(options.headers || {}) };
    if (options.body && !(options.body instanceof FormData)) {
      headers['Content-Type'] = 'application/json';
    }
    if (state.token) {
      headers['Authorization'] = `Bearer ${state.token}`;
    }

    const response = await fetch(path, { ...options, headers });
    if (response.status === 401 && path !== '/api/auth/login') {
      logout();
      throw new Error('Sessão expirada ou não autenticada.');
    }

    const text = await response.text();
    const payload = text ? JSON.parse(text) : null;

    if (!response.ok) {
      let msg = (payload && payload.message) ? payload.message : `Erro HTTP ${response.status}`;
      if (payload && payload.fieldErrors) {
        const details = Object.entries(payload.fieldErrors)
          .map(([k, v]) => `${k}: ${v}`)
          .join(' | ');
        if (details) msg = `${msg} (${details})`;
      }
      throw new Error(msg);
    }
    return payload;
  }

  function slaBadgeClass(slaStatus) {
    switch (slaStatus) {
      case 'VENCIDO': return 'badge badge-danger';
      case 'EM_RISCO': return 'badge badge-warning';
      case 'PAUSADO': return 'badge badge-paused';
      case 'NO_PRAZO':
      case 'CUMPRIDO': return 'badge badge-success';
      default: return 'badge badge-neutral';
    }
  }

  function priorityBadgeClass(priority) {
    switch (priority) {
      case 'CRITICA': return 'badge badge-danger';
      case 'ALTA': return 'badge badge-warning';
      case 'MEDIA': return 'badge badge-neutral';
      default: return 'badge badge-success';
    }
  }

  function formatSlaText(sla) {
    if (!sla) return '—';
    if (sla.slaStatus === 'PAUSADO') {
      return `PAUSADO (${sla.remainingResolutionMinutes ?? 0} min congelados)`;
    }
    if (sla.slaStatus === 'CUMPRIDO' || sla.slaStatus === 'CANCELADO') {
      return sla.slaStatus;
    }
    const min = sla.remainingResolutionMinutes;
    if (min === null || min === undefined) return sla.slaStatus;
    const absHours = (Math.abs(min) / 60).toFixed(1);
    return min < 0 ? `${sla.slaStatus} (-${absHours}h)` : `${sla.slaStatus} (${absHours}h rest.)`;
  }

  // Autenticação e Sessão
  function applySessionUI() {
    const loginView = document.getElementById('login-view');
    const workspaceView = document.getElementById('workspace-view');
    const sessionBar = document.getElementById('user-session-bar');
    const sessionInfo = document.getElementById('session-user-info');
    const navKpis = document.getElementById('nav-tab-kpis');
    const navAdmin = document.getElementById('nav-tab-admin');

    if (!state.token || !state.user) {
      loginView.hidden = false;
      workspaceView.hidden = true;
      sessionBar.hidden = true;
      return;
    }

    loginView.hidden = true;
    workspaceView.hidden = false;
    sessionBar.hidden = false;
    sessionInfo.textContent = `${state.user.name} [${state.user.role}] — ${state.user.department}`;

    const isAdmin = state.user.role === 'ADMIN';
    navKpis.hidden = !isAdmin;
    navAdmin.hidden = !isAdmin;

    const scopeCaption = document.getElementById('tickets-scope-caption');
    if (state.user.role === 'SOLICITANTE') {
      scopeCaption.textContent = 'Exibindo exclusivamente os chamados abertos por você.';
    } else if (state.user.role === 'TECNICO') {
      scopeCaption.textContent = 'Exibindo chamados das suas filas de atendimento e atribuídos a você.';
    } else {
      scopeCaption.textContent = 'Visão administrativa global de todas as filas de atendimento.';
    }

    activateTab('tab-tickets');
    bootstrapWorkspaceData();
  }

  function disconnectChat() {
    if (state.typingTimer) {
      clearTimeout(state.typingTimer);
      state.typingTimer = null;
    }
    for (const timer of state.typingClearTimers.values()) {
      clearTimeout(timer);
    }
    state.typingClearTimers.clear();
    if (state.stompClient) {
      state.stompClient.disconnect();
      state.stompClient = null;
    }
    setChatBadge('Desconectado', 'badge badge-neutral');
    const typingEl = document.getElementById('chat-typing-indicator');
    if (typingEl) typingEl.textContent = '';
  }

  function setChatBadge(text, cls) {
    const badge = document.getElementById('chat-conn-badge');
    if (!badge) return;
    badge.textContent = text;
    badge.className = cls;
  }

  function logout() {
    disconnectChat();
    state.token = null;
    state.user = null;
    sessionStorage.removeItem(STORAGE_TOKEN_KEY);
    sessionStorage.removeItem(STORAGE_USER_KEY);
    applySessionUI();
  }

  async function bootstrapWorkspaceData() {
    try {
      const promises = [
        apiFetch('/api/categories'),
        apiFetch('/api/assets'),
        loadTickets()
      ];
      if (state.user.role === 'ADMIN' || state.user.role === 'TECNICO') {
        promises.push(apiFetch('/api/users/technicians'));
        promises.push(loadSlaAlerts());
      } else {
        document.getElementById('sla-alerts-banner').hidden = true;
      }

      const results = await Promise.all(promises);
      state.categories = results[0] || [];
      state.assets = results[1] || [];
      if (state.user.role === 'ADMIN' || state.user.role === 'TECNICO') {
        state.technicians = results[3] || [];
      }
      populateSelectOptions();
    } catch (err) {
      showToast(err.message, true);
    }
  }

  function populateSelectOptions() {
    const catSelect = document.getElementById('nt-category');
    clearChildren(catSelect);
    for (const c of state.categories) {
      const opt = el('option', null, `${c.name} (${c.queueCode} — SLA ${c.slaResolutionHours}h)`);
      opt.value = String(c.id);
      catSelect.appendChild(opt);
    }

    const assetSelect = document.getElementById('nt-asset');
    clearChildren(assetSelect);
    const noneOpt = el('option', null, 'Nenhum equipamento vinculado');
    noneOpt.value = '';
    assetSelect.appendChild(noneOpt);
    for (const a of state.assets) {
      const opt = el('option', null, `${a.assetTag} — ${a.hostname} (${a.assetType})`);
      opt.value = String(a.id);
      assetSelect.appendChild(opt);
    }

    const techSelect = document.getElementById('at-tech');
    clearChildren(techSelect);
    for (const t of state.technicians) {
      const opt = el('option', null, `${t.name} (${t.department})`);
      opt.value = String(t.id);
      techSelect.appendChild(opt);
    }
  }

  async function loadSlaAlerts() {
    const banner = document.getElementById('sla-alerts-banner');
    const list = document.getElementById('sla-alerts-list');
    const countBadge = document.getElementById('sla-alerts-count');

    const alerts = await apiFetch('/api/kpis/sla-alerts');
    clearChildren(list);
    if (!alerts || alerts.length === 0) {
      banner.hidden = true;
      return;
    }

    banner.hidden = false;
    countBadge.textContent = `${alerts.length} chamado(s) crítico(s)`;
    const freshAlerts = alerts.filter((t) => !state.notifiedSlaIds.has(t.id));
    for (const t of alerts) {
      state.notifiedSlaIds.add(t.id);
      const li = el('li');
      const btn = el('button', 'btn-link', `${t.code} — ${t.title}`);
      btn.type = 'button';
      btn.addEventListener('click', () => openTicketDetail(t.id));
      li.appendChild(btn);
      li.appendChild(document.createTextNode(` [${formatSlaText(t.sla)} | Fila: ${t.queueCode}]`));
      list.appendChild(li);
    }
    if (freshAlerts.length > 0 && (document.hidden || !document.hasFocus())) {
      const sample = freshAlerts[0];
      notifyDesktop(
        `Alerta de SLA (${freshAlerts.length})`,
        `${sample.code} — ${sample.title} [${sample.sla?.slaStatus}]`
      );
    }
  }

  async function loadTickets() {
    const status = document.getElementById('filter-status').value;
    const priority = document.getElementById('filter-priority').value;
    const slaStatus = document.getElementById('filter-sla').value;

    const params = new URLSearchParams();
    if (status) params.set('status', status);
    if (priority) params.set('priority', priority);
    if (slaStatus) params.set('slaStatus', slaStatus);

    const qs = params.toString();
    const tickets = await apiFetch(qs ? `/api/tickets?${qs}` : '/api/tickets');
    renderTicketsTable(tickets);
  }

  function renderTicketsTable(tickets) {
    const tbody = document.getElementById('tickets-tbody');
    clearChildren(tbody);

    if (!tickets || tickets.length === 0) {
      const tr = el('tr');
      const td = el('td', null, 'Nenhum chamado encontrado para os filtros selecionados.');
      td.colSpan = 9;
      tr.appendChild(td);
      tbody.appendChild(tr);
      return;
    }

    for (const t of tickets) {
      const tr = el('tr');

      const thCode = el('th', null, t.code);
      thCode.scope = 'row';
      tr.appendChild(thCode);

      tr.appendChild(el('td', 'cell-title', t.title));
      tr.appendChild(el('td', null, `${t.categoryName} (${t.queueCode})`));
      tr.appendChild(el('td', null, t.requesterName));
      tr.appendChild(el('td', null, t.technicianName || 'Não atribuído'));

      const tdPrio = el('td');
      tdPrio.appendChild(el('span', priorityBadgeClass(t.priority), t.priority));
      tr.appendChild(tdPrio);

      const tdStatus = el('td');
      tdStatus.appendChild(el('span', 'badge badge-neutral', t.status));
      tr.appendChild(tdStatus);

      const tdSla = el('td');
      tdSla.appendChild(el('span', slaBadgeClass(t.sla?.slaStatus), formatSlaText(t.sla)));
      tr.appendChild(tdSla);

      const tdAct = el('td');
      const btn = el('button', 'btn btn-secondary btn-sm', 'Detalhes');
      btn.type = 'button';
      btn.addEventListener('click', () => openTicketDetail(t.id));
      tdAct.appendChild(btn);
      tr.appendChild(tdAct);

      tbody.appendChild(tr);
    }
  }

  // Detalhes do Chamado (Modal <dialog>)
  async function openTicketDetail(ticketId) {
    try {
      const detail = await apiFetch(`/api/tickets/${ticketId}`);
      state.currentTicketId = detail.id;
      renderTicketDetail(detail);
      const dlg = document.getElementById('ticket-detail-dialog');
      if (!dlg.open) dlg.showModal();
    } catch (err) {
      showToast(err.message, true);
    }
  }

  function renderTicketDetail(t) {
    document.getElementById('detail-ticket-code').textContent = `${t.code} • ${t.queueCode}`;
    document.getElementById('detail-ticket-heading').textContent = t.title;

    const metaGrid = document.getElementById('detail-meta-grid');
    clearChildren(metaGrid);
    const pairs = [
      ['Status Atual', t.status],
      ['Prioridade', t.priority],
      ['Situação SLA', formatSlaText(t.sla)],
      ['Prazo Resolução', formatDateTime(t.sla?.effectiveResolutionDueAt)],
      ['Tempo Pausado', `${t.sla?.totalPausedMinutes ?? 0} min`],
      ['Solicitante', `${t.requesterName} (${t.requesterDepartment})`],
      ['Técnico', t.technicianName || 'Não atribuído'],
      ['Ativo Vinculado', t.assetTag ? `${t.assetTag} (${t.assetHostname})` : 'Nenhum'],
      ['Abertura', formatDateTime(t.openedAt)]
    ];
    for (const [label, val] of pairs) {
      const item = el('div');
      item.appendChild(el('strong', null, `${label}: `));
      item.appendChild(el('span', null, val));
      metaGrid.appendChild(item);
    }

    document.getElementById('detail-description-box').textContent = t.description;

    const resBox = document.getElementById('detail-resolution-box');
    if (t.resolutionSummary) {
      resBox.hidden = false;
      resBox.textContent = `Solução Registrada: ${t.resolutionSummary}`;
    } else if (t.cancellationReason) {
      resBox.hidden = false;
      resBox.textContent = `Motivo do Cancelamento: ${t.cancellationReason}`;
    } else {
      resBox.hidden = true;
    }

    // Opções válidas de transição conforme perfil e status atual
    const statusSelect = document.getElementById('tr-status');
    clearChildren(statusSelect);
    const allowedTransitions = computeAllowedTransitions(t.status, state.user.role);
    const transitionForm = document.getElementById('transition-status-form');

    if (allowedTransitions.length === 0) {
      transitionForm.hidden = true;
    } else {
      transitionForm.hidden = false;
      for (const st of allowedTransitions) {
        const opt = el('option', null, st);
        opt.value = st;
        statusSelect.appendChild(opt);
      }
      toggleSolutionField();
    }

    // Comentários e Chat em tempo real são inicializados via initTicketChat()
    const isTechOrAdmin = state.user.role === 'TECNICO' || state.user.role === 'ADMIN';
    const isTerminal = t.status === 'FECHADO' || t.status === 'CANCELADO';
    document.getElementById('tech-management-controls').hidden = !isTechOrAdmin || isTerminal;
    document.getElementById('cp-priority').value = t.priority;

    // Auditoria
    const auditList = document.getElementById('detail-audit-list');
    clearChildren(auditList);
    for (const a of (t.auditLogs || [])) {
      const transition = a.oldValue ? `${a.oldValue} → ${a.newValue}` : `${a.newValue}`;
      const note = a.justification ? ` | Obs.: ${a.justification}` : '';
      const text = `[${formatDateTime(a.changedAt)}] ${a.changedByName} (${a.changedByRole}) • ${a.fieldName}: ${transition}${note}`;
      auditList.appendChild(el('li', 'audit-item', text));
    }

    initTicketChat(t.id);
  }

  async function initTicketChat(ticketId) {
    disconnectChat();
    const banner = document.getElementById('chat-info-banner');
    const form = document.getElementById('add-comment-form');
    const internalRow = document.getElementById('internal-note-row');
    const receiptsEl = document.getElementById('chat-read-receipts');

    banner.hidden = true;
    banner.className = 'chat-banner';
    receiptsEl.textContent = '';

    try {
      const page = await apiFetch(`/api/tickets/${ticketId}/messages?page=0&size=50`);
      state.chatMessages = page.messages || [];
      state.chatReadReceipts = page.readReceipts || [];
      state.chatCanSend = Boolean(page.canSend);
      state.chatCanSendInternal = Boolean(page.canSendInternalNote);

      renderChatMessages();
      renderReadReceipts();

      internalRow.hidden = !state.chatCanSendInternal;
      form.hidden = !state.chatCanSend;

      if (!page.hasAssignedTechnician) {
        banner.textContent = 'Ainda não há técnico atribuído a este chamado. O chat está restrito ao solicitante dono e administradores até a atribuição.';
        banner.hidden = false;
      } else if (!page.canSend) {
        banner.textContent = 'Este chamado está encerrado (somente leitura no chat).';
        banner.hidden = false;
      }

      if (state.chatMessages.length > 0) {
        const lastMsg = state.chatMessages[state.chatMessages.length - 1];
        markMessageRead(ticketId, lastMsg.id);
      }

      connectTicketStomp(ticketId, page.canSendInternalNote || state.user.role === 'ADMIN' || (state.user.role === 'TECNICO' && page.assignedTechnicianId === state.user.id));
    } catch (err) {
      state.chatMessages = [];
      state.chatCanSend = false;
      state.chatCanSendInternal = false;
      renderChatMessages();
      internalRow.hidden = true;
      form.hidden = true;
      banner.textContent = err.message || 'Você não possui permissão para acessar o chat deste chamado.';
      banner.className = 'chat-banner restricted';
      banner.hidden = false;
      setChatBadge('Acesso restrito', 'badge badge-danger');
    }
  }

  function renderChatMessages() {
    const commentsList = document.getElementById('detail-comments-list');
    clearChildren(commentsList);
    if (!state.chatMessages || state.chatMessages.length === 0) {
      commentsList.appendChild(el('li', 'muted', 'Nenhuma mensagem registrada ainda.'));
      return;
    }

    for (const c of state.chatMessages) {
      let cls = 'comment-item';
      if (c.internalNote) {
        cls += ' internal';
      } else if (state.user && c.authorId === state.user.id) {
        cls += ' own';
      }
      const li = el('li', cls);
      const header = el('div');
      header.appendChild(el('strong', null, `${c.authorName} [${c.authorRole}]`));
      if (c.internalNote) {
        header.appendChild(document.createTextNode(' '));
        header.appendChild(el('span', 'badge badge-warning', 'NOTA INTERNA'));
      }
      header.appendChild(el('span', 'muted', ` • ${formatDateTime(c.createdAt)}`));
      li.appendChild(header);
      li.appendChild(el('div', null, c.content));
      commentsList.appendChild(li);
    }

    const box = document.getElementById('chat-messages-box');
    if (box) {
      box.scrollTop = box.scrollHeight;
    }
  }

  function renderReadReceipts() {
    const receiptsEl = document.getElementById('chat-read-receipts');
    if (!receiptsEl) return;
    const others = (state.chatReadReceipts || []).filter((r) => state.user && r.userId !== state.user.id);
    if (others.length === 0) {
      receiptsEl.textContent = '';
      return;
    }
    const summary = others
      .map((r) => `Lido por ${r.userName} (${formatDateTime(r.readAt)})`)
      .join(' • ');
    receiptsEl.textContent = summary;
  }

  async function markMessageRead(ticketId, messageId) {
    if (!ticketId || !messageId) return;
    try {
      await apiFetch(`/api/tickets/${ticketId}/messages/${messageId}/read`, { method: 'POST' });
    } catch (_) {
      // ignora silenciosamente se não for possível registrar leitura
    }
  }

  function connectTicketStomp(ticketId, subscribeInternal) {
    if (!window.MiniStompClient || !state.token) return;
    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const wsUrl = `${protocol}//${window.location.host}/ws`;
    const client = new window.MiniStompClient(wsUrl);
    state.stompClient = client;

    setChatBadge('Conectando...', 'badge badge-warning');

    client.connect(
      state.token,
      () => {
        if (state.currentTicketId !== ticketId) {
          client.disconnect();
          return;
        }
        setChatBadge('Conectado (tempo real)', 'badge badge-success');

        const onChatFrame = (frame) => {
          try {
            const msg = JSON.parse(frame.body);
            if (!state.chatMessages.some((m) => m.id === msg.id)) {
              state.chatMessages.push(msg);
              renderChatMessages();
            }
            if (state.user && msg.authorId !== state.user.id) {
              markMessageRead(ticketId, msg.id);
              if (document.hidden || !document.hasFocus()) {
                const prefix = msg.internalNote ? '[Nota Interna] ' : '';
                const preview = String(msg.content || '').slice(0, 110);
                notifyDesktop(`${prefix}${msg.authorName}`, preview);
              }
            }
          } catch (_) {
            // ignora frame malformado
          }
        };

        client.subscribe(`/topic/tickets/${ticketId}/chat`, onChatFrame);

        if (subscribeInternal) {
          client.subscribe(`/topic/tickets/${ticketId}/chat/internal`, onChatFrame);
        }

        client.subscribe(`/topic/tickets/${ticketId}/chat/typing`, (frame) => {
          try {
            const ev = JSON.parse(frame.body);
            if (!state.user || ev.userId === state.user.id) return;
            const indicator = document.getElementById('chat-typing-indicator');
            if (ev.typing) {
              indicator.textContent = `${ev.userName} está digitando...`;
              if (state.typingClearTimers.has(ev.userId)) {
                clearTimeout(state.typingClearTimers.get(ev.userId));
              }
              const timer = setTimeout(() => {
                indicator.textContent = '';
                state.typingClearTimers.delete(ev.userId);
              }, 3000);
              state.typingClearTimers.set(ev.userId, timer);
            } else {
              indicator.textContent = '';
            }
          } catch (_) {
            // ignora erro de parse
          }
        });

        client.subscribe(`/topic/tickets/${ticketId}/chat/read`, (frame) => {
          try {
            const receipt = JSON.parse(frame.body);
            const idx = state.chatReadReceipts.findIndex((r) => r.userId === receipt.userId);
            if (idx >= 0) {
              state.chatReadReceipts[idx] = receipt;
            } else {
              state.chatReadReceipts.push(receipt);
            }
            renderReadReceipts();
          } catch (_) {
            // ignora erro de parse
          }
        });
      },
      (errMsg) => {
        setChatBadge('Fallback REST', 'badge badge-warning');
        if (errMsg) showToast(`WebSocket: ${errMsg}`, true);
      }
    );
  }

  function computeAllowedTransitions(currentStatus, role) {
    if (currentStatus === 'FECHADO' || currentStatus === 'CANCELADO') return [];
    const isStaff = role === 'TECNICO' || role === 'ADMIN';
    switch (currentStatus) {
      case 'ABERTO':
        return isStaff ? ['EM_ATENDIMENTO', 'CANCELADO'] : ['CANCELADO'];
      case 'EM_ATENDIMENTO':
        return isStaff ? ['AGUARDANDO_USUARIO', 'RESOLVIDO', 'CANCELADO'] : ['CANCELADO'];
      case 'AGUARDANDO_USUARIO':
        return ['EM_ATENDIMENTO', 'CANCELADO'];
      case 'RESOLVIDO':
        return ['FECHADO', 'EM_ATENDIMENTO'];
      default:
        return [];
    }
  }

  function toggleSolutionField() {
    const selected = document.getElementById('tr-status').value;
    const grp = document.getElementById('tr-solution-group');
    const txt = document.getElementById('tr-solution');
    const isResolvido = selected === 'RESOLVIDO';
    grp.hidden = !isResolvido;
    txt.required = isResolvido;
  }

  // KPIs e Cadastros Base (ADMIN)
  async function loadKpis() {
    try {
      const kpi = await apiFetch('/api/kpis/summary');
      const grid = document.getElementById('kpi-cards');
      clearChildren(grid);

      const cards = [
        ['Total de Chamados', kpi.totalTickets],
        ['Ativos na Fila', kpi.openActiveTickets],
        ['Cumprimento SLA Resolução', `${kpi.slaResolutionCompliancePercent}%`],
        ['Cumprimento 1ª Resposta', `${kpi.slaFirstResponseCompliancePercent}%`],
        ['MTTR Líquido', `${kpi.mttrHours} h`],
        ['Em Risco / Vencidos', `${kpi.activeSlaBreakdown.emRisco} / ${kpi.activeSlaBreakdown.vencidos}`]
      ];

      for (const [label, val] of cards) {
        const card = el('div', 'kpi-card');
        card.appendChild(el('span', 'kpi-label', label));
        card.appendChild(el('strong', 'kpi-value', val));
        grid.appendChild(card);
      }

      const catList = document.getElementById('kpi-by-category');
      clearChildren(catList);
      for (const c of kpi.volumeByCategory) {
        catList.appendChild(el('li', 'metric-item', `${c.categoryName} (${c.queueCode}): ${c.totalTickets} chamado(s)`));
      }

      const techList = document.getElementById('kpi-by-tech');
      clearChildren(techList);
      for (const t of kpi.volumeByTechnician) {
        techList.appendChild(el('li', 'metric-item', `${t.technicianName}: ${t.assignedTickets} atribuído(s) | ${t.resolvedTickets} resolvido(s)`));
      }
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async function loadAdminUsers() {
    try {
      const users = await apiFetch('/api/users');
      const ul = document.getElementById('admin-users-list');
      clearChildren(ul);
      for (const u of users) {
        const statusLabel = u.active ? 'ATIVO' : 'INATIVO';
        ul.appendChild(el('li', 'metric-item', `${u.name} (${u.email}) — ${u.department} • [${u.role}] • ${statusLabel}`));
      }
    } catch (err) {
      showToast(err.message, true);
    }
  }

  function activateTab(tabId) {
    for (const btn of document.querySelectorAll('.tab-btn')) {
      btn.classList.toggle('active', btn.dataset.tab === tabId);
    }
    for (const panel of document.querySelectorAll('.tab-panel')) {
      panel.hidden = panel.id !== tabId;
    }
    if (tabId === 'tab-kpis' && state.user?.role === 'ADMIN') loadKpis();
    if (tabId === 'tab-admin' && state.user?.role === 'ADMIN') loadAdminUsers();
  }

  function setupLightDismiss(dialog) {
    let pressedOutside = false;
    const isOutside = (e) => {
      const r = dialog.getBoundingClientRect();
      return e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom;
    };
    dialog.addEventListener('pointerdown', (e) => { pressedOutside = isOutside(e); });
    dialog.addEventListener('pointerup', (e) => {
      if (pressedOutside && isOutside(e)) dialog.close();
    });
  }

  // Event Listeners
  document.addEventListener('DOMContentLoaded', () => {
    // Atalhos demo
    for (const btn of document.querySelectorAll('.demo-fill')) {
      btn.addEventListener('click', () => {
        document.getElementById('login-email').value = btn.dataset.email;
        document.getElementById('login-password').value = DEMO_DEFAULT_PWD;
      });
    }

    // Mostrar/ocultar senha acessível
    const togglePwdBtn = document.getElementById('btn-toggle-pwd');
    togglePwdBtn.addEventListener('click', () => {
      const pwdInput = document.getElementById('login-password');
      const showing = pwdInput.type === 'text';
      pwdInput.type = showing ? 'password' : 'text';
      togglePwdBtn.setAttribute('aria-pressed', String(!showing));
      togglePwdBtn.textContent = showing ? 'Mostrar senha' : 'Ocultar senha';
    });

    // Login submit
    const loginForm = document.getElementById('login-form');
    loginForm.addEventListener('submit', async (e) => {
      e.preventDefault();
      const errNode = document.getElementById('login-error');
      errNode.hidden = true;
      if (!loginForm.checkValidity()) {
        const firstInvalid = loginForm.querySelector(':invalid');
        if (firstInvalid) firstInvalid.focus();
        return;
      }
      const submitBtn = document.getElementById('btn-login-submit');
      submitBtn.disabled = true;
      try {
        const data = await apiFetch('/api/auth/login', {
          method: 'POST',
          body: JSON.stringify({
            email: document.getElementById('login-email').value.trim(),
            password: document.getElementById('login-password').value
          })
        });
        state.token = data.accessToken;
        state.user = data.user;
        sessionStorage.setItem(STORAGE_TOKEN_KEY, data.accessToken);
        sessionStorage.setItem(STORAGE_USER_KEY, JSON.stringify(data.user));
        loginForm.reset();
        requestNotificationPermission();
        applySessionUI();
        showToast(`Bem-vindo(a), ${data.user.name}!`);
      } catch (err) {
        errNode.textContent = err.message;
        errNode.hidden = false;
      } finally {
        submitBtn.disabled = false;
      }
    });

    document.getElementById('btn-logout').addEventListener('click', logout);

    // Abas
    for (const btn of document.querySelectorAll('.tab-btn')) {
      btn.addEventListener('click', () => activateTab(btn.dataset.tab));
    }

    // Filtros
    document.getElementById('ticket-filter-form').addEventListener('submit', (e) => {
      e.preventDefault();
      loadTickets().catch((err) => showToast(err.message, true));
    });
    document.getElementById('btn-reset-filters').addEventListener('click', () => {
      document.getElementById('ticket-filter-form').reset();
      loadTickets().catch((err) => showToast(err.message, true));
    });

    // Modal Novo Chamado
    const newTicketDlg = document.getElementById('new-ticket-dialog');
    setupLightDismiss(newTicketDlg);
    document.getElementById('btn-open-new-ticket').addEventListener('click', () => newTicketDlg.showModal());
    document.getElementById('btn-close-new-ticket').addEventListener('click', () => newTicketDlg.close());
    document.getElementById('btn-cancel-new-ticket').addEventListener('click', () => newTicketDlg.close());

    document.getElementById('new-ticket-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const form = e.currentTarget;
      if (!form.checkValidity()) {
        form.reportValidity();
        return;
      }
      const fd = new FormData(form);
      const assetVal = fd.get('assetId');
      try {
        await apiFetch('/api/tickets', {
          method: 'POST',
          body: JSON.stringify({
            title: fd.get('title'),
            description: fd.get('description'),
            categoryId: Number(fd.get('categoryId')),
            assetId: assetVal ? Number(assetVal) : null,
            priority: fd.get('priority') || 'MEDIA'
          })
        });
        form.reset();
        newTicketDlg.close();
        showToast('Chamado registrado com sucesso!');
        await refreshOperationalViews();
      } catch (err) {
        showToast(err.message, true);
      }
    });

    // Modal Detalhes do Chamado
    const detailDlg = document.getElementById('ticket-detail-dialog');
    setupLightDismiss(detailDlg);
    detailDlg.addEventListener('close', () => {
      disconnectChat();
      state.currentTicketId = null;
    });
    document.getElementById('btn-close-detail').addEventListener('click', () => detailDlg.close());
    document.getElementById('tr-status').addEventListener('change', toggleSolutionField);

    // Indicador de digitação + Enter para enviar (IME-safe)
    const chatInput = document.getElementById('cm-content');
    chatInput.addEventListener('input', () => {
      if (!state.currentTicketId || !state.stompClient || !state.stompClient.connected) return;
      state.stompClient.send(`/app/tickets/${state.currentTicketId}/chat.typing`, { typing: true });
      if (state.typingTimer) clearTimeout(state.typingTimer);
      state.typingTimer = setTimeout(() => {
        if (state.currentTicketId && state.stompClient && state.stompClient.connected) {
          state.stompClient.send(`/app/tickets/${state.currentTicketId}/chat.typing`, { typing: false });
        }
      }, 1500);
    });
    chatInput.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
        e.preventDefault();
        document.getElementById('add-comment-form').requestSubmit();
      }
    });

    document.getElementById('transition-status-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!state.currentTicketId) return;
      try {
        const updated = await apiFetch(`/api/tickets/${state.currentTicketId}/status`, {
          method: 'PATCH',
          body: JSON.stringify({
            status: document.getElementById('tr-status').value,
            justification: document.getElementById('tr-justification').value,
            resolutionSummary: document.getElementById('tr-solution').value
          })
        });
        document.getElementById('tr-justification').value = '';
        document.getElementById('tr-solution').value = '';
        renderTicketDetail(updated);
        showToast('Status atualizado e registrado na auditoria.');
        await refreshOperationalViews();
      } catch (err) {
        showToast(err.message, true);
      }
    });

    document.getElementById('change-priority-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!state.currentTicketId) return;
      try {
        const updated = await apiFetch(`/api/tickets/${state.currentTicketId}/priority`, {
          method: 'PATCH',
          body: JSON.stringify({
            priority: document.getElementById('cp-priority').value,
            justification: 'Reclassificação técnica via painel'
          })
        });
        renderTicketDetail(updated);
        showToast('Prioridade atualizada.');
        await refreshOperationalViews();
      } catch (err) {
        showToast(err.message, true);
      }
    });

    document.getElementById('assign-tech-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!state.currentTicketId) return;
      try {
        const updated = await apiFetch(`/api/tickets/${state.currentTicketId}/assign`, {
          method: 'PATCH',
          body: JSON.stringify({
            technicianId: Number(document.getElementById('at-tech').value),
            justification: 'Atribuição técnica via painel'
          })
        });
        renderTicketDetail(updated);
        showToast('Técnico atribuído ao chamado.');
        await refreshOperationalViews();
      } catch (err) {
        showToast(err.message, true);
      }
    });

    document.getElementById('add-comment-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      if (!state.currentTicketId) return;
      const contentEl = document.getElementById('cm-content');
      const internalEl = document.getElementById('cm-internal');
      const content = contentEl.value.trim();
      if (!content) return;

      const payload = {
        content,
        internalNote: Boolean(internalEl.checked && state.chatCanSendInternal)
      };

      try {
        const sentViaWs = state.stompClient
          && state.stompClient.connected
          && state.stompClient.send(`/app/tickets/${state.currentTicketId}/chat.send`, payload);

        if (sentViaWs) {
          state.stompClient.send(`/app/tickets/${state.currentTicketId}/chat.typing`, { typing: false });
        } else {
          // Fallback REST caso WebSocket não esteja disponível
          const saved = await apiFetch(`/api/tickets/${state.currentTicketId}/messages`, {
            method: 'POST',
            body: JSON.stringify(payload)
          });
          if (!state.chatMessages.some((m) => m.id === saved.id)) {
            state.chatMessages.push(saved);
            renderChatMessages();
          }
        }

        contentEl.value = '';
        internalEl.checked = false;
        await refreshOperationalViews();
      } catch (err) {
        showToast(err.message, true);
      }
    });

    // KPIs e Cadastros Admin
    document.getElementById('btn-refresh-kpis').addEventListener('click', loadKpis);

    document.getElementById('create-user-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const form = e.currentTarget;
      const fd = new FormData(form);
      try {
        await apiFetch('/api/users', {
          method: 'POST',
          body: JSON.stringify({
            name: fd.get('name'),
            email: fd.get('email'),
            department: fd.get('department'),
            password: fd.get('password'),
            role: fd.get('role')
          })
        });
        form.reset();
        showToast('Usuário criado com hash BCrypt!');
        await loadAdminUsers();
      } catch (err) {
        showToast(err.message, true);
      }
    });

    document.getElementById('create-category-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const form = e.currentTarget;
      const fd = new FormData(form);
      try {
        await apiFetch('/api/categories', {
          method: 'POST',
          body: JSON.stringify({
            name: fd.get('name'),
            queueCode: fd.get('queueCode'),
            description: fd.get('description'),
            slaFirstResponseHours: Number(fd.get('slaFirstResponseHours')),
            slaResolutionHours: Number(fd.get('slaResolutionHours')),
            active: true
          })
        });
        form.reset();
        showToast('Fila de atendimento cadastrada!');
        await bootstrapWorkspaceData();
      } catch (err) {
        showToast(err.message, true);
      }
    });

    applySessionUI();
  });

  async function refreshOperationalViews() {
    await loadTickets();
    if (state.user?.role === 'ADMIN' || state.user?.role === 'TECNICO') {
      await loadSlaAlerts();
    }
  }
})();
