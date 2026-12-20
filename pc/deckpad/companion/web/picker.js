// The pickers: apps, files and folders, websites, and what is open or connected right now. Each one returns what was
// picked as { label, icon, action } (or a list of them), or undefined when it was closed.
import { APP_FILTERS, baseName, findApps, letter, score, siteName, webAddress } from './search.js';
import { api, button, chips, dialog, emptyState, glyph, guarded, h, iconButton, searchBox, skeleton, toast } from './ui.js';

const ask = (question, data = {}) => api('POST', `library/${question}`, data);
const png = (data) => `data:image/png;base64,${data}`;

/** An app's icon, or a letter when it has none. */
function badge(name, data) {
  const box = h('span.app-icon', { 'aria-hidden': 'true' });
  const set = (d) => box.replaceChildren(d ? h('img', { src: png(d), alt: '' }) : h('span.initial', {}, letter(name)));
  if (data !== undefined) set(data);
  box.set = set;
  return box;
}

// ---- apps ---------------------------------------------------------------------------------
const apps = { version: '', list: [], icons: new Map() };
async function loadApps(refresh = false) {
  const r = await ask(refresh ? 'apps.refresh' : 'apps.get', { have: apps.version });
  if (r.apps) { apps.version = r.version; apps.list = r.apps; }
  if (refresh) for (const [id, data] of apps.icons) if (!data) apps.icons.delete(id);
}

/** Fetches icons for rows that come into view, many at a time. */
function iconLoader(root) {
  const waiting = new Map();
  let timer = null;
  const flush = async () => {
    timer = null;
    const ids = [...waiting.keys()].slice(0, 60);
    const boxes = ids.map((id) => waiting.get(id));
    ids.forEach((id) => waiting.delete(id));
    const { icons } = await ask('apps.icons', { ids }).catch(() => ({ icons: {} }));
    ids.forEach((id, i) => { if (id in icons) apps.icons.set(id, icons[id]); boxes[i].set(icons[id] ?? null); });
    if (waiting.size && !timer) timer = setTimeout(flush);
  };
  const seen = new IntersectionObserver((entries) => {
    for (const e of entries) {
      if (!e.isIntersecting) continue;
      seen.unobserve(e.target);
      const { id } = e.target.dataset;
      const box = e.target.querySelector('.app-icon');
      if (apps.icons.has(id)) box.set(apps.icons.get(id));
      else { waiting.set(id, box); timer ??= setTimeout(flush, 40); }
    }
  }, { root, rootMargin: '300px' });
  return seen;
}

