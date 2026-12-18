// The Deck page: a preview of the phone you can rearrange, and an inspector for what is selected.
import { actionForm, keysField } from './actions.js';
import { drawFace, drawIcon, themeColors } from './face.js';
import { Doc, MAX_GRID, actionTypes, allPages, allTiles, clone, copyPage, copyProfile, cssColor, findFree, gridFits, moveOrSwap,
  newId, resize, thresholds, tileAt, vitalsPage } from './model.js';
import { api, button, confirmBox, dialog, fill, glyph, guarded, h, iconButton, numberRow, pack, pickFile, row, selectRow,
  sliderRow, switchRow, tabs, textRow, areaRow, toast } from './ui.js';

const S = {
  doc: null, profileId: null, pageId: null, tileId: null, app: null,
  tab: 'look', trigger: 'action', pageTab: 'page', portrait: false, showOn: false, clip: null, saving: false,
};
const live = {
  values: {}, metas: new Map(), past: new Map(),
  history(metric, seconds) {
    const now = Date.now();
    return (this.past.get(metric) ?? []).map(([t, v]) => [(now - t) / 1000, v]).filter(([age]) => age <= seconds);
  },
};
let el = null;      // { bar, stage, tools, panel, banner } while the page is open

const profile = () => S.doc.cfg.profiles.find((p) => p.id === S.profileId) ?? S.doc.cfg.profiles[0];
const page = () => profile().pages.find((p) => p.id === S.pageId) ?? profile().pages[0];
const tile = () => page().tiles.find((t) => t.id === S.tileId);
const nameOf = (x) => x.name || x.id;
const tileIds = () => new Set(allTiles(S.doc.cfg).map((t) => t.id));
const pageIds = () => new Set(allPages(S.doc.cfg).map((p) => p.id));

export const isDirty = () => !!S.doc?.dirty;

// ---- loading and saving -------------------------------------------------------------------
async function load() {
  const { config, revision } = await api('GET', 'config');
  S.doc = new Doc(config, revision);
  S.profileId ??= config.activeProfile;
  S.pageId ??= profile().pages[0].id;
}

export async function reload() {
  await load();
  renderAll();
}

const save = guarded(async (force = false) => {
  if (S.saving || (!S.doc.dirty && !force)) return;
  S.saving = true;
  renderBar();
  const sent = JSON.stringify(S.doc.cfg);
  try {
    const r = await api('PUT', 'config', { config: S.doc.cfg, base: S.doc.revision, force });
    S.doc.markSaved(sent, r.revision);
    const online = S.app?.phones.some((p) => p.online);
    toast(online ? 'Saved. The phone is up to date.' : 'Saved. The phone gets it when it connects.');
  } catch (e) {
    if (e.code !== 'conflict') throw e;
    const pick = await dialog('The deck was changed somewhere else', (close) => [
      h('p', {}, 'Someone saved the deck on the phone (or edited config.json) after you opened it here. Only one version can stay.'),
      h('div.actions', {}, button('Cancel', () => close()), button('Load the other version', () => close('theirs')),
        button('Keep mine', () => close('mine'), 'primary'))]);
    if (pick === 'theirs') await reload();
    if (pick === 'mine') { S.saving = false; await save(true); }
  } finally {
    S.saving = false;
    renderBar();
    renderBanner();
  }
});

/** Called with each new state from the PC app (every two seconds). */
export function onState(app) {
  const before = S.app;
  S.app = app;
  if (!el || !S.doc) return;
  if (app.revision !== S.doc.revision && !S.saving && !S.doc.dirty) guarded(reload)();
  if (JSON.stringify([before?.plugins, before?.hotkeyErrors]) !== JSON.stringify([app.plugins, app.hotkeyErrors])) renderPanel();
  renderBanner();
  if (before) {
    for (const t of allTiles(S.doc.cfg)) {
      const why = app.hotkeyErrors[t.id];
      if (why && why !== before.hotkeyErrors[t.id]) toast(`The PC shortcut of “${t.label || 'a button'}” doesn’t work: ${why}.`, 'error');
    }
  }
  if (S.showOn) drawTiles();
}

