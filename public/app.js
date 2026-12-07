const API = (window.COMPANIONLINK_API || '/api');
const app = document.getElementById('app');
const nav = document.getElementById('nav');

const state = {
  token: localStorage.getItem('cl_token'),
  user: JSON.parse(localStorage.getItem('cl_user') || 'null'),
};

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const stars = n => '★'.repeat(Math.round(n)) + '☆'.repeat(5 - Math.round(n));

async function api(path, opts = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (state.token) headers.Authorization = 'Bearer ' + state.token;
  const res = await fetch(API + path, { ...opts, headers, body: opts.body ? JSON.stringify(opts.body) : undefined });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || 'Request failed');
  return data;
}

function setSession(token, user) {
  state.token = token; state.user = user;
  if (token) { localStorage.setItem('cl_token', token); localStorage.setItem('cl_user', JSON.stringify(user)); }
  else { localStorage.removeItem('cl_token'); localStorage.removeItem('cl_user'); }
  renderNav();
}

function renderNav() {
  nav.innerHTML = state.user
    ? `<a href="#/">Browse</a><a href="#/bookings">My bookings</a>${state.user.role === 'companion' ? '<a href="#/profile">My profile</a>' : ''}<button id="out">Log out (${esc(state.user.full_name.split(' ')[0])})</button>`
    : `<a href="#/">Browse</a><a href="#/login">Log in</a><a href="#/register">Sign up</a>`;
  const out = document.getElementById('out');
  if (out) out.onclick = () => { setSession(null, null); location.hash = '#/'; };
}

function notice(msg, type = 'err') { return msg ? `<div class="msg ${type}">${esc(msg)}</div>` : ''; }

// ---------- Views ----------
async function viewHome() {
  app.innerHTML = `<h1>Find a companion</h1><p class="sub">Book friendly, platonic company for a walk, a meal, a city tour or just a chat.</p>
  <div class="filters">
    <input id="f-city" placeholder="City">
    <input id="f-rate" type="number" placeholder="Max rate / hr">
    <select id="f-rating"><option value="">Any rating</option><option value="4">4+ stars</option><option value="3">3+ stars</option></select>
    <button class="btn" id="f-go">Search</button>
  </div><div id="list" class="grid">Loading…</div>`;
  const load = async () => {
    const q = new URLSearchParams();
    const c = document.getElementById('f-city').value.trim(); if (c) q.set('city', c);
    const r = document.getElementById('f-rate').value; if (r) q.set('max_rate', r);
    const g = document.getElementById('f-rating').value; if (g) q.set('min_rating', g);
    try {
      const { companions } = await api('/companions?' + q);
      document.getElementById('list').innerHTML = companions.length ? companions.map(c => `
        <div class="card">
          <h3>${esc(c.name)}${c.is_verified ? '<span class="badge">ID verified</span>' : ''}</h3>
          <div class="meta">${esc(c.city)} · <span class="stars">${stars(c.avg_rating)}</span> ${c.avg_rating.toFixed(1)} (${c.review_count})</div>
          <p>${esc(c.headline)}</p>
          <div>${c.activities.map(a => `<span class="tag">${esc(a)}</span>`).join('')}</div>
          <p><span class="price">${esc(c.currency)} ${c.hourly_rate.toFixed(0)}</span> / hour</p>
          <a class="btn sm" href="#/companion/${c.id}">View &amp; book</a>
        </div>`).join('') : '<p>No companions match yet.</p>';
    } catch (e) { document.getElementById('list').innerHTML = notice(e.message); }
  };
  document.getElementById('f-go').onclick = load;
  load();
}