/** many = several apps can be chosen, and a list is returned. */
export const pickApps = (many = false) => dialog(many ? 'Add apps' : 'Choose an app', (close) => {
  const s = { query: '', filter: 'all', chosen: [] };
  const list = h('div.picker-list.apps');
  const bar = h('div');
  const foot = h('div.actions');
  const seen = iconLoader(list);
  const take = guarded(async (ids) => {
    const { items } = await ask('apps.pick', { ids });
    if (!items.length) throw new Error('This app is no longer on the PC. Refresh the list.');
    const picked = items.map((i) => ({ ...i, action: { ...i.action, name: i.label } }));
    close(many ? picked : picked[0]);
  });
  const row = (a) => {
    const on = s.chosen.includes(a.id);
    const star = iconButton('star', a.fav ? `Remove ${a.name} from favorites` : `Add ${a.name} to favorites`, guarded(async () => {
      await ask('apps.favorite', { app: a.id, on: !a.fav });
      a.fav = !a.fav;
      draw();
    }), { 'aria-pressed': String(!!a.fav) });
    return h(`div.pick${on ? '.on' : ''}`, { 'data-id': a.id },
      h('button.pick-main', { type: 'button', 'aria-pressed': many ? String(on) : null, 'data-k': a.id, onclick: () => {
        if (!many) { take([a.id]); return; }
        s.chosen = on ? s.chosen.filter((x) => x !== a.id) : [...s.chosen, a.id];
        draw();
      } }, badge(a.name, apps.icons.get(a.id)), h('span.grow', {}, h('b.clip', {}, a.name), h('span.hint.clip', {}, a.publisher || (a.kind === 'store' ? 'Microsoft Store' : 'App'))),
      many && on && glyph('check', 18)), star);
  };
  const draw = () => {
    const key = list.contains(document.activeElement) ? document.activeElement.dataset.k : null;
    const top = list.scrollTop;
    const found = findApps(apps.list, s.query, s.filter);
    const kids = [];
    let last = null;
    for (const a of found) {
      if (!s.query.trim() && s.filter !== 'recent' && letter(a.name) !== last) { last = letter(a.name); kids.push(h('h3', { id: `az-${last}` }, last)); }
      kids.push(row(a));
    }
    if (!found.length) {
      kids.push(emptyState('search', s.query ? `No app matches “${s.query}”` : 'Nothing here yet',
        s.filter === 'favorites' ? 'Click the star next to an app to keep it here.' : 'Try another word, refresh the list, or browse for the program.'));
    }
    list.replaceChildren(...kids);
    list.scrollTop = top;
    list.querySelectorAll('.pick').forEach((x) => seen.observe(x));
    if (key) list.querySelector(`[data-k="${CSS.escape(key)}"]`)?.focus({ preventScroll: true });
    bar.replaceChildren(chips(APP_FILTERS, s.filter, (v) => { s.filter = v; list.scrollTop = 0; draw(); }, 'Show'));
    foot.replaceChildren(
      button('Browse for a program…', async () => {
        const p = await pickFile({ programs: true });
        if (p) close(many ? [p] : p);
      }),
      ...(many ? [] : [button('Type the path…', () => close({ label: '', icon: '', manual: true, action: { type: 'launch', path: '' } }))]),
      h('span.grow'),
      ...(many ? [button(s.chosen.length ? `Add ${s.chosen.length}` : 'Add', () => take(s.chosen), 'primary', { disabled: !s.chosen.length })] : []));
  };
  const load = guarded(async (refresh) => {
    if (refresh || !apps.list.length) list.replaceChildren(skeleton(9, 'Looking for apps'));
    await loadApps(refresh);
    draw();
  });
  if (apps.list.length) draw(); else list.replaceChildren(skeleton(9, 'Looking for apps'));
  load(false);
  return [
    h('div.inline', {}, searchBox('Search apps', '', (v) => { s.query = v; list.scrollTop = 0; draw(); }, { autofocus: true, onkeydown: (e) => {
      const first = findApps(apps.list, s.query, s.filter)[0];
      if (e.key === 'Enter' && !many && s.query.trim() && first) { e.preventDefault(); take([first.id]); }
    } }), iconButton('refresh', 'Refresh the list', () => load(true))),
    bar, list, foot];
}, 'large');

// ---- files and folders ----------------------------------------------------------------------
const size = (n) => (n < 1024 ? `${n} B` : n < 1048576 ? `${Math.round(n / 1024)} KB` : n < 1073741824 ? `${(n / 1048576).toFixed(1)} MB` : `${(n / 1073741824).toFixed(1)} GB`);