/** Live numbers, only while something on screen shows them. */
export const pollVitals = async () => {
  if (!el || !S.doc || document.hidden || !(page().tiles.some((t) => t.widget) || (tile() && S.tab === 'live'))) return;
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
/** structural: the inspector has to be rebuilt too (typing in a field leaves it alone). */
function edit(key, fn, structural = false) {
  if (!S.doc.edit(key, fn)) return;
  renderBar();
  renderStage();
  if (structural) renderPanel();
}
const editTile = (key, fn, structural) => edit(key && `${S.tileId}:${key}`, () => fn(tile()), structural);
const setTiles = (tiles, key = null) => edit(key, () => { page().tiles = tiles; }, true);

function select(id) {
  S.tileId = id;
  renderStage();
  renderPanel();
}
function openPage(id) { S.pageId = id; S.tileId = null; renderAll(); }
function openProfile(id) { S.profileId = id; S.pageId = profile().pages[0].id; S.tileId = null; renderAll(); }

function addTile(row, col) {
  const id = newId('t', tileIds());
  edit(null, () => page().tiles.push({ id, row, col, rowSpan: 1, colSpan: 1, label: 'New', icon: 'mi:star' }));
  S.tab = 'look';
  select(id);
}
function paste(src = S.clip) {
  if (!src) return;
  const spot = findFree(page(), src.rowSpan ?? 1, src.colSpan ?? 1);
  const one = spot ?? findFree(page());
  if (!one) { toast('There is no free space on this page. Make the grid larger first.', 'error'); return; }
  const copy = { ...clone(src), id: newId('t', tileIds()), ...one, ...(spot ? {} : { rowSpan: 1, colSpan: 1 }) };
  delete copy.pcHotkey;      // a shortcut can belong to one button only
  edit(null, () => page().tiles.push(copy));
  select(copy.id);
}
function removeTile() {
  if (!tile()) return;
  const id = S.tileId;
  S.tileId = null;
  setTiles(page().tiles.filter((t) => t.id !== id));
}
function history(step) {
  if (!S.doc[step]()) return;
  if (!tile()) S.tileId = null;
  renderAll();
}

// ---- preview ------------------------------------------------------------------------------
// A 20:9 phone, like the Realme 6i: 800 x 360 dp in landscape.
function geometry() {
  const d = S.doc.cfg.deck;
  const [w, hgt] = S.portrait ? [360, 800] : [800, 360];
  const room = el.stage.getBoundingClientRect();
  const px = Math.max(0.2, Math.min((room.width - 56) / w, (room.height - 56) / hgt, 1.6));
  const { rows, cols } = page();
  const gap = d.tileSpacing * px;
  const pad = d.pagePadding * px;
  const [W, H] = [w * px - 2 * pad, hgt * px - 2 * pad];
  let cw = Math.max(0, (W - gap * (cols - 1)) / cols);
  let ch = Math.max(0, (H - gap * (rows - 1)) / rows);
  if (d.tileAspect > 0) { if (cw / ch > d.tileAspect) cw = ch * d.tileAspect; else ch = cw / d.tileAspect; }
  const x0 = pad + (W - (cw * cols + gap * (cols - 1))) / 2;
  const y0 = pad + (H - (ch * rows + gap * (rows - 1))) / 2;
  return {
    px, width: w * px, height: hgt * px, cw, ch, gap,
    box: (t) => ({ left: x0 + t.col * (cw + gap), top: y0 + t.row * (ch + gap),
      width: cw * (t.colSpan ?? 1) + gap * ((t.colSpan ?? 1) - 1), height: ch * (t.rowSpan ?? 1) + gap * ((t.rowSpan ?? 1) - 1) }),
    cellAt: (x, y) => ({ row: Math.floor((y - y0 + gap / 2) / (ch + gap)), col: Math.floor((x - x0 + gap / 2) / (cw + gap)) }),
  };
}
const place = (node, b) => Object.assign(node.style, Object.fromEntries(Object.entries(b).map(([k, v]) => [k, `${v}px`])));

let faces = new Map();
function renderStage() {
  if (!el) return;
  const g = geometry();
  const deck = S.doc.cfg.deck;
  const theme = themeColors(deck.theme);
  const refocus = el.stage.contains(document.activeElement);
  const screen = h('div.screen', { style: { width: `${g.width}px`, height: `${g.height}px`, background: theme.background },
    onpointerdown: (e) => { if (e.target === screen) select(null); } });
  for (let r = 0; r < page().rows; r++) {
    for (let c = 0; c < page().cols; c++) {
      if (tileAt(page(), r, c)) continue;
      const add = h('button.empty', { type: 'button', title: 'Add a button here', 'aria-label': `Add a button at row ${r + 1}, column ${c + 1}`,
        style: { borderRadius: `${deck.tileRadius * g.px}px`, color: theme.text }, onclick: () => addTile(r, c) }, glyph('add', 22));
      place(add, g.box({ row: r, col: c }));
      screen.append(add);
    }
  }
  faces = new Map();
  for (const t of page().tiles) {
    const face = h('span.face');
    const node = h('button.tile', { type: 'button', 'aria-pressed': String(t.id === S.tileId), 'data-id': t.id,
      'aria-label': `${t.label || t.widget?.metric || 'Button'}, row ${t.row + 1}, column ${t.col + 1}`,
      onpointerdown: (e) => drag(e, t.id, node, g, screen), onclick: () => { if (S.tileId !== t.id) select(t.id); } }, face);
    place(node, g.box(t));
    if (t.id === S.tileId) node.append(h('span.grip', { title: 'Drag to resize', onpointerdown: (e) => stretch(e, t, node, g) }));
    faces.set(t.id, [face, g.box(t), g.px]);
    screen.append(node);
  }
  el.stage.replaceChildren(screen);
  drawTiles();
  if (refocus && S.tileId) screen.querySelector(`[data-id="${CSS.escape(S.tileId)}"]`)?.focus({ preventScroll: true });
}

function drawTiles() {
  const { deck } = S.doc.cfg;
  const theme = themeColors(deck.theme);
  for (const t of page().tiles) {
    const f = faces.get(t.id);
    if (f) drawFace(f[0], t, deck, theme, f[1].width, f[1].height, f[2], live, S.showOn && t.action?.type === 'toggle');
  }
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
    S.tileId = id;
    if (target?.tiles) setTiles(target.tiles);
    renderStage();
    renderPanel();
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
    if (best) setTiles(best); else renderStage();
  };
  addEventListener('pointermove', move);
  addEventListener('pointerup', up);
  addEventListener('pointercancel', up);
}

