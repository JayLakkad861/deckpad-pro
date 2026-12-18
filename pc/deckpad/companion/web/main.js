// Start-up, navigation, and the two-second heartbeat that keeps every page current.
import * as deck from './deck.js';
import { logPage, phones, plugins, settings } from './pages.js';
import { api, glyph, h, loadIcons, startPairing, toast } from './ui.js';

const main = document.getElementById('main');
const nav = document.getElementById('nav');
const PAGES = {
  deck: ['Deck', 'grid_view', { open: deck.open, close: deck.close, update: deck.onState }],
  phones: ['Phones', 'cast', phones],
  plugins: ['Plugins', 'build', plugins],
  log: ['Log', 'terminal', logPage],
  settings: ['Settings', 'settings', settings],
};
let current = null;
let app = null;
let lost = false;

function drawNav() {
  const online = app.phones.filter((p) => p.online);
  nav.replaceChildren(
    h('img', { src: 'logo.svg', alt: 'DeckPad Pro', width: 32, height: 32 }),
    ...Object.entries(PAGES).map(([id, [title, icon]]) => h('button', { type: 'button', 'aria-current': id === current ? 'page' : null, onclick: () => go(id) }, glyph(icon, 22), title)),
    h('div.conn', { title: online.map((p) => p.name).join(', ') || 'No phone is connected' }, h(`span.dot${online.length ? '.on' : ''}`), online.length ? 'Connected' : 'No phone',
      app.dryRun && h('span.tag', {}, 'Dry run')));
}

async function go(id) {
  if (id === current) return;
  PAGES[current]?.[2].close?.();
  current = id;
  drawNav();
  try { await PAGES[id][2].open(main, app); } catch (e) { toast(e.message, 'error'); }
}

function offline(e) {
  if (lost) return;
  lost = true;
  const text = e.status === 401 ? 'This window belongs to an earlier start of DeckPad.' : 'DeckPad Pro isn’t running.';
  document.body.append(h('div.offline', { role: 'alert' }, h('div.card', {}, h('h2', {}, text),
    h('p', {}, 'Click the DeckPad icon next to the Windows clock to open the window again.'),
    deck.isDirty() && h('p.warn', {}, 'Changes you haven’t saved are still in this window, but can’t be saved from it any more.'))));
}

async function beat() {
  try {
    const before = JSON.stringify([app?.phones, app?.dryRun]);
    app = await api('GET', 'state');
    if (lost) { document.querySelector('.offline')?.remove(); lost = false; }
    if (JSON.stringify([app.phones, app.dryRun]) !== before) drawNav();
    await PAGES[current]?.[2].update?.(app);
    if (current === 'deck') await deck.pollVitals();
  } catch (e) {
    if (e.status === 0 || e.status === 401) offline(e); else toast(e.message, 'error');
  }
  setTimeout(beat, document.hidden ? 6000 : 2000);
}

await loadIcons();
try {
  app = await api('GET', 'state');
  await go(startPairing ? 'phones' : 'deck');
  if (startPairing) await phones.pair();
  setTimeout(beat, 2000);
} catch (e) { offline(e); }
