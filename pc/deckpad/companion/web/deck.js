// The layout editor: a preview of the phone you can rearrange, and the Actions library that uses the same preview.
// The panel with the settings is in inspector.js.
import { drawFace, drawScreen, faceContext, geometry, place, SCREEN } from './face.js';
import { renderPanel, targets } from './inspector.js';
import { catalog, makeTile } from './library.js';
import { css } from './look.js';
import { Doc, allPages, allTiles, clone, copyPage, findFree, isValid, moveOrSwap, newId, resize, tileAt, vitalsPage } from './model.js';
import { leave, play, positions, settle, turn } from './motion.js';
import { pickApps } from './picker.js';
import { follow } from './themes.js';
import { api, button, dialog, fill, glyph, guarded, h, iconButton, menu, toast } from './ui.js';

/** Shared with inspector.js. el = the parts of the page while it is open. mode: layout | library */
export const S = {
  doc: null, profileId: null, pageId: null, tileId: null, app: null, el: null, mode: 'layout',
  tab: 'action', trigger: 'action', pageTab: 'page', showOn: false, clip: null, saving: false, savedAt: 0, problem: '',
  live: localStorage.getItem('live') !== 'off',
};
export const live = {
  values: {}, metas: new Map(), past: new Map(),
  history(metric, seconds) {
    const now = Date.now();
    return (this.past.get(metric) ?? []).map(([t, v]) => [(now - t) / 1000, v]).filter(([age]) => age <= seconds);
  },
};

export const profile = () => S.doc.cfg.profiles.find((p) => p.id === S.profileId) ?? S.doc.cfg.profiles[0];
export const page = () => profile().pages.find((p) => p.id === S.pageId) ?? profile().pages[0];
export const tile = () => page().tiles.find((t) => t.id === S.tileId);
export const nameOf = (x) => x.name || x.id;
const tileIds = () => new Set(allTiles(S.doc.cfg).map((t) => t.id));
const pageIds = () => new Set(allPages(S.doc.cfg).map((p) => p.id));
const online = () => S.app?.phones.filter((p) => p.online) ?? [];

export const isDirty = () => !!S.doc?.dirty;
/** Other pages that show the deck (Profiles) are redrawn when it changes. */
export const watchers = new Set();

// ---- loading and saving -------------------------------------------------------------------
let undoToast = null;
async function load() {
  const { config, revision } = await api('GET', 'config');
  S.doc = new Doc(config, revision);
  leave(undoToast);
  S.problem = '';
  if (!config.profiles.some((p) => p.id === S.profileId)) S.profileId = config.activeProfile;
  if (!profile().pages.some((p) => p.id === S.pageId)) S.pageId = profile().pages[0].id;
  if (!tile()) S.tileId = null;
  follow(config.deck.theme);
}
export async function ensureLoaded(app) {
  S.app = app;
  if (!S.doc || (!S.doc.dirty && !S.saving && S.doc.revision < app.revision)) await load();
}
export async function reload() {
  await load();
  renderAll();
}

let timer = null;
/** With live sync, a change goes to the phone as soon as you pause for a moment. */
function schedule() {
  clearTimeout(timer);
  if (S.live) timer = setTimeout(() => { if (S.dragging) schedule(); else save(); }, 600);
}

async function save(force = false) {
  clearTimeout(timer);
  if (S.saving) { schedule(); return; }
  if (!S.doc.dirty && !force) return;
  S.saving = true;
  renderStatus();
  const { doc } = S;
  const sent = JSON.stringify(doc.cfg);
  let next = '';
  try {
    const r = await api('PUT', 'config', { config: doc.cfg, base: doc.revision, force });
    doc.markSaved(sent, r.revision);
    S.problem = '';
    if (!S.live) toast(online().length ? 'Saved. The phone is up to date.' : 'Saved. The phone gets it when it connects.');
  } catch (e) {
    if (e.code === 'conflict') {
      next = await dialog('The deck was changed somewhere else', (close) => [
        h('p', {}, 'Someone saved the deck on the phone (or edited config.json) after you opened it here. Only one version can stay.'),
        h('div.actions', {}, button('Decide later', () => close()), button('Load the other version', () => close('theirs')),
          button('Keep mine', () => close('mine'), 'primary'))]);
      if (!next) S.problem = 'the deck was also changed on the phone';
    } else {
      S.problem = e.message;
      if (!S.live) toast(e.message, 'error');
    }
  } finally {
    S.saving = false;
    S.savedAt = performance.now();
  }
  if (next === 'theirs') await guarded(reload)();
  if (next === 'mine') { await save(true); return; }
  renderStatus();
  renderBanner();
  if (S.live && !S.problem && S.doc.dirty) schedule();
}