function onKey(e) {
  if (!el || !S.doc || document.querySelector('dialog[open]')) return;
  const ctrl = e.ctrlKey || e.metaKey;
  const key = e.key.toLowerCase();
  if (ctrl && key === 's') { e.preventDefault(); save(); return; }
  if (e.target.closest('input, textarea, select, .rec')) return;      // those have their own undo, copy...
  const t = tile();
  const run = (fn) => { e.preventDefault(); fn(); };
  if (ctrl && key === 'z') run(() => history(e.shiftKey ? 'redo' : 'undo'));
  else if (ctrl && key === 'y') run(() => history('redo'));
  else if (ctrl && key === 'v') run(() => paste());
  else if (t && ctrl && key === 'c') run(() => { S.clip = clone(t); toast('Button copied. Ctrl+V pastes it on any page.'); });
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
  if (!el) return;
  const p = profile();
  const dirty = S.doc.dirty;
  fill(el.bar,
    h('div.profile', {},
      h('select', { 'aria-label': 'Profile', 'data-k': 'profile', value: p.id, onchange: (e) => openProfile(e.target.value) },
        S.doc.cfg.profiles.map((x) => h('option', { value: x.id, selected: x.id === p.id }, nameOf(x)))),
      iconButton('add', 'New profile', newProfile)),
    h('div.pages', { role: 'tablist', 'aria-label': 'Pages' },
      p.pages.map((pg) => h('button.tab', { type: 'button', role: 'tab', 'aria-selected': String(pg.id === page().id), 'data-k': `pg-${pg.id}`,
        onclick: () => openPage(pg.id) }, pg.folder && glyph('folder', 14), nameOf(pg))),
      iconButton('add', 'New page', newPage)),
    h('div.end', {},
      iconButton('undo', 'Undo (Ctrl+Z)', () => history('undo'), { disabled: !S.doc.past.length }),
      iconButton('redo', 'Redo (Ctrl+Y)', () => history('redo'), { disabled: !S.doc.future.length }),
      button(S.saving ? 'Saving…' : dirty ? 'Save' : 'Saved', () => save(), 'primary', { disabled: !dirty || S.saving, title: 'Ctrl+S' })));
}

function renderBanner() {
  if (!el) return;
  const changed = S.app && S.app.revision !== S.doc.revision && S.doc.dirty && !S.saving;
  fill(el.banner, changed && h('div.banner', {},
    h('span.grow', {}, 'The deck was also changed on the phone. Your changes here aren’t saved yet.'),
    button('Load the phone’s version', guarded(reload))));
}

const newProfile = () => {
  const n = S.doc.cfg.profiles.length + 1;
  const p = { id: newId('profile_', new Set(S.doc.cfg.profiles.map((x) => x.id))), name: `Profile ${n}`, apps: [],
    pages: [{ id: newId('p', pageIds()), name: 'Main', rows: 3, cols: 5, tiles: [] }] };
  edit(null, (c) => c.profiles.push(p));
  S.pageTab = 'profile';
  openProfile(p.id);
};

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
      { id: newId('t', tileIds()), row: 0, col: 0, rowSpan: 1, colSpan: 1, label: 'Back', icon: '↩', action: { type: 'back' } }] });
  }
  if (kind === 'copy') { const c = copyPage(page(), S.doc.cfg); c.name = `${nameOf(page())} copy`; add(c); }
  if (kind === 'vitals') {
    const r = await api('GET', 'vitals').catch(() => ({ metrics: [] }));
    add(vitalsPage(id, new Set(r.metrics.map((m) => m.key)), tileIds()));
  }
};

