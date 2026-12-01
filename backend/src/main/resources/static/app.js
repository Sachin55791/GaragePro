'use strict';
/* GaragePro single-page frontend. Talks only to the Spring Boot REST API + STOMP WebSocket. */
const ORIGIN = (['localhost', '127.0.0.1'].includes(location.hostname) && location.port !== '8081') ? 'http://localhost:8081' : '';
const API = ORIGIN + '/api';
const WS_URL = ORIGIN + '/ws';
const STATUS_FLOW = ['REQUESTED', 'ACCEPTED', 'MECHANIC_ASSIGNED', 'ON_THE_WAY', 'ARRIVED', 'IN_PROGRESS', 'COMPLETED'];

let token = localStorage.getItem('gp_token') || '';
let profile = null;
let authMode = 'login';
let lastCoords = null;          // {lat, lng} from GPS or manual entry
let selectedGarageId = null;
let stompClient = null;
let activeMap = null, trackMarker = null;
let pollTimer = null;
let trackedBookingId = null;
let sharing = null;             // {watchId, bookingId, mechanicId}
let currentPage = '';
let chatHistory = [{ role: 'ai', text: "Hello! Describe your vehicle problem (won't start, flat tyre, brake noise, overheating…) or ask a maintenance question." }];

const $ = id => document.getElementById(id);
const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const money = n => '₹' + Number(n ?? 0).toLocaleString('en-IN', { maximumFractionDigits: 2 });
const when = d => d ? new Date(d).toLocaleString() : '';
const pretty = s => String(s || '').replace(/_/g, ' ');

function showAlert(msg, type = 'success') {
  const el = $('dashAlert');
  if (!el) return;
  el.textContent = msg;
  el.className = `alert ${type}`;
  clearTimeout(showAlert._t);
  showAlert._t = setTimeout(() => el.classList.add('hidden'), 6000);
}
const fail = e => showAlert(e.message || 'Something went wrong', 'error');

async function api(path, options = {}) {
  const isForm = options.body instanceof FormData;
  const headers = { ...(isForm ? {} : { 'Content-Type': 'application/json' }), ...(token ? { Authorization: 'Bearer ' + token } : {}), ...(options.headers || {}) };
  let res;
  try { res = await fetch(API + path, { ...options, headers }); }
  catch (_) { throw new Error('Cannot reach the GaragePro server. Is the backend running?'); }
  let data = {};
  try { data = await res.json(); } catch (_) {}
  if (res.status === 401 && token && !path.startsWith('/auth/')) { logout(); openModal('login'); throw new Error('Your session expired. Please log in again.'); }
  if (res.status === 403 && data.code === 'PASSWORD_CHANGE_REQUIRED') { forcePasswordChange(); throw new Error(data.error); }
  if (!res.ok) throw new Error(data.error || data.message || `Request failed (${res.status})`);
  return data;
}
const post = (p, b) => api(p, { method: 'POST', body: JSON.stringify(b ?? {}) });
const put = (p, b) => api(p, { method: 'PUT', body: JSON.stringify(b ?? {}) });