/** Called with each new state from the PC app (every two seconds). asked = when the question was sent. */
export function onState(app, asked) {
  const before = S.app;
  S.app = app;
  if (!S.doc) return;
  // An answer to a question from before the last save still has the old revision.
  if (app.revision !== S.doc.revision && !S.saving && !S.doc.dirty && asked > S.savedAt) guarded(reload)();
  if (S.el) {
    if (JSON.stringify([before?.plugins, before?.hotkeyErrors]) !== JSON.stringify([app.plugins, app.hotkeyErrors])) {
      if (S.mode === 'library') renderLibrary(); else renderPanel();
    }
    if (JSON.stringify(before?.phones) !== JSON.stringify(app.phones)) { renderStatus(); renderTools(); if (!S.dragging) renderStage(); }
    renderBanner();
    if (S.showOn) drawTiles();
  }
  if (before) {
    for (const t of allTiles(S.doc.cfg)) {
      const why = app.hotkeyErrors[t.id];
      if (why && why !== before.hotkeyErrors[t.id]) toast(`The PC shortcut of “${t.label || 'a button'}” doesn’t work: ${why}.`, 'error');
    }
  }
}

/** Live numbers, only while something on screen shows them. */
export const pollVitals = async () => {
  if (!S.el || !S.doc || document.hidden || !(page().tiles.some((t) => t.widget) || (tile() && S.tab === 'live'))) return;
  const first = live.metas.size === 0;
  const r = await api('GET', 'vitals');
  live.values = r.values;
  live.metas = new Map(r.metrics.map((m) => [m.key, m]));
  const now = Date.now();
  for (const [k, v] of Object.entries(r.values)) {
    const list = live.past.get(k) ?? [];
    list.push([now, v]);
    while (list.length && now - list[0][0] > 125000) list.shift();
    live.past.set(k, list);
  }
  drawTiles();
  if (first && tile() && S.tab === 'live') renderPanel();
};

// ---- edits --------------------------------------------------------------------------------
/** structural: the panel has to be rebuilt too (typing in a field leaves it alone). */
export function edit(key, fn, structural = false) {
  if (!S.doc.edit(key, fn)) return;
  changed();
  if (structural) renderPanel();
}
function changed() {
  leave(undoToast);
  follow(S.doc.cfg.deck.theme);
  renderBar();
  renderStage();
  watchers.forEach((f) => f());
  schedule();
}
export const editTile = (key, fn, structural) => edit(key && `${S.tileId}:${key}`, () => fn(tile()), structural);
export const setTiles = (tiles, key = null) => edit(key, () => { page().tiles = tiles; }, true);

export function select(id) {
  S.tileId = id;
  renderStage();
  if (S.mode === 'library') renderLibraryFoot(); else renderPanel();
}
export function openPage(id) { S.pageId = id; S.tileId = null; renderAll(); }
export function openProfile(id) { S.profileId = id; S.pageId = profile().pages[0].id; S.tileId = null; renderAll(); }

/** Puts new buttons on the page: the first at `spot` if it is free, the others in the next free cells. */
function addTiles(list, spot = null) {
  let last = null;
  let left = 0;
  edit(null, () => {
    const ids = tileIds();
    const pg = page();
    for (const src of list) {
      const t = { row: 0, col: 0, rowSpan: 1, colSpan: 1, label: '', icon: '', ...src, id: newId('t', ids) };
      const tries = [spot && { ...t, ...spot }, spot && { ...t, ...spot, rowSpan: 1, colSpan: 1 }];
      const free = findFree(pg, t.rowSpan, t.colSpan);
      const one = findFree(pg);
      tries.push(free && { ...t, ...free }, one && { ...t, ...one, rowSpan: 1, colSpan: 1 });
      const at = tries.find((x) => x && isValid({ ...pg, tiles: [...pg.tiles, x] }));
      spot = null;
      if (!at) { left++; continue; }
      ids.add(at.id);
      pg.tiles.push(at);
      last = at.id;
    }
  });
  if (left) toast(`${left === 1 ? 'One button' : `${left} buttons`} didn’t fit. Make the grid larger or add a page.`, 'error');
  if (last) select(last);
  return last;
}