// ---- inspector: a button ------------------------------------------------------------------
const PALETTE = ['#212121', '#37474F', '#757575', '#B71C1C', '#E53935', '#FB8C00', '#FDD835', '#43A047', '#00695C', '#00ACC1',
  '#1565C0', '#3949AB', '#6A1B9A', '#D81B60'];

/** Swatch, hex box and quick colours. "" = the theme's own colour. */
function colorRow(label, hex, fallback, onPick, { required } = {}) {
  return row(label, (id) => {
    const swatch = h('input.swatch', { type: 'color', value: (cssColor(hex) ?? fallback).slice(0, 7).toLowerCase(), 'aria-label': `${label}: pick`,
      oninput: (e) => { box.value = e.target.value.toUpperCase(); box.classList.remove('bad'); onPick(box.value); } });
    const box = h('input.hex', { id, type: 'text', value: hex ?? '', placeholder: required ? '' : 'Theme', 'data-k': label, spellcheck: 'false', maxlength: 9,
      oninput: (e) => {
        const v = e.target.value.trim();
        const css = cssColor(v);
        const ok = css || (!v && !required);
        box.classList.toggle('bad', !ok);
        if (!ok) return;
        if (css) swatch.value = css.slice(0, 7).toLowerCase();
        onPick(v.toUpperCase());
      } });
    const quick = h('div.palette', {}, PALETTE.map((c) => h('button', { type: 'button', title: c, 'aria-label': `${label} ${c}`, style: { background: c },
      onclick: () => { box.value = c; swatch.value = c.toLowerCase(); box.classList.remove('bad'); onPick(c); } })));
    return h('div', {}, h('div.color', {}, swatch, box, !required && button('Theme', () => { box.value = ''; box.classList.remove('bad'); onPick(''); }, 'quiet')), quick);
  });
}

function iconRow(label, key) {
  const t = tile();
  return row(label, (id) => h('div.inline', {},
    h('button.icon-pick', { id, type: 'button', 'data-k': key, onclick: guarded(async () => {
      const icon = await pickIcon(t[key] ?? '');
      if (icon !== undefined) editTile(null, (x) => { x[key] = icon; }, true);
    }) }, t[key] ? drawIcon(t[key], 26, 'currentColor') : null, t[key] ? 'Change…' : 'Choose…'),
    t[key] && button('Remove', () => editTile(null, (x) => { x[key] = ''; }, true), 'quiet')));
}

function pickIcon(current) {
  return dialog('Choose an icon', (close) => {
    const grid = h('div.icon-grid');
    const draw = (q) => {
      const names = Object.keys(pack.icons).filter((n) => n.replaceAll('_', ' ').includes(q.trim().toLowerCase()));
      grid.replaceChildren(
        ...names.map((n) => h(`button${current === `mi:${n}` ? '.on' : ''}`, { type: 'button', title: n.replaceAll('_', ' '), 'aria-label': n.replaceAll('_', ' '),
          onclick: () => close(`mi:${n}`) }, glyph(n, 26))),
        ...(q.trim() ? [] : pack.emoji.map((x) => h('button.emoji', { type: 'button', 'aria-label': x, onclick: () => close(x) }, x))));
      if (!names.length && q.trim()) grid.append(h('p.hint', {}, 'No icon with that name. Use a picture, or type an emoji below.'));
    };
    draw('');
    const own = h('input', { type: 'text', maxlength: 8, placeholder: 'Win + . opens the emoji list', 'aria-label': 'Emoji or short text',
      value: current.startsWith('mi:') || current.startsWith('img:') ? '' : current });
    return [
      h('input', { type: 'search', placeholder: 'Search icons', 'aria-label': 'Search icons', autofocus: true, oninput: (e) => draw(e.target.value) }),
      grid,
      h('form.inline', { onsubmit: (e) => { e.preventDefault(); if (own.value.trim()) close(own.value.trim()); } }, own, h('button', { type: 'submit' }, 'Use this text')),
      h('div.actions', {}, button('Cancel', () => close()), button('Use a picture…', guarded(async () => {
        const file = await pickFile('image/*');
        if (!file) return;
        if (file.size > 4 * 1024 * 1024) throw new Error('That picture is larger than 4 MB.');
        close((await api('POST', 'icons', file)).icon);
      }), 'primary'))];
  }, 'wide');
}