async function uploadFile(inputId, category) {
  const input = $(inputId);
  if (!input || !input.files || !input.files[0]) return null;
  const file = input.files[0];
  if (file.size > 5 * 1024 * 1024) throw new Error('Image must be 5 MB or smaller');
  const fd = new FormData();
  fd.append('file', file);
  fd.append('category', category);
  return (await api('/uploads/image', { method: 'POST', body: fd })).url;
}
const fileUrl = p => !p ? '' : (/^https?:\/\//.test(p) ? p : ORIGIN + p);

/* ------------------------------------------------------------------ dialogs */
function dialog({ title, fields = [], submit = 'Save', message = '', danger = false }) {
  return new Promise(resolve => {
    const wrap = document.createElement('div');
    wrap.className = 'modal';
    const inputs = fields.map(f => {
      const common = `name="${esc(f.name)}" ${f.required === false ? '' : 'required'}`;
      let control;
      if (f.type === 'select') control = `<select ${common}>${f.options.map(o => `<option value="${esc(o.value)}">${esc(o.label)}</option>`).join('')}</select>`;
      else if (f.type === 'textarea') control = `<textarea ${common} maxlength="${f.max || 500}">${esc(f.value || '')}</textarea>`;
      else control = `<input ${common} type="${f.type || 'text'}" value="${esc(f.value ?? '')}" ${f.type === 'number' ? 'step="any"' : ''} ${f.min != null ? `min="${f.min}"` : ''} ${f.max != null && f.type === 'number' ? `max="${f.max}"` : ''}>`;
      return `<div class="field"><label>${esc(f.label)}</label>${control}</div>`;
    }).join('');
    wrap.innerHTML = `<form class="modal-card dialog-card"><h3>${esc(title)}</h3>${message ? `<p class="muted">${esc(message)}</p>` : ''}${inputs}
      <div class="dialog-actions"><button type="button" class="btn btn-outline" data-cancel>Cancel</button><button class="btn ${danger ? 'btn-outline' : 'btn-primary'}" type="submit">${esc(submit)}</button></div></form>`;
    document.body.appendChild(wrap);
    const done = v => { wrap.remove(); resolve(v); };
    wrap.querySelector('[data-cancel]').onclick = () => done(null);
    wrap.querySelector('form').onsubmit = e => { e.preventDefault(); done(Object.fromEntries(new FormData(e.target))); };
    const first = wrap.querySelector('input,select,textarea'); if (first) first.focus();
  });
}

/* ------------------------------------------------------------------ auth modal */
function openModal(mode = 'login', presetEmail = '') { $('authModal').classList.remove('hidden'); setMode(mode, presetEmail); }
function closeModal() { $('authModal').classList.add('hidden'); }

function setMode(mode, presetEmail = '') {
  authMode = mode;
  document.querySelectorAll('.tab').forEach(t => t.classList.toggle('active', t.dataset.tab === mode));
  $('modalTitle').textContent = mode === 'login' ? 'Login to continue' : mode === 'owner' ? 'Register your garage' : 'Create customer account';
  $('modalSub').textContent = mode === 'owner' ? 'Your garage stays PENDING until the Super Admin approves it.' : 'Customers, garage owners and the Super Admin all sign in here.';
  const f = (name, label, type = 'text', required = true, value = '', extra = '') =>
    `<div class="field ${['address', 'services', 'description'].includes(name) ? 'full' : ''}"><label>${label}</label>${type === 'textarea'
      ? `<textarea name="${name}" ${required ? 'required' : ''}>${esc(value)}</textarea>`
      : `<input name="${name}" type="${type}" value="${esc(value)}" ${type === 'number' ? 'step="any"' : ''} ${required ? 'required' : ''} ${extra}>`}</div>`;
  let html = '<div class="field-grid">';
  if (mode === 'login') {
    html += f('email', 'Email', 'email', true, presetEmail) + f('password', 'Password', 'password');
  } else if (mode === 'customer') {
    html += f('name', 'Full name') + f('email', 'Email', 'email') + f('phone', 'Mobile number', 'tel') + f('password', 'Password (8+ chars, letters & numbers)', 'password', true, '', 'minlength="8"');
  } else {
    html += f('name', 'Owner name') + f('email', 'Email', 'email') + f('phone', 'Mobile number', 'tel') + f('password', 'Password (8+ chars, letters & numbers)', 'password', true, '', 'minlength="8"')
      + f('garageName', 'Garage name') + f('workingHours', 'Opening hours', 'text', true, 'Mon-Sat 9:00-20:00') + f('address', 'Full garage address') + f('city', 'City') + f('state', 'State')
      + f('latitude', 'Garage latitude', 'number') + f('longitude', 'Garage longitude', 'number')
      + `<div class="field full"><button type="button" class="btn btn-outline" id="ownerGpsBtn">📍 Use my current location for the garage</button><small class="muted" id="ownerGpsMsg"></small></div>`
      + f('services', 'Services (comma separated)', 'text', true, 'Battery, Tyre Puncture, Engine, Towing') + f('description', 'Garage description', 'textarea', false);
  }
  $('formFields').innerHTML = html + '</div>';
  $('authMessage').textContent = '';
  if (mode === 'owner') {
    $('ownerGpsBtn').onclick = () => getPosition($('ownerGpsMsg'), p => {
      $('authForm').elements.latitude.value = p.lat.toFixed(6);
      $('authForm').elements.longitude.value = p.lng.toFixed(6);
    });
  }
}

/** Browser Geolocation with friendly handling of denial/unavailability. */
function getPosition(statusEl, onOk) {
  if (!navigator.geolocation) { statusEl.textContent = 'Location is not supported by this browser. Enter coordinates manually.'; return; }
  statusEl.textContent = 'Requesting your location…';
  navigator.geolocation.getCurrentPosition(
    pos => { statusEl.textContent = `Location found (${pos.coords.latitude.toFixed(5)}, ${pos.coords.longitude.toFixed(5)}).`; onOk({ lat: pos.coords.latitude, lng: pos.coords.longitude }); },
    err => { statusEl.textContent = err.code === 1 ? 'Location permission was denied. Allow it in your browser, or enter coordinates manually.' : 'Your location is unavailable right now. Enter coordinates manually.'; },
    { timeout: 12000, enableHighAccuracy: true });
}

document.querySelectorAll('.tab').forEach(t => t.addEventListener('click', () => setMode(t.dataset.tab)));
$('openLogin').onclick = () => openModal('login');
$('openAdminLogin').onclick = () => openModal('login', 'admin@garagepro.com');
['openRegister', 'heroRegister'].forEach(id => { $(id).onclick = () => openModal('customer'); });
$('ownerRegister').onclick = () => openModal('owner');
$('closeModal').onclick = closeModal;

$('authForm').addEventListener('submit', async e => {
  e.preventDefault();
  const btn = $('submitAuth');
  const obj = Object.fromEntries(new FormData(e.target));
  if (obj.latitude !== undefined) obj.latitude = obj.latitude === '' ? null : Number(obj.latitude);
  if (obj.longitude !== undefined) obj.longitude = obj.longitude === '' ? null : Number(obj.longitude);
  btn.disabled = true; btn.innerHTML = '<span class="spinner"></span>Please wait…';
  try {
    if (authMode === 'login') {
      const d = await api('/auth/login', { method: 'POST', body: JSON.stringify(obj) });
      token = d.token; localStorage.setItem('gp_token', token);
      profile = null; closeModal();
      await loadDashboard();
    } else {
      const d = await api(authMode === 'owner' ? '/auth/register/owner' : '/auth/register/customer', { method: 'POST', body: JSON.stringify(obj) });
      setMode('login', obj.email);
      $('authMessage').style.color = '#3f691e';
      $('authMessage').textContent = d.message + ' You can log in now.';
    }
  } catch (err) {
    $('authMessage').style.color = '#b53b2a';
    $('authMessage').textContent = err.message;
  } finally { btn.disabled = false; btn.textContent = 'Continue →'; }
});

/* ------------------------------------------------------------------ realtime */
function connectWebSocket() {
  disconnectWebSocket();
  const badge = $('wsLiveStatus');
  if (!token || !profile || typeof SockJS === 'undefined' || typeof Stomp === 'undefined') { badge.textContent = 'Live: polling'; return; }
  try {
    stompClient = Stomp.over(new SockJS(WS_URL));
    stompClient.debug = null;
    stompClient.connect({ Authorization: 'Bearer ' + token }, () => {
      badge.textContent = 'Live: connected';
      stompClient.subscribe('/user/queue/notifications', msg => {
        const n = JSON.parse(msg.body);
        showAlert(`${n.title}: ${n.message}`);
        refreshUnreadBadge();
        if (['notifications', 'requests', 'mybookings', 'approvals'].includes(currentPage)) showPage(currentPage, true);
      });
      stompClient.subscribe('/user/queue/booking', () => { if (['track', 'mybookings', 'requests'].includes(currentPage)) showPage(currentPage, true); });
      stompClient.subscribe('/user/queue/tracking', msg => onTracking(JSON.parse(msg.body)));
    }, () => { badge.textContent = 'Live: polling'; });
  } catch (_) { badge.textContent = 'Live: polling'; }
}
function disconnectWebSocket() { if (stompClient && stompClient.connected) { try { stompClient.disconnect(); } catch (_) {} } stompClient = null; }

function onTracking(t) {
  if (currentPage !== 'track' || String(t.bookingId) !== String(trackedBookingId)) return;
  if (trackMarker && activeMap) { trackMarker.setLatLng([t.latitude, t.longitude]); activeMap.panTo([t.latitude, t.longitude]); }
  const el = $('trackStamp'); if (el) el.textContent = `Live position updated ${new Date(t.updatedAt).toLocaleTimeString()}`;
}

async function refreshUnreadBadge() {
  try {
    const { unread } = await api('/notifications/unread-count');
    const b = $('unreadBadge'); b.textContent = unread; b.classList.toggle('hidden', unread === 0);
  } catch (_) {}
}

/* ------------------------------------------------------------------ dashboard shell */
async function loadDashboard() {
  try {
    profile = await api('/me');
    if (profile.settings?.platformBanner) $('wsBanner').textContent = profile.settings.platformBanner;
    $('sideName').textContent = profile.name;
    $('userAvatar').textContent = (profile.name || 'G')[0].toUpperCase();
    $('sideRole').textContent = pretty(profile.role);
    closeModal();
    $('dashboard').classList.remove('hidden');
    document.querySelector('main').classList.add('hidden');
    document.querySelector('.topbar').classList.add('hidden');
    renderNav();
    if (profile.mustChangePassword) { forcePasswordChange(); return; }
    connectWebSocket();
    await refreshUnreadBadge();
    await showPage(defaultPage());
  } catch (e) { logout(); openModal('login'); $('authMessage').textContent = e.message; }
}

async function forcePasswordChange() {
  if (document.querySelector('.dialog-card')) return;
  let done = false;
  while (!done) {
    const v = await dialog({
      title: 'Change your password', submit: 'Change password',
      message: 'You are using a default or temporary password. Choose a new password (10+ characters for the Super Admin, with letters and numbers) before continuing.',
      fields: [{ name: 'currentPassword', label: 'Current password', type: 'password' }, { name: 'newPassword', label: 'New password', type: 'password' }]
    });
    if (!v) { logout(); return; }
    try { await post('/me/password', v); done = true; } catch (e) { alert(e.message); }
  }
  profile = null; await loadDashboard(); showAlert('Password changed. Welcome!');
}

function defaultPage() { return profile.role === 'SUPER_ADMIN' ? 'overview' : profile.role === 'SHOP_OWNER' ? 'requests' : 'find'; }

function renderNav() {
  const items = profile.role === 'SUPER_ADMIN'
    ? [['overview', 'Dashboard'], ['approvals', 'Garage approvals'], ['users', 'Users & accounts'], ['allbookings', 'All service requests'], ['reviews', 'Reviews'], ['complaints', 'Complaints'], ['settings', 'Platform settings'], ['notifications', 'Notifications'], ['security', 'Account security']]
    : profile.role === 'SHOP_OWNER'
      ? [['requests', 'Service requests'], ['mechanics', 'Mechanics'], ['garage', 'Garage profile'], ['earnings', 'Earnings & reviews'], ['notifications', 'Notifications'], ['security', 'Account security']]
      : [['find', 'Nearby garages'], ['bookform', 'Request service'], ['track', 'Track request'], ['mybookings', 'Booking history'], ['payments', 'Payments & receipts'], ['ai', 'AI vehicle assistant'], ['profile', 'Profile & vehicles'], ['complaints', 'My complaints'], ['notifications', 'Notifications'], ['security', 'Account security']];
  $('sideNav').innerHTML = items.map(([id, label]) => `<button class="nav-item" data-page="${id}">▸ &nbsp;${label}</button>`).join('');
  document.querySelectorAll('.nav-item').forEach(b => { b.onclick = () => showPage(b.dataset.page); });
}

function logout() {
  stopSharing(true); disconnectWebSocket(); clearInterval(pollTimer);
  token = ''; profile = null; localStorage.removeItem('gp_token');
  $('dashboard').classList.add('hidden');
  document.querySelector('main').classList.remove('hidden');
  document.querySelector('.topbar').classList.remove('hidden');
}
$('logout').onclick = logout;
$('refreshBtn').onclick = () => { refreshUnreadBadge(); showPage(currentPage || defaultPage()); };
$('notificationBtn').onclick = () => showPage('notifications');

/* ------------------------------------------------------------------ helpers for views */
const metric = (label, value) => `<div class="metric"><span>${label}</span><b>${value}</b></div>`;
const field = (name, label, type = 'text', value = '', req = true, extra = '') =>
  `<div class="field"><label>${label}</label><input name="${name}" type="${type}" ${type === 'number' ? 'step="any"' : ''} value="${esc(value)}" ${req ? 'required' : ''} ${extra}></div>`;
const row = (main, actions = '') => `<div class="data-row"><div>${main}</div><div class="actions">${actions}</div></div>`;
const btn = (act, label, data = {}, cls = '') => `<button class="mini-btn ${cls}" data-act="${act}" ${Object.entries(data).map(([k, v]) => `data-${k}="${esc(v)}"`).join(' ')}>${label}</button>`;
const stars = n => '★'.repeat(Math.round(n)) + '☆'.repeat(5 - Math.round(n));

function renderMap(id, lat, lng, markers) {
  const el = $(id);
  if (!el || typeof L === 'undefined') { if (el) el.innerHTML = '<div class="empty">Map library could not load (check your internet connection).</div>'; return null; }
  if (activeMap) { activeMap.remove(); activeMap = null; }
  trackMarker = null;
  activeMap = L.map(id).setView([lat, lng], 13);
  L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { attribution: '&copy; OpenStreetMap contributors' }).addTo(activeMap);
  const group = [];
  markers.forEach(m => { if (m.lat != null && m.lng != null) { const mk = L.marker([m.lat, m.lng]).addTo(activeMap).bindPopup(esc(m.label || '')); group.push([m.lat, m.lng]); if (m.track) trackMarker = mk; } });
  if (group.length > 1) activeMap.fitBounds(group, { padding: [30, 30], maxZoom: 15 });
  return activeMap;
}