const addEntry = guarded(async (entry, spot) => {
  if (!spot && !findFree(page())) { toast('This page is full. Make the grid larger or add a page.', 'error'); return; }
  const t = await makeTile(entry, targets());
  if (!t) return;
  S.tab = t.widget ? 'live' : 'action';
  S.trigger = 'action';
  if (addTiles([t], spot) && S.mode === 'library') offerUndo(`“${t.label}” is on the deck.`);
});

/** The question behind every + on the deck. */
async function askWhat(spot) {
  const what = await dialog('What should the button do?', (close) => [
    h('div.inline', {}, button('Several apps at once…', () => close('apps')), button('Empty button', () => close('empty'))),
    ...catalog(S.app?.plugins ?? [], close, null, { autofocus: true })], 'large');
  if (what === 'apps') {
    const list = await pickApps(true);
    if (list) addTiles(list.map(({ label, icon, action }) => ({ label: label.slice(0, 40), icon: icon || 'mi:apps', action })), spot);
  } else if (what === 'empty') {
    S.tab = 'action';
    addTiles([{ label: 'New button', icon: 'mi:star' }], spot);
  } else if (what) await addEntry(what, spot);
}

export function paste(src = S.clip) {
  if (!src) return;
  const { pcHotkey, ...rest } = clone(src);      // a shortcut can belong to one button only
  addTiles([rest]);
}
export function removeTile() {
  const t = tile();
  if (!t) return;
  S.tileId = null;
  setTiles(page().tiles.filter((x) => x.id !== t.id));
  if (S.mode === 'library') renderLibraryFoot();
  offerUndo(`“${t.label || 'Button'}” is deleted.`);
}
/** Only until the next change: Undo takes back the latest one. */
export function offerUndo(text) {
  undoToast = toast(text, '', { label: 'Undo', run: () => history('undo') });
}
function history(step) {
  if (!S.doc[step]()) return;
  changed();
  if (!tile()) S.tileId = null;
  renderAll();
}

// ---- preview ------------------------------------------------------------------------------
function measure() {
  const room = S.el.stage.getBoundingClientRect();
  return geometry(S.doc.cfg.deck, page(), profile().pages,
    Math.max(0.2, Math.min((room.width - 56) / SCREEN[0], (room.height - 104) / SCREEN[1], 1.8)));
}

let faces = new Map();
let shown = null;        // { g, screen, pageId, at, profileId } of the last drawing
function renderStage() {
  if (!S.el) return;
  const g = measure();
  const ctx = faceContext(S.doc.cfg.deck);
  const refocus = S.el.stage.contains(document.activeElement);
  // The same page at the same size: what moved glides there. Another page: it comes in from its side.
  const last = shown?.screen.isConnected && shown.g.px === g.px ? shown : null;
  const before = last?.pageId === page().id ? positions(last.screen) : null;
  const parts = new Map([...faces].map(([id, f]) => [id, f[0].dataset.part]));
  const phone = online()[0];
  const screen = drawScreen(g, ctx, page(), profile().pages,
    { link: phone ? { wifi: 'Wi-Fi', usb: 'USB' }[phone.link] ?? '' : null, profile: S.doc.cfg.profiles.length > 1 ? nameOf(profile()) : '' });
  screen.addEventListener('pointerdown', (e) => { if (!e.target.closest('button')) select(null); });
  for (let r = 0; r < page().rows; r++) {
    for (let c = 0; c < page().cols; c++) {
      if (tileAt(page(), r, c)) continue;
      const add = h('button.empty', { type: 'button', title: 'Add a button here', 'aria-label': `Add a button at row ${r + 1}, column ${c + 1}`,
        style: { borderRadius: `${Math.min(ctx.deck.tileRadius * g.px, g.cw / 2, g.ch / 2)}px`, color: css(ctx.theme.text) }, onclick: () => askWhat({ row: r, col: c }) }, glyph('add', 22));
      place(add, g.box({ row: r, col: c }));
      screen.append(add);
    }
  }
  faces = new Map();
  for (const t of page().tiles) {
    const face = h('span.face', { 'data-part': parts.get(t.id) });
    const node = h('button.tile', { type: 'button', 'aria-pressed': String(t.id === S.tileId), 'data-id': t.id,
      'aria-label': `${t.label || t.widget?.metric || 'Button'}, row ${t.row + 1}, column ${t.col + 1}`,
      onpointerdown: (e) => drag(e, t.id, node, g, screen), onclick: () => { if (S.tileId !== t.id) select(t.id); }, oncontextmenu: (e) => tileMenu(e, t) }, face);
    place(node, g.box(t));
    if (t.id === S.tileId) node.append(h('span.grip', { title: 'Drag to resize (or Shift + arrow keys)', onpointerdown: (e) => stretch(e, t, node, g) }));
    faces.set(t.id, [face, g.box(t), g.px]);
    screen.append(node);
  }
  S.el.stage.replaceChildren(screen, h('p.hint.tip', {}, S.mode === 'library' ? 'Drag an action here, or click it to use the next free place.'
    : 'Drag to move. Drag a corner to resize. Arrow keys also work.'));
  const at = profile().pages.indexOf(page());
  shown = { g, screen, pageId: page().id, at, profileId: profile().id };
  drawTiles();
  if (before) settle(screen, before);
  else if (last) turn(screen, last.profileId === profile().id ? Math.sign(at - last.at) : 0);
  if (refocus && S.tileId) screen.querySelector(`[data-id="${CSS.escape(S.tileId)}"]`)?.focus({ preventScroll: true });
}