function lookTab(t) {
  const deck = S.doc.cfg.deck;
  const theme = themeColors(deck.theme);
  const set = (key) => (v) => editTile(key, (x) => { x[key] = v; });
  const size = (key, d) => {
    const tiles = resize(page(), t.id, (t.rowSpan ?? 1) + (key === 'rowSpan' ? d : 0), (t.colSpan ?? 1) + (key === 'colSpan' ? d : 0));
    if (tiles) setTiles(tiles); else toast('Another button is in the way, or the page ends here.', 'error');
  };
  const stepper = (label, key) => row(label, (id) => h('div.stepper', {}, button('−', () => size(key, -1), 'icon', { 'aria-label': `${label}: smaller`, 'data-k': `${key}-`, disabled: (t[key] ?? 1) <= 1 }),
    h('output', { id }, t[key] ?? 1), button('+', () => size(key, 1), 'icon', { 'aria-label': `${label}: larger`, 'data-k': `${key}+` })));
  return [
    textRow('Label', t.label, (v) => set('label')(v.slice(0, 40)), { k: 'label' }),
    !t.widget && iconRow('Icon', 'icon'),
    h('div.two', {}, stepper('Columns wide', 'colSpan'), stepper('Rows high', 'rowSpan')),
    selectRow('Label position', t.labelPos ?? 'bottom', [['bottom', 'Below the icon'], ['top', 'Above the icon'], ['hidden', 'Hidden'], ['only', 'Label only, no icon']], set('labelPos'), { k: 'labelPos' }),
    switchRow('Bold label', t.bold, set('bold')),
    !t.widget && switchRow('Own icon size', t.iconScale != null, (on) => editTile(null, (x) => { if (on) x.iconScale = deck.iconScale; else delete x.iconScale; }, true)),
    !t.widget && t.iconScale != null && sliderRow('Icon size', t.iconScale, 0.1, 0.9, 0.01, (v) => `${Math.round(v * 100)}%`, set('iconScale'), { k: 'iconScale' }),
    h('h3', {}, 'Colours'),
    colorRow('Background', t.bg, theme.tile, set('bg')),
    colorRow('Text and icon', t.fg, theme.text, set('fg')),
    h('details', { open: !!(t.bg2 || t.borderWidth || t.pressedBg) }, h('summary', {}, 'More: gradient, border, pressed'),
      colorRow('Fade to (gradient)', t.bg2, cssColor(t.bg) ?? theme.tile, set('bg2')),
      sliderRow('Border', t.borderWidth ?? 0, 0, 8, 1, (v) => (v ? `${v} dp` : 'None'), set('borderWidth'), { k: 'borderWidth' }),
      colorRow('Border colour', t.border, theme.accent, set('border')),
      colorRow('While pressed', t.pressedBg, theme.tile, set('pressedBg'))),
    t.action?.type === 'toggle' && [
      h('h3', {}, 'While it is on'),
      h('p.hint', {}, 'Leave these empty to only outline the button.'),
      textRow('Label', t.onLabel, set('onLabel'), { k: 'onLabel' }), iconRow('Icon', 'onIcon'), colorRow('Background while on', t.onBg, theme.accent, set('onBg'))],
  ];
}

const NEEDS_FOCUS = ['hotkey', 'text', 'window'];
async function test(t, action) {
  const types = actionTypes(action);
  if (types.has('system') && !(await confirmBox('Run this now?', 'This action can lock, sleep, sign out, restart or shut down this PC. Save your work first.', 'Run it', true))) return;
  const delay = NEEDS_FOCUS.some((x) => types.has(x)) ? 3 : 0;
  if (delay) toast('Click the window it should act on. It runs in 3 seconds.');
  const r = await api('POST', 'test', { tile: t.id, action, delay });
  if (!r.ok) toast(r.error, 'error');
  else toast(`${S.app?.dryRun ? 'Dry run: keys, sound and apps were only logged.' : 'Done.'}${typeof r.value === 'string' ? ` ${r.value}` : ''}`);
}