/** programs: show programs only. folder: choose a folder and return its path. */
export const pickFile = ({ programs = false, folder = false } = {}) =>
  dialog(folder ? 'Choose a folder' : programs ? 'Browse for a program' : 'Choose a file or folder', (close) => {
    const crumbs = h('nav.crumbs', { 'aria-label': 'Folder' });
    const side = h('div.places');
    const list = h('div.picker-list');
    const foot = h('div.actions');
    let query = '';
    let now = null;
    const take = guarded(async (path) => {
      if (folder) { close(path); return; }
      const p = await ask('files.pick', { path });
      close({ ...p, action: { ...p.action, name: p.label } });
    });
    const entry = (e) => h('div.pick', {}, h('button.pick-main', { type: 'button', onclick: () => (e.dir ? go(e.path) : take(e.path)) },
      glyph(e.dir ? 'folder' : 'file', 22), h('span.grow.clip', { title: e.path }, e.name),
      !e.dir && e.size > 0 && h('span.hint', {}, size(e.size)), e.dir && glyph('right', 18)));
    const draw = () => {
      const entries = (now.path ? now.entries : now.recent).filter((e) => (!folder || e.dir) && score(e.name, query));
      const heading = !now.path && h('h3', {}, folder ? 'Start with a place on the left' : 'Opened lately');
      list.replaceChildren(...[heading, ...entries.map(entry)].filter(Boolean),
        ...(entries.length || !now.path ? [] : [emptyState('folder_open', query ? 'Nothing matches' : 'This folder is empty', folder ? 'You can still choose the folder itself.' : 'Choose another place, or the folder itself.')]),
        ...(now.more ? [h('p.hint', {}, 'There is more in this folder than can be shown.')] : []));
      crumbs.replaceChildren(h('button', { type: 'button', onclick: () => go('') }, 'This PC'),
        ...(now.crumbs ?? []).flatMap((c) => [glyph('right', 16), h('button', { type: 'button', onclick: () => go(c.path) }, c.name)]));
      foot.replaceChildren(...[
        now.path && button(now.pinned ? 'Remove from pinned' : 'Pin this folder', guarded(async () => { await ask('files.pin', { path: now.path, on: !now.pinned }); await go(now.path, true); })),
        h('span.grow'), button('Cancel', () => close()),
        !programs && button(folder ? 'Choose this folder' : 'Use this folder', () => take(now.path), 'primary', { disabled: !now.path })].filter(Boolean));
    };
    const go = guarded(async (path, places = false) => {
      const next = await ask('files.list', { path, programs });
      now = next;
      query = '';
      find.querySelector('input').value = '';
      list.scrollTop = 0;
      if (!path || places) {
        const start = path ? await ask('files.list', { path: '', programs }) : now;
        const place = (p, icon) => h('button.place', { type: 'button', title: p.path, onclick: () => go(p.path) }, glyph(icon, 18), h('span.clip', {}, p.name));
        side.replaceChildren(...start.places.map((p) => place(p, /^[A-Z]:\\?$/i.test(p.path) ? 'storage' : 'folder')),
          ...(start.pinned.length ? [h('h3', {}, 'Pinned'), ...start.pinned.map((p) => place(p, 'star'))] : []));
      }
      draw();
    });
    const find = searchBox('Search in this folder', '', (v) => { query = v; draw(); }, { autofocus: true });
    list.replaceChildren(skeleton(8, 'Opening'));
    go('');
    return [crumbs, find, h('div.browse', {}, side, list), foot];
  }, 'large');

// ---- websites -------------------------------------------------------------------------------
export const pickSite = (current = '') => dialog('Choose a website', (close) => {
  let marks = null;
  let query = '';
  let busy = false;
  const list = h('div.picker-list');
  const hint = h('p.error', { role: 'alert', id: 'site-error' });
  const add = h('button.primary', { type: 'submit' }, 'Use this address');
  const input = h('input', { type: 'text', value: current === 'https://' ? '' : current, placeholder: 'github.com', spellcheck: 'false', autocomplete: 'off', autofocus: true, id: 'site', 'aria-describedby': 'site-error' });
  const take = async (text, title = '') => {
    const url = webAddress(text);
    if (!url) { hint.textContent = 'That isn’t a web address. Try something like github.com.'; input.focus(); return; }
    if (busy) return;
    busy = true;
    hint.textContent = '';
    add.disabled = true;
    add.textContent = 'Looking it up…';
    // Only web pages have a name and an icon to fetch; spotify: or ms-settings: are used as they are.
    const site = /^https?:/i.test(url) ? await ask('web.lookup', { url }).catch(() => ({ url })) : { url };
    close({ label: title || site.label || siteName(url), icon: site.icon || 'mi:public', action: { type: 'open_url', url: site.url || url } });
  };
  const draw = () => {
    const found = (marks ?? []).map((m) => [m, Math.max(score(m.title, query), score(siteName(m.url), query))]).filter(([, s]) => s)
      .sort((a, b) => (query ? b[1] - a[1] : 0)).slice(0, 300).map(([m]) => m);
    list.replaceChildren(...found.map((m) => h('div.pick', {}, h('button.pick-main', { type: 'button', onclick: () => take(m.url, m.title.slice(0, 40)) },
      glyph('public', 22), h('span.grow', {}, h('b.clip', {}, m.title || siteName(m.url)), h('span.hint.clip', {}, `${siteName(m.url)}${m.folder ? ` · ${m.folder}` : ''} · ${m.browser}`))))),
      ...(found.length ? [] : [emptyState('star', query ? 'No bookmark matches' : 'No bookmarks found', 'Type the address above instead.')]));
  };
  list.replaceChildren(h('p.hint', {}, 'DeckPad reads your browsers’ bookmarks only when you open the list.'), button('Show my bookmarks', guarded(async () => {
    list.replaceChildren(skeleton(8));
    marks = (await ask('web.bookmarks')).bookmarks;
    find.hidden = false;
    draw();
  })));
  const find = searchBox('Search bookmarks', '', (v) => { query = v; draw(); });
  find.hidden = true;
  return [h('form', { onsubmit: (e) => { e.preventDefault(); take(input.value); } }, h('label', { for: 'site' }, 'Address'), h('div.with-button', {}, input, add), hint,
    h('p.hint', {}, 'The PC asks the website for its name and icon. Addresses like ms-settings:sound or spotify: work too.')),
  h('h3', {}, 'Bookmarks'), find, list];
}, 'large');