function timeline(status) {
  if (status === 'REJECTED' || status === 'CANCELLED') return `<div class="timeline"><span class="stopped">${status}</span></div>`;
  const idx = STATUS_FLOW.indexOf(status);
  return `<div class="timeline">${STATUS_FLOW.map((s, i) => `<span class="${i < idx ? 'done' : i === idx ? 'current' : ''}">${pretty(s)}</span>`).join('')}</div>`;
}

function bookingRow(b, mode) {
  const mech = b.mechanic ? ` · Mechanic: ${esc(b.mechanic.name)}${b.mechanic.phone ? ' (' + esc(b.mechanic.phone) + ')' : ''}` : '';
  const veh = b.vehicle ? ` · Vehicle: ${esc(b.vehicle.make)} ${esc(b.vehicle.model)} [${esc(b.vehicle.registrationNumber || 'N/A')}]` : '';
  const who = mode === 'owner'
    ? `Customer: ${esc(b.customer.name)}${b.customer.phone ? ' (<a href="tel:' + esc(b.customer.phone) + '">' + esc(b.customer.phone) + '</a>)' : ''}`
    : `Garage: ${esc(b.garage.name)}${b.garage.phone ? ' (<a href="tel:' + esc(b.garage.phone) + '">' + esc(b.garage.phone) + '</a>)' : ''}`;
  const due = b.amountDueInr ?? 0;
  let actions = '';
  if (mode === 'owner') {
    if (b.status === 'REQUESTED') actions += btn('owner-accept', 'Accept', { id: b.id }) + btn('owner-reject', 'Reject', { id: b.id }, 'danger');
    if (b.status === 'ACCEPTED') actions += btn('owner-assign', 'Assign mechanic', { id: b.id });
    const next = { MECHANIC_ASSIGNED: 'ON_THE_WAY', ON_THE_WAY: 'ARRIVED', ARRIVED: 'IN_PROGRESS', IN_PROGRESS: 'COMPLETED' }[b.status];
    if (next) actions += btn('owner-advance', `Mark ${pretty(next)}`, { id: b.id, status: next });
    if (b.mechanic && ['MECHANIC_ASSIGNED', 'ON_THE_WAY', 'ARRIVED'].includes(b.status)) {
      const on = sharing && sharing.bookingId === b.id;
      actions += btn(on ? 'owner-stop-gps' : 'owner-start-gps', on ? 'Stop sharing GPS' : 'Share this device GPS', { id: b.id, mech: b.mechanic.id }, 'secondary');
    }
    if (['IN_PROGRESS', 'COMPLETED'].includes(b.status) && !b.paid) actions += btn('owner-price', 'Set final price', { id: b.id, price: due }, 'secondary');
  } else {
    if (['REQUESTED', 'ACCEPTED', 'MECHANIC_ASSIGNED'].includes(b.status)) actions += btn('cust-cancel', 'Cancel', { id: b.id }, 'danger');
    if (b.status === 'COMPLETED' && !b.paid) actions += btn('cust-pay', `Pay ${money(due)}`, { id: b.id });
    if (b.status === 'COMPLETED' && !b.reviewed) actions += btn('cust-review', 'Leave review', { id: b.id });
    if (['ON_THE_WAY', 'ARRIVED', 'MECHANIC_ASSIGNED', 'IN_PROGRESS'].includes(b.status)) actions += btn('cust-track', 'Track', { id: b.id }, 'secondary');
    actions += btn('cust-complain', 'Complain', { id: b.id }, 'secondary');
  }
  const linkBox = mode === 'owner' && b.mechanicLinkToken
    ? `<small>Mechanic job link: <a href="#" data-act="copy-link" data-token="${esc(b.mechanicLinkToken)}">copy private link</a> (send it to ${esc(b.mechanic?.name || 'the mechanic')} by SMS/WhatsApp)</small>` : '';
  return row(`
    <b>Request #${b.id} · ${esc(pretty(b.serviceType))}${b.requestedService ? ' (' + esc(b.requestedService) + ')' : ''}</b>
    <span class="status ${['REJECTED', 'CANCELLED'].includes(b.status) ? 'bad' : ''}">${pretty(b.status)}</span> ${b.paid ? '<span class="status">PAID</span>' : ''}
    <small>${who}${mech}${veh}</small>
    <small>Problem: ${esc(b.problemDescription)} · Location: ${esc(b.customerAddress || '')}</small>
    <small>Amount: ${money(due)} · Requested ${when(b.createdAt)}${b.estimatedArrival ? ' · ETA: ' + esc(b.estimatedArrival) : ''}${b.ownerNote ? ' · Note: ' + esc(b.ownerNote) : ''}</small>
    ${b.photoUrl ? `<small><a href="${esc(fileUrl(b.photoUrl))}" target="_blank" rel="noopener">View attached photo ↗</a></small>` : ''}
    ${linkBox}`, actions);
}

/* ------------------------------------------------------------------ pages */
const TITLES = {
  overview: 'Super Admin dashboard', approvals: 'Garage registration approvals', users: 'Customers & garage owners', allbookings: 'All service requests',
  reviews: 'Customer reviews', complaints: 'Complaints', settings: 'Platform settings', requests: 'Incoming service requests', mechanics: 'Mechanic management',
  garage: 'Garage profile', earnings: 'Earnings & reviews', find: 'Nearby approved garages', garageDetail: 'Garage details', bookform: 'Submit a service request',
  track: 'Track your request', mybookings: 'Booking history', payments: 'Payments & receipts', ai: 'AI vehicle assistant', profile: 'Profile & vehicles',
  notifications: 'Notifications', security: 'Account security'
};

async function showPage(page, quiet = false) {
  currentPage = page;
  clearInterval(pollTimer);
  document.querySelectorAll('.nav-item').forEach(b => b.classList.toggle('active', b.dataset.page === page || (page === 'garageDetail' && b.dataset.page === 'find')));
  $('dashTitle').textContent = TITLES[page] || 'Dashboard';
  const c = $('dashContent');
  if (!quiet) c.innerHTML = '<div class="panel empty"><span class="spinner"></span>Loading…</div>';
  try { await (PAGES[page] || PAGES.notFound)(c); }
  catch (e) { c.innerHTML = `<div class="panel empty">${esc(e.message)}</div>`; }
}