function drawTiles() {
  const ctx = faceContext(S.doc.cfg.deck);
  for (const t of page().tiles) {
    const f = faces.get(t.id);
    if (f) drawFace(f[0], t, ctx, f[1].width, f[1].height, f[2], live, S.showOn && t.action?.type === 'toggle');
  }
}

function tileMenu(e, t) {
  e.preventDefault();
  if (S.tileId !== t.id) select(t.id);
  const node = S.el.stage.querySelector(`[data-id="${CSS.escape(t.id)}"]`);
  const copy = () => { S.clip = clone(t); renderTools(); };
  menu(node, [
    ...(S.mode === 'library' ? [['Edit in the layout editor', () => S.go('layout')]] : []),
    ['Duplicate', () => paste(t)], ['Copy', copy], ['Cut', () => { copy(); removeTile(); }], null, ['Delete', removeTile, { danger: true }]]);
}

function drag(e, id, node, g, screen) {
  if (e.button !== 0 || e.target.classList.contains('grip')) return;
  const start = [e.clientX, e.clientY];
  const t = page().tiles.find((x) => x.id === id);
  let ghost = null;
  let target = null;
  const move = (ev) => {
    const [dx, dy] = [ev.clientX - start[0], ev.clientY - start[1]];
    if (!ghost) {
      if (Math.hypot(dx, dy) < 5) return;
      S.dragging = true;
      node.setPointerCapture(ev.pointerId);
      node.classList.add('dragging');
      ghost = h('div.ghost', { style: { borderRadius: `${S.doc.cfg.deck.tileRadius * g.px}px` } });
      screen.append(ghost);
    }
    node.style.transform = `translate(${dx}px, ${dy}px)`;
    const b = g.box(t);
    const cell = g.cellAt(b.left + dx + g.cw / 2, b.top + dy + g.ch / 2);
    target = { ...cell, tiles: moveOrSwap(page(), id, cell.row, cell.col) };
    ghost.classList.toggle('no', !target.tiles);
    place(ghost, g.box({ ...t, row: Math.max(0, Math.min(page().rows - (t.rowSpan ?? 1), cell.row)),
      col: Math.max(0, Math.min(page().cols - (t.colSpan ?? 1), cell.col)) }));
  };
  const up = () => {
    removeEventListener('pointermove', move);
    removeEventListener('pointerup', up);
    removeEventListener('pointercancel', up);
    if (!ghost) return;
    S.dragging = false;
    S.tileId = id;
    if (target?.tiles) setTiles(target.tiles);
    select(id);
  };
  addEventListener('pointermove', move);
  addEventListener('pointerup', up);
  addEventListener('pointercancel', up);
}