async function viewCompanion(id) {
  app.innerHTML = 'Loading…';
  try {
    const { companion: c, reviews } = await api('/companions/' + id);
    const canBook = state.user && state.user.role === 'client';
    app.innerHTML = `
      <h1>${esc(c.name)}${c.is_verified ? '<span class="badge">ID verified</span>' : ''}</h1>
      <p class="sub">${esc(c.city)} · <span class="stars">${stars(c.avg_rating)}</span> ${c.avg_rating.toFixed(1)} (${c.review_count} reviews) · ${esc(c.currency)} ${c.hourly_rate.toFixed(0)}/hr</p>
      <div class="card"><strong>${esc(c.headline)}</strong><p>${esc(c.bio)}</p>
        <div>${c.activities.map(a => `<span class="tag">${esc(a)}</span>`).join('')}${c.languages.map(a => `<span class="tag">🗣 ${esc(a)}</span>`).join('')}</div></div>
      <h2>Request a booking</h2>
      ${canBook ? `<form class="form" id="bk" style="max-width:520px">
        <div id="bk-msg"></div>
        <div class="row"><div><label>Start</label><input type="datetime-local" name="start" required></div>
        <div><label>Hours (1–12)</label><input type="number" name="hours" min="1" max="12" step="0.5" value="2" required></div></div>
        <label>Activity</label><input name="activity" placeholder="e.g. City walk, coffee and chat" required>
        <label>Meeting place (public place)</label><input name="place" placeholder="e.g. Java House, Yaya Centre" required>
        <label>Notes (optional)</label><textarea name="notes" rows="2"></textarea>
        <p>Total: <span class="price" id="tot"></span></p>
        <button class="btn">Send request</button></form>`
        : `<p>${state.user ? 'Only client accounts can book.' : '<a href="#/login">Log in</a> or <a href="#/register">sign up</a> to book.'}</p>`}
      <h2>Reviews</h2>
      ${reviews.length ? reviews.map(r => `<div class="review"><span class="stars">${stars(r.rating)}</span> <strong>${esc(r.client_name.split(' ')[0])}</strong><br>${esc(r.comment || '')}</div>`).join('') : '<p>No reviews yet.</p>'}`;
    const f = document.getElementById('bk');
    if (f) {
      const upd = () => document.getElementById('tot').textContent = `${c.currency} ${(c.hourly_rate * (parseFloat(f.hours.value) || 0)).toFixed(0)}`;
      f.hours.oninput = upd; upd();
      f.onsubmit = async e => {
        e.preventDefault();
        try {
          await api('/bookings', { method: 'POST', body: {
            companion_id: c.id, start_time: new Date(f.start.value).toISOString(),
            duration_hours: parseFloat(f.hours.value), activity: f.activity.value,
            meeting_place: f.place.value, notes: f.notes.value } });
          location.hash = '#/bookings';
        } catch (err) { document.getElementById('bk-msg').innerHTML = notice(err.message); }
      };
    }
  } catch (e) { app.innerHTML = notice(e.message); }
}

function authForm(kind) {
  const reg = kind === 'register';
  app.innerHTML = `<div class="form"><h1>${reg ? 'Create account' : 'Log in'}</h1><div id="msg"></div>
    <form id="af">
      ${reg ? '<label>Full name</label><input name="full_name" required><label>Phone</label><input name="phone">' : ''}
      <label>Email</label><input type="email" name="email" required>
      <label>Password</label><input type="password" name="password" minlength="8" required>
      ${reg ? '<label>I want to</label><select name="role"><option value="client">Book companions</option><option value="companion">Offer companionship</option></select>' : ''}
      <p><button class="btn">${reg ? 'Sign up' : 'Log in'}</button></p></form></div>`;
  document.getElementById('af').onsubmit = async e => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    try {
      const d = await api(reg ? '/auth/register' : '/auth/login', { method: 'POST', body });
      setSession(d.token, d.user);
      location.hash = d.user.role === 'companion' ? '#/profile' : '#/';
    } catch (err) { document.getElementById('msg').innerHTML = notice(err.message); }
  };
}

async function viewBookings() {
  if (!state.user) return location.hash = '#/login';
  app.innerHTML = '<h1>My bookings</h1><div id="bl">Loading…</div>';
  const load = async () => {
    try {
      const { bookings } = await api('/bookings');
      document.getElementById('bl').innerHTML = bookings.length ? bookings.map(b => {
        const isCompanion = state.user.role === 'companion';
        const acts = [];
        if (isCompanion && b.status === 'pending') acts.push(['accept', 'Accept'], ['decline', 'Decline']);
        if (['pending', 'accepted'].includes(b.status)) acts.push(['cancel', 'Cancel']);
        if (!isCompanion && b.status === 'accepted' && new Date(b.start_time) < new Date()) acts.push(['complete', 'Mark completed']);
        return `<div class="card" style="margin-bottom:12px">
          <span class="status ${b.status}">${b.status}</span>
          <h3>${esc(b.activity)} with ${esc(b.other_name)}</h3>
          <div class="meta">${new Date(b.start_time).toLocaleString()} · ${b.duration_hours}h · ${esc(b.meeting_place)} · <span class="price">${b.total_amount}</span></div>
          <div class="actions">
            ${acts.map(([a, l]) => `<button class="btn sm alt" data-act="${a}" data-id="${b.id}">${l}</button>`).join('')}
            ${!isCompanion && b.status === 'completed' && !b.reviewed ? `<button class="btn sm" data-rate="${b.id}">Rate service</button>` : ''}
            <button class="btn sm alt" data-chat="${b.id}">Messages</button>
          </div><div id="panel-${b.id}"></div></div>`;
      }).join('') : '<p>No bookings yet.</p>';
      document.querySelectorAll('[data-act]').forEach(btn => btn.onclick = async () => {
        try { await api(`/bookings/${btn.dataset.id}/${btn.dataset.act}`, { method: 'POST' }); load(); } catch (e) { alert(e.message); }
      });
      document.querySelectorAll('[data-rate]').forEach(btn => btn.onclick = () => ratePanel(btn.dataset.rate, load));
      document.querySelectorAll('[data-chat]').forEach(btn => btn.onclick = () => chatPanel(btn.dataset.chat));
    } catch (e) { document.getElementById('bl').innerHTML = notice(e.message); }
  };
  load();
}

