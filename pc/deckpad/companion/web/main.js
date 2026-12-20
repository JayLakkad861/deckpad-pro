// Start-up, the sidebar, and the two-second heartbeat that keeps every page current.
import * as deck from './deck.js';
import { devices } from './devices.js';
import { logPage, plugins, settings } from './pages.js';
import { leave, play } from './motion.js';
import { profiles } from './profiles.js';
import { api, glyph, h, loadIcons, startPage, startPairing, toast } from './ui.js';

const main = document.getElementById('main');
const nav = document.getElementById('nav');
const PAGES = {
  devices: ['Devices', 'phone', devices],
  layout: ['Layout editor', 'grid_view', deck],
  library: ['Actions library', 'layers', deck],
  profiles: ['Profiles', 'apps', profiles],
  plugins: ['Plugins', 'plugin', plugins],
  logs: ['Logs', 'terminal', logPage],
  settings: ['Settings', 'settings', settings],
};
let current = null;
let app = null;
let lost = false;

function drawNav() {
  const online = app.phones.filter((p) => p.online);
  const names = online.map((p) => p.name).join(', ');
  const focused = nav.contains(document.activeElement) ? document.activeElement.dataset.page : null;
  nav.replaceChildren(
    h('div.brand', {}, h('img', { src: 'logo.svg', alt: '', width: 28, height: 28 }), h('b', {}, 'DeckPad Pro')),
    ...Object.entries(PAGES).map(([id, [title, icon]]) => h('a', { href: `#page=${id}`, title, 'data-page': id, 'aria-current': id === current ? 'page' : null },
      id === current && h('i.pill'), glyph(icon, 20), h('span', {}, title))),
    h('div.conn', { role: 'status', title: names || 'No phone is connected' }, h(`span.dot${online.length ? '.on' : ''}`),
      h('span.clip', {}, online.length ? `${online.length === 1 ? names : `${online.length} phones connected`}` : 'No phone connected')),
    ...(app.dryRun ? [h('span.tag', { title: 'Keys, sound and apps are only written to the log' }, 'Test mode')] : []));
  if (focused) nav.querySelector(`[data-page="${focused}"]`)?.focus();
}

const wanted = () => new URLSearchParams(location.hash.slice(1)).get('page');

async function show(id, focus) {
  if (id === current) return;
  const from = nav.querySelector('[aria-current]')?.getBoundingClientRect();
  PAGES[current]?.[2].close?.();
  current = id;
  sessionStorage.setItem('page', id);
  document.title = `${PAGES[id][0]} · DeckPad Pro`;
  drawNav();
  const pill = nav.querySelector('[aria-current] .pill');
  if (from) play(pill, [{ translate: `0 ${from.top - pill.getBoundingClientRect().top}px` }, { translate: '0 0' }]);
  try { await PAGES[id][2].open(main, app, id, go); } catch (e) { if (current === id) toast(e.message, 'error'); }
  if (current === id && from) play(main, [{ opacity: 0 }, {}], '--small');
  if (focus) main.focus({ preventScroll: true });
}
/** Every page has an address, so Back and Forward work. */
function go(id) { location.hash = `page=${id}`; }
addEventListener('hashchange', () => { if (PAGES[wanted()]) show(wanted(), true); });

function offline(e) {
  if (lost) return;
  lost = true;
  const text = e.status === 401 ? 'This window belongs to an earlier start of DeckPad' : 'DeckPad Pro isn’t running';
  document.body.append(h('div.offline', { role: 'alert' }, h('div.card', {}, h('h2', {}, text),
    h('p', {}, 'Click the DeckPad icon next to the Windows clock to open the window again.'),
    deck.isDirty() && h('p.warn', {}, 'Your last changes are still in this window, but can’t be saved from it any more.'))));
}

async function beat() {
  try {
    const before = JSON.stringify([app?.phones, app?.dryRun]);
    const asked = performance.now();
    app = await api('GET', 'state');
    if (lost) { leave(document.querySelector('.offline'), { opacity: 0 }); lost = false; }
    if (JSON.stringify([app.phones, app.dryRun]) !== before) drawNav();
    deck.onState(app, asked);
    const page = PAGES[current]?.[2];
    if (page === deck) await deck.pollVitals(); else await page?.update?.(app);
  } catch (e) {
    if (e.status === 0 || e.status === 401) offline(e); else toast(e.message, 'error');
  }
  setTimeout(beat, document.hidden ? 6000 : 2000);
}

await loadIcons();
try {
  app = await api('GET', 'state');
  await deck.ensureLoaded(app);         // the deck's theme is this window's theme too
  const first = startPairing ? 'devices' : PAGES[startPage] ? startPage : 'layout';
  history.replaceState(null, '', `#page=${first}`);
  await show(first, false);
  if (startPairing) await devices.pair();
  setTimeout(beat, 2000);
} catch (e) { offline(e); }