function stretch(e, t, node, g) {
  e.preventDefault();
  e.stopPropagation();
  const box = node.getBoundingClientRect();
  let best = null;
  S.dragging = true;
  const move = (ev) => {
    const cs = Math.max(1, Math.round((ev.clientX - box.left + g.gap) / (g.cw + g.gap)));
    const rs = Math.max(1, Math.round((ev.clientY - box.top + g.gap) / (g.ch + g.gap)));
    const tiles = resize(page(), t.id, rs, cs);
    if (!tiles) return;
    best = tiles;
    place(node, g.box({ ...t, rowSpan: rs, colSpan: cs }));
  };
  const up = () => {
    removeEventListener('pointermove', move);
    removeEventListener('pointerup', up);
    removeEventListener('pointercancel', up);
    S.dragging = false;
    if (best) setTiles(best); else renderStage();
  };
  addEventListener('pointermove', move);
  addEventListener('pointerup', up);
  addEventListener('pointercancel', up);
}

/** Drags an action out of the library onto a free cell. Without moving, it is a click. */
function grab(e, entry) {
  if (e.button !== 0) return;
  const start = [e.clientX, e.clientY];
  let chip = null;
  let ghost = null;
  let spot = null;
  let inside = false;
  const move = (ev) => {
    if (!chip) {
      if (Math.hypot(ev.clientX - start[0], ev.clientY - start[1]) < 6) return;
      S.dragging = true;
      chip = h('div.drag-chip', {}, glyph(entry.icon, 20), entry.label);
      ghost = h('div.ghost', { style: { borderRadius: `${S.doc.cfg.deck.tileRadius * shown.g.px}px` } });
      document.body.append(chip);
      shown.screen.append(ghost);
    }
    chip.style.transform = `translate(${ev.clientX + 12}px, ${ev.clientY + 12}px)`;
    const r = shown.screen.getBoundingClientRect();
    const cell = shown.g.cellAt(ev.clientX - r.left, ev.clientY - r.top);
    inside = cell.row >= 0 && cell.col >= 0 && cell.row < page().rows && cell.col < page().cols;
    spot = inside && !tileAt(page(), cell.row, cell.col) ? cell : null;
    ghost.hidden = !inside;
    ghost.classList.toggle('no', !spot);
    if (inside) place(ghost, shown.g.box(cell));
  };
  const up = (ev) => {
    removeEventListener('pointermove', move);
    removeEventListener('pointerup', up);
    removeEventListener('pointercancel', up);
    if (!chip) return;
    S.dragging = false;
    chip.remove();
    ghost.remove();
    addEventListener('click', notAClick, true);      // the end of a drag is not a click
    setTimeout(() => removeEventListener('click', notAClick, true));
    if (ev.type !== 'pointerup') return;
    if (spot) addEntry(entry, spot);
    else if (inside) toast('That place is taken. Drop it on a free one.');
  };
  addEventListener('pointermove', move);
  addEventListener('pointerup', up);
  addEventListener('pointercancel', up);
}
const notAClick = (e) => { e.stopPropagation(); e.preventDefault(); };

function onKey(e) {
  if (!S.el || !S.doc || document.querySelector('dialog[open], .menu')) return;
  const ctrl = e.ctrlKey || e.metaKey;
  const key = e.key.toLowerCase();
  if (ctrl && key === 's') { e.preventDefault(); save(); return; }
  if (e.target.closest('input, textarea, select, .rec')) return;      // those have their own undo, copy...
  const t = tile();
  const run = (fn) => { e.preventDefault(); fn(); };
  if (ctrl && key === 'z') run(() => history(e.shiftKey ? 'redo' : 'undo'));
  else if (ctrl && key === 'y') run(() => history('redo'));
  else if (ctrl && key === 'v') run(() => paste());
  else if (t && ctrl && key === 'c') run(() => { S.clip = clone(t); renderTools(); toast('Button copied. Ctrl+V pastes it on any page.'); });
  else if (t && ctrl && key === 'd') run(() => paste(t));
  else if (t && key === 'delete') run(removeTile);
  else if (t && key === 'escape') run(() => select(null));
  else if (t && key.startsWith('arrow') && !ctrl) {
    const [dr, dc] = { arrowup: [-1, 0], arrowdown: [1, 0], arrowleft: [0, -1], arrowright: [0, 1] }[key];
    run(() => {
      const tiles = e.shiftKey ? resize(page(), t.id, (t.rowSpan ?? 1) + dr, (t.colSpan ?? 1) + dc)
        : moveOrSwap(page(), t.id, t.row + dr, t.col + dc);
      if (tiles) setTiles(tiles, `${t.id}:arrows`);
    });
  }
}