function actionTab(t) {
  const key = S.trigger;
  const p = profile();
  const ctx = {
    folders: p.pages.filter((x) => x.folder).map((x) => [x.id, nameOf(x)]),
    profiles: S.doc.cfg.profiles.map((x) => [x.id, nameOf(x)]),
    plugins: S.app?.plugins ?? [],
  };
  const a = t[key];
  return [
    tabs([['action', 'Tap'], ['holdAction', 'Long press'], ['doubleAction', 'Double tap']].map(([k, n]) => [k, t[k] ? `${n} •` : n]), key,
      (v) => { S.trigger = v; renderPanel(); }, 'Gesture'),
    key === 'doubleAction' && a && h('p.hint', {}, 'With a double tap set, a single tap waits about 0.3 seconds to see whether a second one follows.'),
    actionForm(a ?? null, (next, structural) => editTile(key, (x) => { if (next) x[key] = next; else delete x[key]; }, structural), ctx),
    key === 'action' && a && switchRow('Ask before running', t.confirm, (v) => editTile(null, (x) => { x.confirm = v; }), { hint: 'The phone shows “Are you sure?” first.' }),
    key === 'action' && a && !['folder', 'back', 'profile'].includes(a.type) && [
      keysField({ label: 'Keyboard shortcut on this PC', key: 'pcHotkey', hint: 'Optional. Runs this button from any program, such as ctrl+alt+f1. Works after you save.' },
        t.pcHotkey, (keys) => editTile('pcHotkey', (x) => { if (keys.length) x.pcHotkey = keys; else delete x.pcHotkey; })),
      S.app?.hotkeyErrors?.[t.id] && h('p.error', { role: 'alert' }, `This shortcut doesn’t work: ${S.app.hotkeyErrors[t.id]}.`)],
    a && !['folder', 'back', 'profile'].includes(a.type) && button('Test on this PC', guarded(() => test(t, tile()[key]))),
  ];
}

function liveTab(t) {
  const w = t.widget;
  const set = (key) => (v) => editTile(`w-${key}`, (x) => { if (v == null || v === '') delete x.widget[key]; else x.widget[key] = v; });
  const levels = (x, metric, type) => {
    const [warn, crit] = type === 'graph' ? [null, null] : thresholds(metric);
    for (const [k, v] of [['warn', warn], ['crit', crit]]) if (v == null) delete x[k]; else x[k] = v;
  };
  const kind = selectRow('Show as', w?.type ?? '', [['', 'Nothing (a normal button)'], ['gauge', 'Gauge'], ['bar', 'Bar'], ['graph', 'Graph'], ['value', 'Number']],
    (v) => editTile(null, (x) => {
      if (!v) delete x.widget;
      else if (x.widget) x.widget.type = v;
      else { x.widget = { type: v, metric: 'cpu.usage' }; levels(x.widget, 'cpu.usage', v); }
    }, true), { k: 'wtype', hint: w ? null : 'A live value from this PC instead of the icon. The button can still have actions.' });
  if (!w) return [kind];
  const groups = new Map();
  for (const m of live.metas.values()) {
    const g = m.key.startsWith('cpu.core.') ? 'CPU cores' : m.group || 'Other';
    groups.set(g, [...(groups.get(g) ?? []), m]);
  }
  const meta = live.metas.get(w.metric);
  return [
    kind,
    row('Value', (id) => {
      const s = h('select', { id, 'data-k': 'metric', onchange: (e) => editTile(null, (x) => {
        x.widget.metric = e.target.value;
        delete x.widget.max;
        levels(x.widget, e.target.value, w.type);
      }, true) },
      !meta && h('option', { value: w.metric }, live.metas.size ? `${w.metric} (not reported right now)` : w.metric),
      [...groups].map(([g, list]) => h('optgroup', { label: g }, list.map((m) => h('option', { value: m.key }, m.label)))));
      s.value = w.metric;
      return s;
    }, /^cpu\.(temp|power|clock)$/.test(w.metric) ? 'Needs LibreHardwareMonitor running on this PC. See Settings.' : null),
    h('div.two', {}, numberRow('Amber from', w.warn, set('warn'), { k: 'warn', empty: true, step: 'any' }), numberRow('Red from', w.crit, set('crit'), { k: 'crit', empty: true, step: 'any' })),
    h('p.hint', {}, 'Make red lower than amber when low values are the bad ones, such as a battery.'),
    numberRow('Full scale', w.max, set('max'), { k: 'max', empty: true, min: 0, step: 'any', placeholder: meta?.max ? String(meta.max) : 'Automatic' }),
    w.type === 'graph' && sliderRow('Time shown', w.span ?? 60, 10, 120, 5, (v) => `${v} s`, set('span'), { k: 'span' }),
    colorRow('Normal colour', w.color, themeColors(S.doc.cfg.deck.theme).accent, set('color')),
  ];
}