const PAGES = {
  notFound: async c => { c.innerHTML = '<div class="panel empty">Page not found.</div>'; },

  /* ---------------- Super Admin ---------------- */
  async overview(c) {
    const d = await api('/admin/dashboard');
    c.innerHTML = `
      <div class="welcome"><h3>Super Admin Control Center</h3><p>Only the Super Admin can approve garages, manage accounts and configure the platform.</p></div>
      <div class="metric-grid">
        ${metric('Customers', d.customers)}${metric('Garage owners', d.garageOwners)}${metric('Garages (approved / total)', `${d.approvedGarages} / ${d.garages}`)}
        ${metric('Pending approvals', d.pendingGarages)}${metric('Mechanics', d.mechanics)}${metric('Bookings (completed / total)', `${d.completedBookings} / ${d.bookings}`)}
        ${metric('Reviews', d.reviews)}${metric('Open complaints', d.openComplaints)}
      </div>
      <div class="panel"><h3>Quick actions</h3><div class="actions">
        <button class="btn btn-primary" data-nav="approvals">Review garage registrations</button>
        <button class="btn btn-outline" data-nav="users">Manage accounts</button>
        <button class="btn btn-outline" data-nav="complaints">Complaints</button></div></div>`;
  },

  async approvals(c) {
    const all = await api('/admin/garages');
    c.innerHTML = `<div class="panel"><div class="panel-head"><h3>Garage registrations</h3><span class="status">${all.length} TOTAL</span></div><div class="data-list">
      ${all.map(g => row(`
        <b>${esc(g.name)}</b> <span class="status ${g.status === 'PENDING' ? 'warn' : g.status === 'REJECTED' ? 'bad' : ''}">${g.status}</span>
        <small>Owner: ${esc(g.owner?.name)} · ${esc(g.owner?.email)} · ${esc(g.owner?.phone)} ${g.owner && !g.owner.active ? '(account deactivated)' : ''}</small>
        <small>${esc(g.address)} ${esc(g.city)} · Coordinates: ${g.latitude ?? '-'}, ${g.longitude ?? '-'} · Hours: ${esc(g.workingHours)}</small>
        <small>Services: ${esc(g.services || 'Not specified')}</small>
        ${g.imageUrl ? `<small><a href="${esc(fileUrl(g.imageUrl))}" target="_blank" rel="noopener">View garage photo ↗</a></small>` : ''}
        ${g.adminNote ? `<small>Admin note: ${esc(g.adminNote)}</small>` : ''}`,
        (g.status !== 'APPROVED' ? btn('garage-approve', 'Approve', { id: g.id }) : '') + (g.status !== 'REJECTED' ? btn('garage-reject', 'Reject', { id: g.id }, 'danger') : ''))).join('')
        || '<div class="empty">No garage registrations yet.</div>'}</div></div>`;
  },

  async users(c) {
    const list = await api('/admin/users');
    c.innerHTML = `<div class="panel"><div class="panel-head"><h3>Registered users</h3><span class="status">${list.length} ACCOUNTS</span></div><div class="data-list">
      ${list.map(u => row(`<b>${esc(u.name)}</b> <span class="status">${pretty(u.role)}</span> <span class="status ${u.active ? '' : 'bad'}">${u.active ? 'ACTIVE' : 'DEACTIVATED'}</span>
        <small>${esc(u.email)} · ${esc(u.phone)} · joined ${when(u.createdAt)}</small>`,
        u.role === 'SUPER_ADMIN' ? '<span class="muted">Protected</span>' : btn('user-toggle', u.active ? 'Deactivate' : 'Activate', { id: u.id, active: !u.active }, u.active ? 'danger' : ''))).join('')}</div></div>`;
  },

  async allbookings(c) {
    const list = await api('/admin/bookings');
    c.innerHTML = `<div class="panel"><h3>All service requests (${list.length})</h3><div class="data-list">
      ${list.map(b => row(`<b>Request #${b.id} · ${esc(pretty(b.serviceType))}</b> <span class="status">${pretty(b.status)}</span>
        <small>${esc(b.customer.name)} → ${esc(b.garage.name)} · Mechanic: ${esc(b.mechanic?.name || 'Unassigned')} · ${money(b.amountDueInr)} ${b.paid ? '· PAID' : ''}</small>
        <small>${esc(b.problemDescription)} · ${esc(b.customerAddress || '')}</small>`)).join('') || '<div class="empty">No service requests yet.</div>'}</div></div>`;
  },

  async reviews(c) {
    const list = await api('/admin/reviews');
    c.innerHTML = `<div class="panel"><h3>Customer reviews (${list.length})</h3><div class="data-list">
      ${list.map(r => row(`<b>${stars(r.rating)} ${r.rating}/5 · ${esc(r.garageName)}</b>
        <small>By ${esc(r.customerName)} for request #${r.bookingId} · ${when(r.createdAt)}</small><small>${esc(r.comment || 'No comment')}</small>`)).join('') || '<div class="empty">No reviews yet.</div>'}</div></div>`;
  },

  async settings(c) {
    const st = await api('/admin/settings');
    c.innerHTML = `<div class="panel"><h3>Platform configuration</h3><form class="dash-form" id="settingsForm">
      ${field('defaultSearchRadiusKm', 'Default search radius (km)', 'number', st.defaultSearchRadiusKm, true, 'min="1" max="500"')}
      ${field('defaultServiceFeeInr', 'Default service fee (INR)', 'number', st.defaultServiceFeeInr, true, 'min="0"')}
      <div class="field"><label>Online payments</label><select name="paymentsEnabled"><option value="true" ${st.paymentsEnabled ? 'selected' : ''}>Enabled</option><option value="false" ${!st.paymentsEnabled ? 'selected' : ''}>Disabled</option></select></div>
      <div class="field"><label>Live mechanic tracking</label><select name="liveTrackingEnabled"><option value="true" ${st.liveTrackingEnabled ? 'selected' : ''}>Enabled</option><option value="false" ${!st.liveTrackingEnabled ? 'selected' : ''}>Disabled</option></select></div>
      <div class="field full"><label>Platform banner</label><input name="platformBanner" maxlength="200" value="${esc(st.platformBanner)}" required></div>
      <button class="btn btn-primary align-end" type="submit">Save settings</button></form></div>`;
    $('settingsForm').onsubmit = async e => {
      e.preventDefault();
      const f = Object.fromEntries(new FormData(e.target));
      try {
        await put('/admin/settings', { defaultSearchRadiusKm: Number(f.defaultSearchRadiusKm), defaultServiceFeeInr: Number(f.defaultServiceFeeInr), paymentsEnabled: f.paymentsEnabled === 'true', liveTrackingEnabled: f.liveTrackingEnabled === 'true', platformBanner: f.platformBanner });
        showAlert('Platform settings saved.');
      } catch (err) { fail(err); }
    };
  },

  async complaints(c) {
    const admin = profile.role === 'SUPER_ADMIN';
    const list = await api(admin ? '/admin/complaints' : '/customer/complaints');
    c.innerHTML = `<div class="panel"><h3>${admin ? 'Customer complaints' : 'My complaints'} (${list.length})</h3>
      ${admin ? '' : '<p class="muted">To file a complaint open <b>Booking history</b> and press <b>Complain</b> on the booking concerned.</p>'}
      <div class="data-list">${list.map(x => row(`<b>${esc(x.subject)}</b> <span class="status ${x.status === 'OPEN' ? 'warn' : ''}">${x.status}</span>
        <small>${admin ? esc(x.customerName) + ' (' + esc(x.customerEmail) + ') · ' : ''}${x.garageName ? 'Garage: ' + esc(x.garageName) + ' · ' : ''}${x.bookingId ? 'Request #' + x.bookingId + ' · ' : ''}${when(x.createdAt)}</small>
        <small>${esc(x.description)}</small>${x.adminResponse ? `<small><b>Admin response:</b> ${esc(x.adminResponse)}</small>` : ''}`,
        admin && x.status === 'OPEN' ? btn('complaint-resolve', 'Respond & resolve', { id: x.id }) : '')).join('') || '<div class="empty">No complaints.</div>'}</div></div>`;
  },

  /* ---------------- Garage owner ---------------- */
  async requests(c) {
    const [g, list] = await Promise.all([api('/owner/garage'), api('/owner/bookings')]);
    const msg = g.status === 'APPROVED' ? 'Your garage is live and visible to customers.'
      : g.status === 'PENDING' ? 'Your garage is awaiting Super Admin approval. It will not appear in customer searches until approved.'
      : `Your garage is ${g.status}. Update your profile and contact the Super Admin.`;
    c.innerHTML = `<div class="welcome"><h3>${esc(g.name)} — ${g.status}</h3><p>${msg}${g.adminNote ? ' Admin note: ' + esc(g.adminNote) : ''}</p></div>
      <div class="panel"><div class="panel-head"><h3>Service requests (${list.length})</h3>${btn('nav', 'Manage mechanics', { page: 'mechanics' }, 'secondary')}</div>
      <div class="data-list">${list.map(b => bookingRow(b, 'owner')).join('') || '<div class="empty">No customer requests yet.</div>'}</div></div>`;
  },

  async mechanics(c) {
    const list = await api('/owner/mechanics');
    c.innerHTML = `<div class="panel"><h3>Add mechanic</h3><form class="dash-form" id="mechanicForm">
        ${field('name', 'Mechanic name')}${field('phone', 'Phone number', 'tel', '', false)}${field('skills', 'Skills / specialisation', 'text', '', false)}
        <div class="field"><label>Photo (optional, max 5 MB)</label><input type="file" id="mechPhotoFile" accept="image/jpeg,image/png,image/webp,image/gif"></div>
        <button class="btn btn-primary align-end" type="submit">Add mechanic</button></form></div>
      <div class="panel"><h3>Your mechanics (${list.length})</h3><div class="data-list">
      ${list.map(m => row(`<div style="display:flex;gap:12px;align-items:center">${m.photoUrl ? `<img class="inline-thumb" src="${esc(fileUrl(m.photoUrl))}" alt="">` : ''}<div>
          <b>${esc(m.name)}</b> <span class="status ${m.active ? '' : 'bad'}">${m.active ? 'ACTIVE' : 'INACTIVE'}</span> ${m.busy ? '<span class="status warn">ON A JOB</span>' : ''}
          <small>${esc(m.phone || 'No phone')} · ${esc(m.skills || 'General')}</small>
          <small>Last position: ${m.currentLatitude != null ? m.currentLatitude.toFixed(5) + ', ' + m.currentLongitude.toFixed(5) : 'unknown'} ${m.lastLocationUpdatedAt ? '(' + when(m.lastLocationUpdatedAt) + ')' : ''}</small></div></div>`,
        btn('mech-edit', 'Edit', { id: m.id, name: m.name, phone: m.phone || '', skills: m.skills || '' }, 'secondary')
        + btn('mech-toggle', m.active ? 'Deactivate' : 'Activate', { id: m.id, active: !m.active, name: m.name, phone: m.phone || '', skills: m.skills || '' }, m.active ? 'danger' : '')
        + btn('mech-remove', 'Remove', { id: m.id, name: m.name }, 'danger'))).join('') || '<div class="empty">No mechanics yet. Add one to start accepting jobs.</div>'}</div></div>`;
    $('mechanicForm').onsubmit = async e => {
      e.preventDefault();
      const f = Object.fromEntries(new FormData(e.target));
      try { const photoUrl = await uploadFile('mechPhotoFile', 'mechanics'); await post('/owner/mechanics', { ...f, photoUrl }); showAlert('Mechanic added.'); showPage('mechanics'); } catch (err) { fail(err); }
    };
  },

  async garage(c) {
    const g = await api('/owner/garage');
    c.innerHTML = `<div class="panel"><div class="panel-head"><h3>Garage profile & services</h3><span class="status ${g.status === 'APPROVED' ? '' : 'warn'}">${g.status}</span></div>
      ${g.adminNote ? `<p class="muted"><b>Super Admin note:</b> ${esc(g.adminNote)}</p>` : ''}
      ${g.imageUrl ? `<img class="thumb-img" style="max-width:260px" src="${esc(fileUrl(g.imageUrl))}" alt="Garage">` : ''}
      ${(g.workshopImages || []).map(u => `<img class="inline-thumb" src="${esc(fileUrl(u))}" alt="Workshop">`).join(' ')}
      <form class="dash-form" id="garageForm" style="margin-top:12px">
        ${field('name', 'Garage name', 'text', g.name)}${field('phone', 'Contact number', 'tel', g.phone || '')}${field('address', 'Address', 'text', g.address)}
        ${field('city', 'City', 'text', g.city, false)}${field('state', 'State', 'text', g.state, false)}${field('workingHours', 'Opening hours', 'text', g.workingHours === 'Not specified' ? '' : g.workingHours, false)}
        ${field('latitude', 'Latitude', 'number', g.latitude ?? '', true, 'min="-90" max="90"')}${field('longitude', 'Longitude', 'number', g.longitude ?? '', true, 'min="-180" max="180"')}
        <div class="field full"><button type="button" class="btn btn-outline" id="garageGps">📍 Set coordinates from this device</button> <small class="muted" id="garageGpsMsg"></small></div>
        <div class="field full"><label>Services offered (comma separated)</label><input name="services" value="${esc(g.services)}" required></div>
        <div class="field full"><label>Description</label><textarea name="description">${esc(g.description)}</textarea></div>
        <div class="field"><label>Garage profile image</label><input type="file" id="garageProfileFile" accept="image/jpeg,image/png,image/webp,image/gif"></div>
        <div class="field"><label>Add workshop image</label><input type="file" id="garageWorkshopFile" accept="image/jpeg,image/png,image/webp,image/gif"></div>
        <div class="field full"><button class="btn btn-primary" type="submit">Save garage profile</button></div></form></div>`;
    $('garageGps').onclick = () => getPosition($('garageGpsMsg'), p => { $('garageForm').elements.latitude.value = p.lat.toFixed(6); $('garageForm').elements.longitude.value = p.lng.toFixed(6); });
    $('garageForm').onsubmit = async e => {
      e.preventDefault();
      const f = Object.fromEntries(new FormData(e.target));
      try {
        const img = await uploadFile('garageProfileFile', 'garages');
        const shop = await uploadFile('garageWorkshopFile', 'workshops');
        const merged = [g.workshopImagesRaw, shop].filter(Boolean).join(',');
        await put('/owner/garage', { ...f, latitude: Number(f.latitude), longitude: Number(f.longitude), imageUrl: img || g.imageUrl || '', workshopImages: merged });
        showAlert('Garage profile saved.'); showPage('garage');
      } catch (err) { fail(err); }
    };
  },

  async earnings(c) {
    const [earn, revs] = await Promise.all([api('/owner/earnings'), api('/owner/reviews')]);
    const avg = revs.length ? (revs.reduce((s, r) => s + r.rating, 0) / revs.length).toFixed(1) : '–';
    c.innerHTML = `<div class="metric-grid">${metric('Paid earnings', money(earn.totalPaidEarningsInr))}${metric('Completed bookings', earn.completedBookings)}${metric('Paid transactions', earn.paidTransactionCount)}${metric('Average rating', avg + (revs.length ? ' ★' : ''))}</div>
      <div class="panel"><h3>Payments received</h3><div class="data-list">${earn.payments.map(p => row(`<b>${p.receiptNumber} · ${money(p.amountInr)}</b><small>Request #${p.bookingId} · paid ${when(p.paidAt)}</small>`)).join('') || '<div class="empty">No payments yet.</div>'}</div></div>
      <div class="panel"><h3>Customer reviews (${revs.length})</h3><div class="data-list">${revs.map(r => row(`<b>${stars(r.rating)} ${r.rating}/5 · ${esc(r.customerName)}</b><small>${esc(r.comment || 'No comment')} · ${when(r.createdAt)}</small>`)).join('') || '<div class="empty">No reviews yet.</div>'}</div></div>`;
  },

  /* ---------------- Customer ---------------- */
  async find(c) {
    const radius = profile.settings?.defaultSearchRadiusKm || 15;
    c.innerHTML = `<div class="welcome"><h3>Find approved garages near you</h3><p>Share your location (or type coordinates) to see verified garages within your search radius.</p></div>
      <div class="panel"><form id="searchForm" class="dash-form">
        ${field('lat', 'Latitude', 'number', lastCoords?.lat ?? '', true, 'min="-90" max="90"')}${field('lng', 'Longitude', 'number', lastCoords?.lng ?? '', true, 'min="-180" max="180"')}
        ${field('radiusKm', 'Search radius (km)', 'number', radius, true, 'min="1" max="500"')}
        <div class="actions align-end"><button class="btn btn-primary" type="submit">Search</button><button type="button" class="btn btn-outline" id="gpsBtn">📍 Use my location</button></div></form>
        <p class="muted" id="gpsStatus">Tip: press “Use my location”. If permission is denied you can type coordinates instead.</p>
        <div id="nearbyMap" class="map-box"></div></div><div id="garageResults"></div>`;
    const run = async (lat, lng, r) => {
      lastCoords = { lat: Number(lat), lng: Number(lng) };
      $('garageResults').innerHTML = '<div class="panel empty"><span class="spinner"></span>Searching…</div>';
      const list = await api(`/garages/nearby?lat=${lat}&lng=${lng}&radiusKm=${r}`);
      renderMap('nearbyMap', Number(lat), Number(lng), [{ lat: Number(lat), lng: Number(lng), label: 'You' }, ...list.map(g => ({ lat: g.latitude, lng: g.longitude, label: `${g.name} (${g.distanceKm} km)` }))]);
      $('garageResults').innerHTML = `<div class="panel"><h3>${list.length} approved garage(s) within ${r} km</h3><div class="garage-grid">
        ${list.map(g => `<div class="garage-card">${g.imageUrl ? `<img class="thumb-img" src="${esc(fileUrl(g.imageUrl))}" alt="${esc(g.name)}">` : ''}<h3>${esc(g.name)}</h3>
          <p><b>${g.distanceKm} km away</b> · ${g.reviewCount ? stars(g.averageRating) + ' ' + g.averageRating + ' (' + g.reviewCount + ')' : 'No reviews yet'}<br>${esc(g.address)}<br>Phone: ${esc(g.phone || 'N/A')} · Hours: ${esc(g.workingHours)}<br>Services: ${esc(g.services || 'General repair')}</p>
          <div class="actions">${btn('garage-details', 'Details', { id: g.id }, 'secondary')}${btn('garage-book', 'Request service', { id: g.id })}</div></div>`).join('')
          || '<div class="empty">No approved garages in this radius. Try a larger radius.</div>'}</div></div>`;
    };
    $('gpsBtn').onclick = () => getPosition($('gpsStatus'), p => { $('searchForm').elements.lat.value = p.lat.toFixed(6); $('searchForm').elements.lng.value = p.lng.toFixed(6); run(p.lat, p.lng, $('searchForm').elements.radiusKm.value).catch(fail); });
    $('searchForm').onsubmit = e => { e.preventDefault(); const f = Object.fromEntries(new FormData(e.target)); run(f.lat, f.lng, f.radiusKm).catch(fail); };
    if (lastCoords) await run(lastCoords.lat, lastCoords.lng, radius);
  },

  async garageDetail(c) {
    const info = await api(`/garages/${selectedGarageId}`);
    const g = info.garage;
    c.innerHTML = `<div class="panel"><div class="panel-head"><h3>${esc(g.name)}</h3>${btn('garage-book', 'Request service →', { id: g.id })}</div>
      ${g.imageUrl ? `<img class="thumb-img" style="max-width:320px" src="${esc(fileUrl(g.imageUrl))}" alt="">` : ''}
      ${(g.workshopImages || []).map(u => `<img class="inline-thumb" src="${esc(fileUrl(u))}" alt="Workshop">`).join(' ')}
      <p class="muted">${esc(g.description || 'Verified GaragePro workshop')}</p>
      <p><b>Address:</b> ${esc(g.address)} ${esc(g.city)} ${esc(g.state)}<br><b>Phone:</b> ${esc(g.phone || 'N/A')} · <b>Hours:</b> ${esc(g.workingHours)}<br>
      <b>Services:</b> ${esc(g.services || 'General auto care')}<br><b>Rating:</b> ${info.reviews.length ? stars(info.averageRating) + ' ' + info.averageRating : 'No ratings yet'}</p>
      <div id="detailMap" class="map-box"></div>
      <h4>Reviews (${info.reviews.length})</h4><div class="data-list">${info.reviews.map(r => row(`<b>${stars(r.rating)} · ${esc(r.customerName)}</b><small>${esc(r.comment || '')} · ${when(r.createdAt)}</small>`)).join('') || '<div class="empty">No reviews yet.</div>'}</div></div>`;
    if (g.latitude != null) renderMap('detailMap', g.latitude, g.longitude, [{ lat: g.latitude, lng: g.longitude, label: g.name }]);
  },

  async bookform(c) {
    if (!lastCoords) {
      c.innerHTML = `<div class="panel"><h3>Share your location first</h3><p class="muted">We need your breakdown location to list garages near you.</p><button class="btn btn-primary" data-nav="find">Go to nearby search</button></div>`;
      return;
    }
    const [garages, vehicles] = await Promise.all([api(`/garages/nearby?lat=${lastCoords.lat}&lng=${lastCoords.lng}&radiusKm=100`), api('/customer/vehicles')]);
    if (!garages.length) { c.innerHTML = '<div class="panel empty">No approved garages within 100 km of your location yet.</div>'; return; }
    c.innerHTML = `<div class="panel"><h3>Roadside assistance or garage service request</h3><form class="dash-form" id="bookingForm">
      <div class="field"><label>Garage</label><select name="garageId" required>${garages.map(g => `<option value="${g.id}" ${g.id === selectedGarageId ? 'selected' : ''}>${esc(g.name)} (${g.distanceKm} km)</option>`).join('')}</select></div>
      <div class="field"><label>Request type</label><select name="serviceType"><option value="ROADSIDE_ASSISTANCE">Roadside assistance (mechanic comes to me)</option><option value="GARAGE_APPOINTMENT">Garage appointment</option></select></div>
      ${field('requestedService', 'Required service', 'text', '', true, 'placeholder="e.g. Battery jump-start"')}
      <div class="field"><label>Saved vehicle (optional)</label><select name="vehicleId"><option value="">— enter vehicle details below —</option>${vehicles.map(v => `<option value="${v.id}">${esc(v.make)} ${esc(v.model)} ${esc(v.registrationNumber || '')}</option>`).join('')}</select></div>
      ${field('vehicleType', 'Vehicle type', 'text', '', false, 'placeholder="Car / Bike / SUV"')}${field('vehicleMake', 'Vehicle make', 'text', '', false)}${field('vehicleModel', 'Vehicle model', 'text', '', false)}
      ${field('registrationNumber', 'Registration number', 'text', '', false)}${field('customerAddress', 'Breakdown address / landmark', 'text', '')}
      ${field('latitude', 'Breakdown latitude', 'number', lastCoords.lat, true, 'min="-90" max="90"')}${field('longitude', 'Breakdown longitude', 'number', lastCoords.lng, true, 'min="-180" max="180"')}
      <div class="field full"><button type="button" class="btn btn-outline" id="bookGps">📍 Use my current location</button> <small class="muted" id="bookGpsMsg"></small></div>
      <div class="field"><label>Vehicle / problem photo (optional)</label><input type="file" id="bookingPhotoFile" accept="image/jpeg,image/png,image/webp,image/gif"></div>
      <div class="field full"><label>Describe the problem</label><textarea name="problemDescription" required maxlength="2000" placeholder="What happened to your vehicle?"></textarea></div>
      <div class="field full"><button class="btn btn-primary" type="submit">Submit request →</button></div></form></div>`;
    $('bookGps').onclick = () => getPosition($('bookGpsMsg'), p => { $('bookingForm').elements.latitude.value = p.lat.toFixed(6); $('bookingForm').elements.longitude.value = p.lng.toFixed(6); lastCoords = p; });
    $('bookingForm').onsubmit = async e => {
      e.preventDefault();
      const f = Object.fromEntries(new FormData(e.target));
      const submit = e.target.querySelector('button[type=submit]'); submit.disabled = true;
      try {
        const photoUrl = await uploadFile('bookingPhotoFile', 'breakdowns');
        const body = { ...f, garageId: Number(f.garageId), vehicleId: f.vehicleId ? Number(f.vehicleId) : null, latitude: Number(f.latitude), longitude: Number(f.longitude), photoUrl };
        const created = await post('/customer/bookings', body);
        trackedBookingId = created.id; selectedGarageId = null;
        showAlert('Request submitted. The garage has been notified.'); showPage('track');
      } catch (err) { fail(err); submit.disabled = false; }
    };
  },

  async track(c) {
    const list = await api('/customer/bookings');
    if (!list.length) { c.innerHTML = '<div class="panel empty">You have no requests yet. Find a garage to get started.</div>'; return; }
    const open = list.filter(b => !['COMPLETED', 'REJECTED', 'CANCELLED'].includes(b.status));
    const chosen = list.find(b => b.id === trackedBookingId) || open[0] || list[0];
    trackedBookingId = chosen.id;
    const t = await api(`/customer/bookings/${chosen.id}/tracking`);
    const hasPos = t.mechanicLatitude != null && t.liveTrackingEnabled;
    c.innerHTML = `<div class="panel"><div class="panel-head"><h3>Request #${chosen.id} — ${esc(chosen.garage.name)}</h3>
        <select id="trackSelect">${list.map(b => `<option value="${b.id}" ${b.id === chosen.id ? 'selected' : ''}>#${b.id} · ${pretty(b.status)}</option>`).join('')}</select></div>
      ${timeline(chosen.status)}
      ${t.mechanicName ? `<p><b>Mechanic:</b> ${esc(t.mechanicName)} ${t.mechanicPhone ? '· <a href="tel:' + esc(t.mechanicPhone) + '">' + esc(t.mechanicPhone) + '</a>' : ''} ${t.estimatedArrival ? '· ETA ' + esc(t.estimatedArrival) : ''}</p>` : '<p class="muted">A mechanic will appear here once the garage assigns one.</p>'}
      ${hasPos || t.customerLatitude != null ? '<div id="trackMap" class="map-box"></div>' : ''}
      <p class="muted" id="trackStamp">${hasPos ? 'Live position updated ' + when(t.mechanicLocationUpdatedAt) : t.liveTrackingEnabled ? 'Waiting for the mechanic to share a position…' : 'Live tracking starts when the mechanic is on the way.'}</p>
      <div class="data-list">${bookingRow(chosen, 'customer')}</div></div>`;
    $('trackSelect').onchange = e => { trackedBookingId = Number(e.target.value); showPage('track'); };
    if ($('trackMap')) {
      const pins = [];
      if (t.customerLatitude != null) pins.push({ lat: t.customerLatitude, lng: t.customerLongitude, label: 'Your vehicle' });
      if (hasPos) pins.push({ lat: t.mechanicLatitude, lng: t.mechanicLongitude, label: 'Mechanic', track: true });
      renderMap('trackMap', pins[0].lat, pins[0].lng, pins);
    }
    if (!['COMPLETED', 'REJECTED', 'CANCELLED'].includes(chosen.status)) pollTimer = setInterval(() => { if (currentPage === 'track') pollTracking(); }, 10000);
  },

  async mybookings(c) {
    const list = await api('/customer/bookings');
    c.innerHTML = `<div class="panel"><h3>Booking history (${list.length})</h3><div class="data-list">${list.map(b => bookingRow(b, 'customer')).join('') || '<div class="empty">No bookings yet.</div>'}</div></div>`;
  },

  async payments(c) {
    const [cfg, list] = await Promise.all([api('/payments/config'), api('/payments/history')]);
    c.innerHTML = `<div class="panel"><div class="panel-head"><h3>Payment history & receipts</h3><span class="status ${cfg.razorpayConfigured ? '' : 'warn'}">${cfg.razorpayConfigured ? 'RAZORPAY CONNECTED' : 'RAZORPAY NOT CONFIGURED'}</span></div>
      <p class="muted">Pay from <b>Booking history</b> once a service is completed. Payments are confirmed by the server using Razorpay’s signed response.</p>
      <div class="data-list">${list.map(p => row(`<b>${p.receiptNumber} · ${money(p.amountInr)}</b> <span class="status ${p.status === 'FAILED' ? 'bad' : p.status === 'CREATED' ? 'warn' : ''}">${p.status}</span>
        <small>${esc(p.garageName)} · request #${p.bookingId} · Order ${esc(p.razorpayOrderId)} ${p.razorpayPaymentId ? '· Payment ' + esc(p.razorpayPaymentId) : ''}</small>
        <small>${p.failureReason ? 'Reason: ' + esc(p.failureReason) : (p.paidAt ? 'Paid ' + when(p.paidAt) : 'Created ' + when(p.createdAt))}</small>`,
        p.status === 'PAID' ? btn('receipt', 'View receipt', { id: p.id }) : '')).join('') || '<div class="empty">No payments yet.</div>'}</div></div>`;
  },

  async ai(c) {
    c.innerHTML = `<div class="panel"><h3>AI vehicle assistant</h3><p class="muted">Ask about symptoms, which service to choose, or basic maintenance. It cannot book garages or take payments, and it is not a substitute for an inspection.</p>
      <div class="chat-box" id="chatBox"></div>
      <form id="aiForm" class="inline-form"><input type="text" name="message" maxlength="1000" placeholder="e.g. My car makes a clicking sound and won't start" required><button class="btn btn-primary" type="submit">Ask →</button></form></div>`;
    const draw = () => { const b = $('chatBox'); b.innerHTML = chatHistory.map(m => `<div class="chat-msg ${m.role}">${esc(m.text).replace(/\n/g, '<br>')}</div>`).join(''); b.scrollTop = b.scrollHeight; };
    draw();
    $('aiForm').onsubmit = async e => {
      e.preventDefault();
      const input = e.target.elements.message; const msg = input.value.trim(); if (!msg) return;
      input.value = ''; chatHistory.push({ role: 'user', text: msg }); chatHistory.push({ role: 'ai', text: 'Thinking…' }); draw();
      try { const r = await post('/ai/assistant', { message: msg }); chatHistory[chatHistory.length - 1].text = r.reply; }
      catch (err) { chatHistory[chatHistory.length - 1].text = 'Error: ' + err.message; }
      draw();
    };
  },

  async profile(c) {
    const vehicles = await api('/customer/vehicles');
    c.innerHTML = `<div class="panel"><h3>Personal profile</h3><form class="dash-form" id="profileForm">${field('name', 'Full name', 'text', profile.name)}${field('phone', 'Phone number', 'tel', profile.phone)}
        <div class="field full"><p class="muted">Email: ${esc(profile.email)}</p><button class="btn btn-primary" type="submit">Update profile</button></div></form></div>
      <div class="panel"><h3>Saved vehicles</h3><form class="dash-form" id="vehicleForm">${field('vehicleType', 'Type', 'text', 'Car')}${field('make', 'Make')}${field('model', 'Model')}${field('registrationNumber', 'Registration number', 'text', '', false)}
        <div class="field"><label>Vehicle photo (optional)</label><input type="file" id="vehiclePhotoFile" accept="image/jpeg,image/png,image/webp,image/gif"></div>
        <button class="btn btn-primary align-end" type="submit">Add vehicle</button></form>
        <div class="data-list" style="margin-top:14px">${vehicles.map(v => row(`<div style="display:flex;gap:10px;align-items:center">${v.imageUrl ? `<img class="inline-thumb" src="${esc(fileUrl(v.imageUrl))}" alt="">` : ''}<div><b>${esc(v.make)} ${esc(v.model)}</b><small>${esc(v.vehicleType || '')} · ${esc(v.registrationNumber || 'No registration')}</small></div></div>`, btn('vehicle-delete', 'Delete', { id: v.id }, 'danger'))).join('') || '<div class="empty">No vehicles saved yet.</div>'}</div></div>`;
    $('profileForm').onsubmit = async e => {
      e.preventDefault();
      try { const f = Object.fromEntries(new FormData(e.target)); await put('/me', f); profile.name = f.name; profile.phone = f.phone; $('sideName').textContent = f.name; showAlert('Profile updated.'); } catch (err) { fail(err); }
    };
    $('vehicleForm').onsubmit = async e => {
      e.preventDefault();
      try { const f = Object.fromEntries(new FormData(e.target)); const imageUrl = await uploadFile('vehiclePhotoFile', 'vehicles'); await post('/customer/vehicles', { ...f, imageUrl }); showAlert('Vehicle added.'); showPage('profile'); } catch (err) { fail(err); }
    };
  },

  async notifications(c) {
    const list = await api('/notifications');
    c.innerHTML = `<div class="panel"><div class="panel-head"><h3>Notifications (${list.length})</h3>${list.some(n => !n.readFlag) ? btn('read-all', 'Mark all as read') : ''}</div><div class="data-list">
      ${list.map(n => row(`<b>${esc(n.title)}</b> ${n.readFlag ? '' : '<span class="status">NEW</span>'}<small>${esc(n.message)} · ${when(n.createdAt)}</small>`, n.readFlag ? '' : btn('read', 'Mark read', { id: n.id }))).join('') || '<div class="empty">No notifications yet.</div>'}</div></div>`;
  },

  async security(c) {
    c.innerHTML = `<div class="panel"><h3>Change password</h3><form class="dash-form" id="pwForm">${field('currentPassword', 'Current password', 'password')}${field('newPassword', 'New password (8+ chars, letters & numbers)', 'password', '', true, 'minlength="8"')}
      <div class="field full"><button class="btn btn-primary" type="submit">Change password</button></div></form></div>`;
    $('pwForm').onsubmit = async e => { e.preventDefault(); try { await post('/me/password', Object.fromEntries(new FormData(e.target))); e.target.reset(); showAlert('Password changed.'); } catch (err) { fail(err); } };
  }
};

async function pollTracking() {
  try {
    const t = await api(`/customer/bookings/${trackedBookingId}/tracking`);
    if (t.mechanicLatitude != null && trackMarker) onTracking({ bookingId: t.bookingId, latitude: t.mechanicLatitude, longitude: t.mechanicLongitude, updatedAt: t.mechanicLocationUpdatedAt || new Date().toISOString() });
    else if (t.status !== (document.querySelector('.timeline .current')?.textContent || '').replace(/ /g, '_')) showPage('track', true);
  } catch (_) {}
}

/* ------------------------------------------------------------------ actions (event delegation, no inline handlers) */
const stay = () => showPage(currentPage, true);

const ACTIONS = {
  nav: d => showPage(d.page),
  'copy-link': async d => {
    const url = `${ORIGIN || location.origin}/mechanic.html?token=${encodeURIComponent(d.token)}`;
    try { await navigator.clipboard.writeText(url); showAlert('Private mechanic link copied. Send it only to the assigned mechanic.'); }
    catch (_) { prompt('Copy this private mechanic link:', url); }
  },

  'garage-approve': async d => { const v = await dialog({ title: 'Approve garage', submit: 'Approve', fields: [{ name: 'reason', label: 'Note (optional)', type: 'textarea', required: false }] }); if (v) { await put(`/admin/garages/${d.id}/decision`, { approved: true, reason: v.reason }); showAlert('Garage approved.'); stay(); } },
  'garage-reject': async d => { const v = await dialog({ title: 'Reject garage', submit: 'Reject', danger: true, fields: [{ name: 'reason', label: 'Reason for rejection', type: 'textarea' }] }); if (v) { await put(`/admin/garages/${d.id}/decision`, { approved: false, reason: v.reason }); showAlert('Garage rejected.'); stay(); } },
  'user-toggle': async d => { if (!confirm(`${d.active === 'true' ? 'Activate' : 'Deactivate'} this account?`)) return; await put(`/admin/users/${d.id}/status`, { active: d.active === 'true' }); showAlert('Account updated.'); stay(); },
  'complaint-resolve': async d => { const v = await dialog({ title: 'Respond to complaint', submit: 'Resolve', fields: [{ name: 'response', label: 'Response to the customer', type: 'textarea', max: 2000 }] }); if (v) { await put(`/admin/complaints/${d.id}/resolve`, v); showAlert('Complaint resolved.'); stay(); } },

  'owner-accept': async d => { await put(`/owner/bookings/${d.id}/decision`, { accepted: true }); showAlert('Request accepted.'); stay(); },
  'owner-reject': async d => { const v = await dialog({ title: 'Reject request', submit: 'Reject', danger: true, fields: [{ name: 'reason', label: 'Reason (shown to the customer)', type: 'textarea', required: false }] }); if (v) { await put(`/owner/bookings/${d.id}/decision`, { accepted: false, reason: v.reason }); showAlert('Request rejected.'); stay(); } },
  'owner-assign': async d => {
    const mechs = (await api('/owner/mechanics')).filter(m => m.active && !m.busy);
    if (!mechs.length) { showAlert('No free active mechanic. Add or free up a mechanic under Mechanics.', 'error'); return; }
    const v = await dialog({ title: 'Assign mechanic', submit: 'Assign', fields: [{ name: 'mechanicId', label: 'Available mechanic', type: 'select', options: mechs.map(m => ({ value: m.id, label: `${m.name}${m.skills ? ' — ' + m.skills : ''}` })) }] });
    if (!v) return;
    await post(`/owner/bookings/${d.id}/assign-mechanic`, { mechanicId: Number(v.mechanicId) });
    showAlert('Mechanic assigned. Copy the private job link from the request and send it to the mechanic.'); stay();
  },
  'owner-advance': async d => {
    let body = { status: d.status };
    if (d.status === 'ON_THE_WAY') { const v = await dialog({ title: 'Mechanic is on the way', submit: 'Confirm', fields: [{ name: 'estimatedArrival', label: 'Estimated arrival (e.g. 25 minutes)', required: false }] }); if (!v) return; body.estimatedArrival = v.estimatedArrival; }
    if (d.status === 'COMPLETED') { const v = await dialog({ title: 'Complete service', submit: 'Mark completed', message: 'Enter the final amount the customer must pay (leave unchanged to use the quoted amount).', fields: [{ name: 'finalPrice', label: 'Final amount (INR)', type: 'number', value: '', required: false, min: 0 }] }); if (!v) return; if (v.finalPrice !== '') body.finalPrice = Number(v.finalPrice); }
    await put(`/owner/bookings/${d.id}/status`, body);
    if (['IN_PROGRESS', 'COMPLETED'].includes(d.status) && sharing && sharing.bookingId === Number(d.id)) stopSharing();
    showAlert(`Request updated to ${pretty(d.status)}.`); stay();
  },
  'owner-price': async d => { const v = await dialog({ title: 'Set final price', submit: 'Save', fields: [{ name: 'finalPrice', label: 'Final amount (INR)', type: 'number', value: d.price, min: 0, max: 500000 }] }); if (v) { await put(`/owner/bookings/${d.id}/price`, { finalPrice: Number(v.finalPrice) }); showAlert('Final price saved. The customer was notified.'); stay(); } },
  'owner-start-gps': d => startSharing(Number(d.id), Number(d.mech)),
  'owner-stop-gps': () => { stopSharing(); stay(); },

  'mech-edit': async d => { const v = await dialog({ title: 'Edit mechanic', fields: [{ name: 'name', label: 'Name', value: d.name }, { name: 'phone', label: 'Phone', value: d.phone, required: false }, { name: 'skills', label: 'Skills', value: d.skills, required: false }] }); if (v) { await put(`/owner/mechanics/${d.id}`, v); showAlert('Mechanic updated.'); stay(); } },
  'mech-toggle': async d => { await put(`/owner/mechanics/${d.id}`, { name: d.name, phone: d.phone, skills: d.skills, active: d.active === 'true' }); showAlert('Mechanic updated.'); stay(); },
  'mech-remove': async d => { if (!confirm(`Remove ${d.name}?`)) return; const r = await api(`/owner/mechanics/${d.id}`, { method: 'DELETE' }); showAlert(r.message); stay(); },

  'garage-details': d => { selectedGarageId = Number(d.id); showPage('garageDetail'); },
  'garage-book': d => { selectedGarageId = Number(d.id); showPage('bookform'); },
  'vehicle-delete': async d => { if (!confirm('Delete this vehicle?')) return; await api(`/customer/vehicles/${d.id}`, { method: 'DELETE' }); showAlert('Vehicle deleted.'); stay(); },
  'cust-track': d => { trackedBookingId = Number(d.id); showPage('track'); },
  'cust-cancel': async d => { const v = await dialog({ title: 'Cancel request', submit: 'Cancel request', danger: true, fields: [{ name: 'reason', label: 'Reason (optional)', type: 'textarea', required: false }] }); if (v) { await post(`/customer/bookings/${d.id}/cancel`, { reason: v.reason }); showAlert('Request cancelled.'); stay(); } },
  'cust-review': async d => {
    const v = await dialog({ title: 'Rate this service', submit: 'Submit review', fields: [{ name: 'rating', label: 'Rating', type: 'select', options: [5, 4, 3, 2, 1].map(n => ({ value: n, label: `${stars(n)} (${n})` })) }, { name: 'comment', label: 'Your review (optional)', type: 'textarea', required: false, max: 1500 }] });
    if (v) { await post(`/customer/bookings/${d.id}/review`, { rating: Number(v.rating), comment: v.comment }); showAlert('Thank you for your review!'); stay(); }
  },
  'cust-complain': async d => { const v = await dialog({ title: `Complaint about request #${d.id}`, submit: 'Send complaint', fields: [{ name: 'subject', label: 'Subject', max: 200 }, { name: 'description', label: 'What went wrong?', type: 'textarea', max: 2000 }] }); if (v) { await post('/customer/complaints', { bookingId: Number(d.id), ...v }); showAlert('Complaint sent to the Super Admin.'); } },
  'cust-pay': d => payBooking(Number(d.id)),
  receipt: d => showReceipt(Number(d.id)),
  read: async d => { await put(`/notifications/${d.id}/read`); await refreshUnreadBadge(); stay(); },
  'read-all': async () => { await put('/notifications/read-all'); await refreshUnreadBadge(); stay(); }
};

document.addEventListener('click', async e => {
  const nav = e.target.closest('[data-nav]');
  if (nav) { showPage(nav.dataset.nav); return; }
  const el = e.target.closest('[data-act]');
  if (!el || !ACTIONS[el.dataset.act]) return;
  e.preventDefault();
  el.disabled = true;
  try { await ACTIONS[el.dataset.act](el.dataset); } catch (err) { fail(err); }
  finally { el.disabled = false; }
});

/* ------------------------------------------------------------------ live GPS sharing from the owner's device */
function startSharing(bookingId, mechanicId) {
  if (!navigator.geolocation) { showAlert('This browser does not support location sharing.', 'error'); return; }
  stopSharing(true);
  let last = 0;
  const watchId = navigator.geolocation.watchPosition(async pos => {
    if (Date.now() - last < 8000) return;
    last = Date.now();
    try { await put(`/owner/mechanics/${mechanicId}/location?bookingId=${bookingId}`, { latitude: pos.coords.latitude, longitude: pos.coords.longitude }); }
    catch (err) { fail(err); if (/active|assigned/i.test(err.message)) stopSharing(); }
  }, err => {
    stopSharing();
    showAlert(err.code === 1 ? 'Location permission denied. Allow location access to share the mechanic position.' : 'Device location is unavailable.', 'error');
  }, { enableHighAccuracy: true, maximumAge: 5000, timeout: 20000 });
  sharing = { watchId, bookingId, mechanicId };
  showAlert('Sharing this device’s GPS with the customer. Keep this page open. (Mechanics can also use their private job link.)');
  stay();
}
function stopSharing(silent = false) {
  if (sharing && navigator.geolocation) navigator.geolocation.clearWatch(sharing.watchId);
  sharing = null;
  if (!silent && profile) showAlert('Location sharing stopped.');
}

/* ------------------------------------------------------------------ Razorpay checkout (server creates order and verifies signature) */
function loadRazorpay() {
  return new Promise((resolve, reject) => {
    if (window.Razorpay) return resolve();
    const s = document.createElement('script');
    s.src = 'https://checkout.razorpay.com/v1/checkout.js';
    s.onload = resolve; s.onerror = () => reject(new Error('Could not load Razorpay checkout. Check your internet connection.'));
    document.head.appendChild(s);
  });
}

async function payBooking(bookingId) {
  const order = await post('/payments/order', { bookingId });
  await loadRazorpay();
  await new Promise(resolve => {
    const rz = new window.Razorpay({
      key: order.razorpayKeyId, amount: order.amountPaise, currency: order.currency, order_id: order.orderId,
      name: 'GaragePro', description: `Service request #${bookingId}`,
      prefill: { name: order.customerName, email: order.customerEmail, contact: order.customerPhone },
      theme: { color: '#3f691e' },
      handler: async resp => {
        try {
          await post('/payments/verify', { razorpayOrderId: resp.razorpay_order_id, razorpayPaymentId: resp.razorpay_payment_id, razorpaySignature: resp.razorpay_signature, failed: false });
          showAlert('Payment verified by the server. Thank you!');
        } catch (err) { fail(err); }
        stay(); resolve();
      },
      modal: { ondismiss: () => resolve() }
    });
    rz.on('payment.failed', async resp => {
      try { await post('/payments/verify', { razorpayOrderId: order.orderId, failed: true, failureReason: resp.error?.description || 'Payment failed' }); } catch (_) {}
      showAlert('Payment failed: ' + (resp.error?.description || 'please try again'), 'error');
    });
    rz.open();
  });
}

async function showReceipt(paymentId) {
  const r = await api(`/payments/${paymentId}/receipt`);
  const w = document.createElement('div');
  w.className = 'modal';
  w.innerHTML = `<div class="modal-card dialog-card print-area"><h3>GaragePro receipt ${esc(r.receiptNumber)}</h3>
    <p><b>Paid by:</b> ${esc(r.customerName)} (${esc(r.customerEmail)})<br><b>Garage:</b> ${esc(r.garageName)} · ${esc(r.garageAddress)}<br><b>Service:</b> ${esc(r.service || 'Roadside / garage service')} (request #${r.bookingId})<br>
    <b>Amount:</b> ${money(r.amountInr)} ${esc(r.currency)}<br><b>Paid on:</b> ${when(r.paidAt)}<br><b>Razorpay payment:</b> ${esc(r.razorpayPaymentId)}<br><b>Order:</b> ${esc(r.razorpayOrderId)}</p>
    <div class="dialog-actions"><button class="btn btn-outline" data-close>Close</button><button class="btn btn-primary" data-print>Print</button></div></div>`;
  document.body.appendChild(w);
  w.querySelector('[data-close]').onclick = () => w.remove();
  w.querySelector('[data-print]').onclick = () => window.print();
}

if (token) loadDashboard();