// ---- top bar ------------------------------------------------------------------------------
function renderBar() {
  if (!S.el) return;
  const p = profile();
  fill(S.el.bar,
    h('select.profile', { 'aria-label': 'Profile', 'data-k': 'profile', onchange: (e) => openProfile(e.target.value) },
      S.doc.cfg.profiles.map((x) => h('option', { value: x.id, selected: x.id === p.id }, nameOf(x)))),
    h('div.pages', { role: 'group', 'aria-label': 'Pages' },
      p.pages.map((pg) => h('button.tab', { type: 'button', 'aria-pressed': String(pg.id === page().id), 'data-k': `pg-${pg.id}`,
        onclick: () => openPage(pg.id) }, pg.folder && glyph('folder', 14), nameOf(pg))),
      h('button.tab', { type: 'button', title: 'New page', 'data-k': 'newpage', onclick: newPage }, glyph('add', 14), 'Page')),
    h('div.end', {},
      iconButton('undo', 'Undo (Ctrl+Z)', () => history('undo'), { disabled: !S.doc.past.length }),
      iconButton('redo', 'Redo (Ctrl+Y)', () => history('redo'), { disabled: !S.doc.future.length }), S.el.status));
  renderStatus();
}

/** Where the changes are: on the phone, saved on the PC, or not saved and why. */
function renderStatus() {
  if (!S.el || !S.doc) return;
  const { dirty } = S.doc;
  const names = online().map((p) => p.name).join(', ');
  const failed = S.problem && dirty;
  const [icon, text, kind] = S.saving ? ['sync', 'Saving…', '']
    : failed ? ['warning', 'Not saved', '.error']
      : dirty ? ['edit', S.live ? 'Saving…' : 'Not saved yet', '']
        : names ? ['check', 'On the phone', '.ok'] : ['save', 'Saved on the PC', ''];
  fill(S.el.status, h(`span.sync${kind}`, { title: failed ? S.problem : names || 'The phone gets it when it connects' }, glyph(icon, 16), text),
    (!S.live || failed) && button(S.live ? 'Try again' : 'Save', () => save(), 'primary', { disabled: !dirty || S.saving, title: 'Ctrl+S', 'data-k': 'save' }));
}

function renderBanner() {
  if (!S.el) return;
  const both = S.app && S.app.revision > S.doc.revision && S.doc.dirty && !S.saving;
  const why = S.problem && S.doc.dirty;
  fill(S.el.banner, (both || why) && h('div.banner', { role: 'alert' }, glyph('warning', 18),
    h('span.grow', {}, both ? 'The deck was also changed on the phone. Your changes here aren’t saved yet.' : `This can’t be saved yet: ${S.problem}`),
    both && button('Load the phone’s version', guarded(reload))));
}

const newPage = async () => {
  const add = (pg) => { edit(null, () => profile().pages.push(pg)); S.pageTab = 'page'; openPage(pg.id); };
  const id = newId('p', pageIds());
  const n = profile().pages.length + 1;
  const kind = await dialog('New page', (close) => h('div.choices', {},
    [['plain', 'grid_view', 'Empty page', 'Reached by swiping'], ['folder', 'folder', 'Folder page', 'Opened by a button, not by swiping'],
      ['vitals', 'speed', 'PC vitals', 'Ready-made gauges and graphs'], ['copy', 'copy', 'Copy of this page', nameOf(page())]]
      .map(([v, icon, title, text]) => h('button.choice', { type: 'button', onclick: () => close(v) }, glyph(icon, 24), h('span', {}, h('b', {}, title), text)))));
  if (kind === 'plain') add({ id, name: `Page ${n}`, rows: 3, cols: 5, tiles: [] });
  if (kind === 'folder') {
    add({ id, name: 'Folder', rows: 3, cols: 5, folder: true, tiles: [
      { id: newId('t', tileIds()), row: 0, col: 0, rowSpan: 1, colSpan: 1, label: 'Back', icon: 'mi:undo', action: { type: 'back' } }] });
  }
  if (kind === 'copy') { const c = copyPage(page(), S.doc.cfg); c.name = `${nameOf(page())} copy`; add(c); }
  if (kind === 'vitals') {
    const r = await api('GET', 'vitals').catch(() => ({ metrics: [] }));
    add(vitalsPage(id, new Set(r.metrics.map((m) => m.key)), tileIds()));
  }
};

