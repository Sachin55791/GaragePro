'use strict';
const ORIGIN = (['localhost', '127.0.0.1'].includes(location.hostname) && location.port !== '8081') ? 'http://localhost:8081' : '';
const TOKEN = new URLSearchParams(location.search).get('token') || '';
const $ = id => document.getElementById(id);
const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
let watchId = null, lastSent = 0, map = null, job = null;

function alertMsg(msg, type = 'success') {
  const el = $('alert');
  el.textContent = msg; el.className = 'alert ' + type;
  clearTimeout(alertMsg.t); alertMsg.t = setTimeout(() => el.classList.add('hidden'), 6000);
}

async function call(path, method = 'GET', body) {
  const res = await fetch(`${ORIGIN}/api/mechanic-link/${encodeURIComponent(TOKEN)}${path}`, {
    method, headers: body ? { 'Content-Type': 'application/json' } : {}, body: body ? JSON.stringify(body) : undefined
  });
  let data = {}; try { data = await res.json(); } catch (_) {}
  if (!res.ok) throw new Error(data.error || `Request failed (${res.status})`);
  return data;
}

async function load() {
  if (!TOKEN) { $('content').innerHTML = '<div class="panel empty">This page needs the private link sent by your garage.</div>'; return; }
  try { job = await call(''); render(); } catch (e) { stopSharing(); $('content').innerHTML = `<div class="panel empty">${esc(e.message)}</div>`; }
}

function render() {
  if (job.closed) {
    stopSharing();
    $('content').innerHTML = `<div class="panel"><h3>Job #${job.bookingId} is ${esc(job.status)}</h3><p class="muted">This job is closed. Thank you, ${esc(job.mechanicName || '')}.</p></div>`;
    return;
  }
  const hasPos = job.customerLatitude != null && job.customerLongitude != null;
  const navUrl = hasPos ? `https://www.google.com/maps/dir/?api=1&destination=${job.customerLatitude},${job.customerLongitude}` : '';
  $('content').innerHTML = `
    <div class="panel">
      <div class="panel-head"><h3>Job #${job.bookingId} · ${esc(job.garageName)}</h3><span class="status">${esc(job.status.replace(/_/g, ' '))}</span></div>
      <p><strong>Customer:</strong> ${esc(job.customerName)} · <a href="tel:${esc(job.customerPhone)}">${esc(job.customerPhone)}</a><br>
      <strong>Location:</strong> ${esc(job.customerAddress)}<br>
      <strong>Service:</strong> ${esc(job.requestedService || 'Not specified')}<br>
      ${job.vehicle ? `<strong>Vehicle:</strong> ${esc(job.vehicle)}<br>` : ''}
      <strong>Problem:</strong> ${esc(job.problemDescription)}</p>
      ${hasPos ? `<div id="jobMap" class="map-box"></div><a class="btn btn-outline" target="_blank" rel="noopener" href="${navUrl}">Open turn-by-turn navigation ↗</a>` : ''}
      <div class="actions" style="margin-top:14px">
        ${job.nextStatus ? `<button class="btn btn-primary" id="nextBtn">Mark ${esc(job.nextStatus.replace(/_/g, ' '))}</button>` : ''}
        ${job.liveTrackingAllowed ? `<button class="btn btn-outline" id="gpsBtn">${watchId === null ? 'Share my live location' : 'Stop sharing location'}</button>` : ''}
      </div>
      <p class="muted" id="gpsState">${watchId === null ? 'Location sharing is off.' : 'Sharing your live location with the customer…'}</p>
    </div>`;
  if (hasPos && typeof L !== 'undefined') {
    if (map) { map.remove(); map = null; }
    map = L.map('jobMap').setView([job.customerLatitude, job.customerLongitude], 14);
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { attribution: '&copy; OpenStreetMap contributors' }).addTo(map);
    L.marker([job.customerLatitude, job.customerLongitude]).addTo(map).bindPopup('Customer');
  }
  const next = $('nextBtn');
  if (next) next.onclick = async () => {
    try { await call('/status', 'POST', { status: job.nextStatus }); alertMsg('Status updated'); await load(); }
    catch (e) { alertMsg(e.message, 'error'); }
  };
  const gps = $('gpsBtn');
  if (gps) gps.onclick = () => (watchId === null ? startSharing() : (stopSharing(), render()));
}

function startSharing() {
  if (!navigator.geolocation) { alertMsg('This browser does not support location sharing.', 'error'); return; }
  watchId = navigator.geolocation.watchPosition(async pos => {
    const now = Date.now();
    if (now - lastSent < 8000) return;
    lastSent = now;
    try { await call('/location', 'POST', { latitude: pos.coords.latitude, longitude: pos.coords.longitude }); }
    catch (e) { alertMsg(e.message, 'error'); }
  }, err => {
    stopSharing(); render();
    alertMsg(err.code === 1 ? 'Location permission was denied. Allow location access to share your position.' : 'Your location is currently unavailable.', 'error');
  }, { enableHighAccuracy: true, maximumAge: 5000, timeout: 20000 });
  render();
}

function stopSharing() {
  if (watchId !== null && navigator.geolocation) navigator.geolocation.clearWatch(watchId);
  watchId = null;
}

load();