// ---- inspector: page, profile, style --------------------------------------------------------
function pageTab() {
  const pg = page();
  const p = profile();
  const i = p.pages.indexOf(pg);
  const set = (key, fn, structural) => edit(`${pg.id}:${key}`, () => fn(page()), structural);
  const grid = (key) => (v) => {
    const next = { rows: pg.rows, cols: pg.cols, [key]: v };
    if (gridFits(page(), next.rows, next.cols)) set(key, (x) => { x[key] = v; });
    else toast('Some buttons would fall off. Move or delete them first.', 'error');
  };
  const move = (d) => edit(null, () => { const [x] = profile().pages.splice(i, 1); profile().pages.splice(i + d, 0, x); }, true);
  return [
    textRow('Name', pg.name, (v) => set('name', (x) => { x.name = v; }), { k: 'pname' }),
    h('div.two', {}, numberRow('Rows', pg.rows, grid('rows'), { k: 'rows', min: 1, max: MAX_GRID }), numberRow('Columns', pg.cols, grid('cols'), { k: 'cols', min: 1, max: MAX_GRID })),
    switchRow('Folder page', pg.folder, (v) => {
      if (v && p.pages.filter((x) => !x.folder).length === 1) { toast('A profile needs at least one page that isn’t a folder.', 'error'); renderPanel(); return; }
      set(null, (x) => { x.folder = v; }, true);
    }, { hint: 'Hidden from swiping. A button with the action “Open a folder page” opens it.' }),
    h('div.inline', {}, button('Move left', () => move(-1), '', { disabled: i === 0 }), button('Move right', () => move(1), '', { disabled: i === p.pages.length - 1 })),
    h('div.inline', {}, button('Delete page', async () => {
      if (p.pages.filter((x) => !x.folder && x !== pg).length === 0) { toast('A profile needs at least one page that isn’t a folder.', 'error'); return; }
      if (pg.tiles.length && !(await confirmBox(`Delete “${nameOf(pg)}”?`, `Its ${pg.tiles.length} buttons go with it. Undo brings it back until you close this window.`, 'Delete page', true))) return;
      edit(null, () => profile().pages.splice(i, 1));
      openPage(profile().pages[Math.max(0, i - 1)].id);
    }, 'danger')),
    h('h3', {}, 'Keyboard'),
    h('p.hint', {}, 'Arrows move the selected button, Shift+arrows resize it. Ctrl+C, Ctrl+V and Ctrl+D copy, paste and duplicate. Delete removes it.'),
  ];
}

function profileTab() {
  const p = profile();
  const cfg = S.doc.cfg;
  return [
    textRow('Name', p.name, (v) => edit(`${p.id}:name`, () => { profile().name = v; }), { k: 'prname' }),
    switchRow('Use when nothing else fits', cfg.activeProfile === p.id, (v) => { if (v) edit(null, (c) => { c.activeProfile = p.id; }, true); else renderPanel(); }, { hint: 'One profile is always the default.' }),
    areaRow('Switch to it when one of these apps is in front', (p.apps ?? []).join('\n'), (s) => edit(`${p.id}:apps`, () => {
      profile().apps = s.split(/[\n,]/).map((x) => x.trim().toLowerCase()).filter(Boolean);
    }), { k: 'apps', rows: 3, hint: 'One per line, such as obs64.exe or code.exe. Task Manager > Details shows the names.' }),
    S.app?.foreground && h('p.hint', {}, `In front just now: ${S.app.foreground}`),
    h('div.inline', {}, button('Duplicate profile', () => {
      const copy = copyProfile(p, cfg, `${nameOf(p)} copy`);
      edit(null, (c) => c.profiles.push(copy));
      openProfile(copy.id);
    }), button('Delete profile', async () => {
      if (!(await confirmBox(`Delete “${nameOf(p)}”?`, `All ${p.pages.length} pages go with it. Undo brings it back until you close this window.`, 'Delete profile', true))) return;
      edit(null, (c) => {
        c.profiles = c.profiles.filter((x) => x.id !== p.id);
        if (c.activeProfile === p.id) c.activeProfile = c.profiles[0].id;
      });
      openProfile(S.doc.cfg.activeProfile);
    }, 'danger', { disabled: cfg.profiles.length === 1 })),
  ];
}