// ---- below the preview, and the library ------------------------------------------------------
function renderTools() {
  if (!S.el) return;
  const phones = online();
  const elsewhere = phones.some((p) => p.profile && p.profile !== profile().id);
  fill(S.el.tools,
    h('span.phone-name', {}, glyph('phone', 16), h('span.clip', {}, phones.length ? phones.map((p) => p.name).join(', ') : 'No phone connected')),
    elsewhere && button('Show this profile on the phone', guarded(() => showOnPhone(profile())), 'quiet', { 'data-k': 'show' }),
    h('span.grow'),
    S.clip && button('Paste button', () => paste(), 'quiet', { 'data-k': 'paste' }),
    h('label.check', {}, h('input', { type: 'checkbox', checked: S.showOn, 'data-k': 'on', onchange: (e) => { S.showOn = e.target.checked; drawTiles(); } }), 'Show switches as on'),
    h('label.check', { title: 'Changes reach the phone by themselves. Undo works as always.' }, h('input', { type: 'checkbox', checked: S.live, 'data-k': 'live', onchange: (e) => {
      S.live = e.target.checked;
      localStorage.setItem('live', S.live ? 'on' : 'off');
      renderStatus();
      schedule();
    } }), 'Live sync'));
}
export async function showOnPhone(p) {
  if (isDirty()) await save();
  const { phones } = await api('POST', 'profile', { id: p.id });
  toast(phones ? `The phone shows “${nameOf(p)}”.` : 'No phone is connected.');
}

function renderLibrary() {
  if (!S.el || S.mode !== 'library') return;
  S.el.foot = h('div.library-foot');
  S.el.panel.replaceChildren(h('h2', {}, 'Actions library'), h('p.hint', {}, 'Drag an action onto the deck, or click it to use the next free place.'),
    ...catalog(S.app?.plugins ?? [], (e) => addEntry(e, null), grab), S.el.foot);
  renderLibraryFoot();
}
function renderLibraryFoot() {
  const t = tile();
  fill(S.el.foot, t && h('div.chosen', {}, h('div.grow', {}, h('b.clip', {}, t.label || 'Button'), h('p.hint', {}, 'Selected')),
    iconButton('delete', 'Delete (Del)', removeTile), button('Edit', () => S.go('layout'), 'primary')));
}

function renderAll() {
  watchers.forEach((f) => f());
  if (!S.el) return;
  renderBar();
  renderBanner();
  renderTools();
  renderStage();
  if (S.mode === 'library') renderLibraryFoot(); else renderPanel();
}

// ---- page life cycle ----------------------------------------------------------------------
let observer = null;
/** mode: layout | library. go(page) switches to another page of the window. */
export async function open(main, app, mode, go) {
  await ensureLoaded(app);
  S.mode = mode;
  S.go = go;
  S.el = { bar: h('header.bar'), banner: h('div'), stage: h('div.stage'), tools: h('div.tools'), status: h('div.status-box', { role: 'status' }),
    panel: h(`aside.panel${mode === 'library' ? '.library' : ''}`, { 'aria-label': mode === 'library' ? 'Actions' : 'Settings' }) };
  main.replaceChildren(h('div.deck', {}, h('div.canvas', {}, h('h1.hidden', {}, mode === 'library' ? 'Actions library' : 'Layout editor'),
    S.el.bar, S.el.banner, S.el.stage, S.el.tools), S.el.panel));
  if (mode === 'library') renderLibrary();
  renderAll();
  observer = new ResizeObserver(() => { if (!S.dragging) renderStage(); });
  observer.observe(S.el.stage);
  pollVitals().catch(() => {});
}
export function close() {
  observer?.disconnect();
  S.el = null;
}

addEventListener('keydown', onKey);
addEventListener('beforeunload', (e) => {
  if (!isDirty()) return;
  if (S.live) save();
  e.preventDefault();
});