// ---- what is there right now ------------------------------------------------------------------
const LIVE = {
  audio: { title: 'Choose a sound output', question: 'audio.list', field: 'outputs', none: ['headphones', 'No sound output found', 'Connect speakers or headphones and try again.'],
    row: (o) => ({ glyph: 'speaker', name: o.name, detail: o.default ? 'In use now' : '' }),
    pick: (o) => ({ label: o.name.split(' (')[0], icon: /head|ear|buds/i.test(o.name) ? 'mi:headphones' : 'mi:speaker', action: { type: 'audio_output', device: o.id, name: o.name } }) },
  media: { title: 'Choose a media app', question: 'media.list', field: 'apps', none: ['music_note', 'Nothing is playing', 'Start music or a video in the app, then try again.'],
    row: (o) => ({ png: o.png, name: o.name, detail: [o.playing && 'Playing', o.title].filter(Boolean).join(': ') }), pick: (o) => ({ app: o.app, name: o.name }) },
  windows: { title: 'Choose an open app', question: 'windows.list', field: 'windows', none: ['desktop', 'No open windows', 'Open the app first, then try again.'],
    row: (o) => ({ png: o.png, name: o.name || o.app, detail: o.title }), pick: (o) => ({ app: o.app, name: o.name || baseName(o.app) }) },
};
export const pickLive = (kind) => dialog(LIVE[kind].title, (close) => {
  const k = LIVE[kind];
  const list = h('div.picker-list.short');
  const load = async () => {
    list.replaceChildren(skeleton(4));
    try {
      const items = (await ask(k.question))[k.field];
      list.replaceChildren(...items.map((o) => {
        const r = k.row(o);
        return h('div.pick', {}, h('button.pick-main', { type: 'button', onclick: () => close(k.pick(o)) }, r.glyph ? glyph(r.glyph, 24) : badge(r.name, r.png),
          h('span.grow', {}, h('b.clip', {}, r.name), r.detail && h('span.hint.clip', {}, r.detail))));
      }), ...(items.length ? [] : [emptyState(...k.none)]));
    } catch (e) { list.replaceChildren(emptyState('warning', 'That didn’t work', e.message)); }
  };
  load();
  return [list, h('div.actions', {}, button('Refresh', load), button('Cancel', () => close()))];
});

/** Records one shortcut from this PC's keyboard. The keys reach no other program meanwhile, not even Windows. */
export async function recordKeys() {
  try { return (await ask('keys.record')).keys; } catch (e) { toast(e.message, 'error'); return []; }
}
export const stopRecording = () => ask('keys.cancel').catch(() => {});