function styleTab() {
  const d = S.doc.cfg.deck;
  const set = (key) => (v) => edit(`deck:${key}`, (c) => { c.deck[key] = v; });
  const pct = (v) => `${Math.round(v * 100)}%`;
  const dp = (v) => `${v} dp`;
  const custom = (key, label) => colorRow(label, d.theme.custom[key], themeColors(d.theme)[key], (v) => edit(`theme:${key}`, (c) => { c.deck.theme.custom[key] = v; }), { required: true });
  return [
    selectRow('Theme', d.theme.mode, [['amoled', 'Black (best for OLED)'], ['dark', 'Dark'], ['light', 'Light'], ['dynamic', 'Phone wallpaper (Android 12+)'], ['custom', 'My own colours']],
      (v) => edit(null, (c) => { c.deck.theme.mode = v; }, true), { k: 'theme' }),
    d.theme.mode === 'dynamic' && h('p.hint', {}, 'The phone picks the colours, so this preview shows the dark theme.'),
    d.theme.mode === 'custom' && [custom('background', 'Page'), custom('tile', 'Buttons'), custom('text', 'Text'), custom('accent', 'Accent')],
    h('h3', {}, 'Sizes'),
    sliderRow('Icon size', d.iconScale, 0.05, 0.9, 0.01, pct, set('iconScale'), { k: 's1' }),
    sliderRow('Label size', d.labelScale, 0.04, 0.4, 0.01, pct, set('labelScale'), { k: 's2' }),
    sliderRow('Corner radius', d.tileRadius, 0, 64, 1, dp, set('tileRadius'), { k: 's3' }),
    sliderRow('Space between buttons', d.tileSpacing, 0, 48, 1, dp, set('tileSpacing'), { k: 's4' }),
    sliderRow('Space around the page', d.pagePadding, 0, 64, 1, dp, set('pagePadding'), { k: 's5' }),
    selectRow('Button shape', String([0, 1, 1.5, 0.75].includes(d.tileAspect) ? d.tileAspect : 'other'), [['0', 'Fill the screen'], ['1', 'Square'], ['1.5', 'Wide (3:2)'], ['0.75', 'Tall (3:4)'],
      ...([0, 1, 1.5, 0.75].includes(d.tileAspect) ? [] : [['other', `Set on the phone (${d.tileAspect})`]])],
    (v) => { if (v !== 'other') set('tileAspect')(Number(v)); }, { k: 'aspect' }),
    switchRow('Show labels', d.showLabels, set('showLabels')),
    h('h3', {}, 'Touch'),
    switchRow('Vibrate on press', d.haptics, set('haptics')),
    switchRow('Click sound', d.clickSound, set('clickSound')),
    switchRow('React on touch, not on release', d.fireOnDown, set('fireOnDown'), { hint: 'Faster, but swiping can press a button by accident.' }),
    switchRow('Keep the phone’s screen on', d.keepScreenOn, set('keepScreenOn')),
  ];
}

function renderPanel() {
  if (!el) return;
  const t = tile();
  if (!t) {
    fill(el.panel, tabs([['page', 'Page'], ['profile', 'Profile'], ['style', 'Style']], S.pageTab, (v) => { S.pageTab = v; renderPanel(); }, 'Settings for'),
      h('div.body', {}, { page: pageTab, profile: profileTab, style: styleTab }[S.pageTab]()));
    return;
  }
  fill(el.panel,
    h('div.tile-tools', {}, h('b.grow.clip', {}, t.label || t.widget?.metric || 'Button'),
      iconButton('copy', 'Duplicate (Ctrl+D)', () => paste(t)), iconButton('delete', 'Delete (Del)', removeTile),
      button('✕', () => select(null), 'icon', { title: 'Close (Esc)', 'aria-label': 'Close' })),
    tabs([['look', 'Look'], ['action', 'Action'], ['live', 'Live data']], S.tab, (v) => { S.tab = v; renderPanel(); if (v === 'live') pollVitals().catch(() => {}); }, 'Button settings'),
    h('div.body', {}, { look: lookTab, action: actionTab, live: liveTab }[S.tab](t)));
}

function renderTools() {
  if (!el) return;
  fill(el.tools,
    tabs([['land', 'Landscape'], ['port', 'Portrait']], S.portrait ? 'port' : 'land', (v) => { S.portrait = v === 'port'; renderTools(); renderStage(); }, 'Phone orientation'),
    h('label.check', {}, h('input', { type: 'checkbox', checked: S.showOn, 'data-k': 'on', onchange: (e) => { S.showOn = e.target.checked; drawTiles(); } }), 'Show toggles as on'),
    S.clip && button('Paste button', () => paste()));
}

function renderAll() {
  renderBar();
  renderBanner();
  renderTools();
  renderStage();
  renderPanel();
}

// ---- page life cycle ----------------------------------------------------------------------
let observer = null;
export async function open(main, app) {
  S.app = app;
  if (!S.doc || (!S.doc.dirty && S.doc.revision !== app.revision)) await load();
  el = { bar: h('header.bar'), banner: h('div'), stage: h('div.stage'), tools: h('div.tools'), panel: h('aside.panel', { 'aria-label': 'Inspector' }) };
  main.replaceChildren(h('div.deck', {}, h('div.canvas', {}, el.bar, el.banner, el.stage, el.tools), el.panel));
  renderAll();
  observer = new ResizeObserver(() => renderStage());
  observer.observe(el.stage);
  pollVitals().catch(() => {});
}
export function close() {
  observer?.disconnect();
  el = null;
}

addEventListener('keydown', onKey);
addEventListener('beforeunload', (e) => { if (isDirty()) e.preventDefault(); });