function ratePanel(id, reload) {
  const p = document.getElementById('panel-' + id);
  let val = 0;
  p.innerHTML = `<div class="rate" id="rt">${[1,2,3,4,5].map(i => `<span data-v="${i}">★</span>`).join('')}</div>
    <textarea id="rc" rows="2" placeholder="How was it? (optional)"></textarea>
    <p><button class="btn sm" id="rs">Submit rating</button></p><div id="rm"></div>`;
  p.querySelectorAll('.rate span').forEach(s => s.onclick = () => {
    val = +s.dataset.v;
    p.querySelectorAll('.rate span').forEach(x => x.classList.toggle('on', +x.dataset.v <= val));
  });
  document.getElementById('rs').onclick = async () => {
    try { await api('/reviews', { method: 'POST', body: { booking_id: +id, rating: val, comment: document.getElementById('rc').value } }); reload(); }
    catch (e) { document.getElementById('rm').innerHTML = notice(e.message); }
  };
}

async function chatPanel(id) {
  const p = document.getElementById('panel-' + id);
  const draw = async () => {
    const { messages } = await api(`/bookings/${id}/messages`);
    p.innerHTML = `<div class="chat">${messages.map(m => `<div class="bubble ${m.sender_id == state.user.id ? 'me' : ''}">${esc(m.body)}</div>`).join('') || 'No messages yet.'}</div>
      <div class="row"><input id="cm-${id}" placeholder="Type a message"><button class="btn sm" id="cs-${id}" style="flex:0">Send</button></div>`;
    document.getElementById('cs-' + id).onclick = async () => {
      const v = document.getElementById('cm-' + id).value.trim();
      if (!v) return;
      await api(`/bookings/${id}/messages`, { method: 'POST', body: { body: v } });
      draw();
    };
  };
  try { await draw(); } catch (e) { p.innerHTML = notice(e.message); }
}

async function viewProfile() {
  if (!state.user || state.user.role !== 'companion') return location.hash = '#/login';
  let existing = {};
  try { existing = (await api('/companions/' + state.user.id)).companion; } catch (_) {}
  app.innerHTML = `<div class="form" style="max-width:560px"><h1>My companion profile</h1><div id="msg"></div>
    <form id="pf">
      <label>Headline</label><input name="headline" value="${esc(existing.headline)}" required>
      <label>About you</label><textarea name="bio" rows="4" required>${esc(existing.bio)}</textarea>
      <div class="row"><div><label>City</label><input name="city" value="${esc(existing.city)}" required></div>
      <div><label>Rate per hour (KES)</label><input type="number" name="hourly_rate" value="${existing.hourly_rate || ''}" required></div></div>
      <label>Activities (comma separated)</label><input name="activities" value="${esc((existing.activities || []).join(', '))}">
      <label>Languages (comma separated)</label><input name="languages" value="${esc((existing.languages || []).join(', '))}">
      <label><input type="checkbox" name="is_available" style="width:auto" ${existing.is_available === false ? '' : 'checked'}> Available for bookings</label>
      <p><button class="btn">Save profile</button></p></form></div>`;
  document.getElementById('pf').onsubmit = async e => {
    e.preventDefault();
    const f = e.target, list = v => v.split(',').map(s => s.trim()).filter(Boolean);
    try {
      await api('/companions/me', { method: 'PUT', body: {
        headline: f.headline.value, bio: f.bio.value, city: f.city.value, hourly_rate: +f.hourly_rate.value,
        activities: list(f.activities.value), languages: list(f.languages.value), is_available: f.is_available.checked } });
      document.getElementById('msg').innerHTML = notice('Profile saved', 'ok');
    } catch (err) { document.getElementById('msg').innerHTML = notice(err.message); }
  };
}

// ---------- Router ----------
function route() {
  const h = location.hash || '#/';
  renderNav();
  let m;
  if (h === '#/' ) return viewHome();
  if (h === '#/login') return authForm('login');
  if (h === '#/register') return authForm('register');
  if (h === '#/bookings') return viewBookings();
  if (h === '#/profile') return viewProfile();
  if ((m = h.match(/^#\/companion\/(\d+)$/))) return viewCompanion(m[1]);
  viewHome();
}
window.addEventListener('hashchange', route);
route();
