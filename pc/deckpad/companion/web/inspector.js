// The panel next to the preview: the selected button, or the page, the profile and the style of the deck.
import { actionForm, actionLabel, keysField } from './actions.js';
import { cleanLook } from './clean.js';
import { S, edit, editTile, live, nameOf, offerUndo, openPage, openProfile, page, paste, pollVitals, profile, removeTile, select, setTiles, tile } from './deck.js';
import { drawFace, drawIcon, faceContext } from './face.js';
import { ACCENTS, STYLES, css, hardToRead, hex, luminance, themeColors } from './look.js';
import { MAX_GRID, actionTypes, copyProfile, cssColor, gridFits, resize, thresholds } from './model.js';
import { pickLive } from './picker.js';
import { api, button, chips, confirmBox, dialog, fill, glyph, guarded, h, iconButton, numberRow, pack, pickFile as upload, row, searchBox, selectRow,
  sliderRow, switchRow, tabs, textRow, toast } from './ui.js';

const theme = () => Object.fromEntries(Object.entries(themeColors(S.doc.cfg.deck.theme)).map(([k, v]) => [k, hex(v)]));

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
      searchBox('Search icons', '', draw, { autofocus: true }),
      grid,
      h('form.inline', { onsubmit: (e) => { e.preventDefault(); if (own.value.trim()) close(own.value.trim()); } }, own, h('button', { type: 'submit' }, 'Use this text')),
      h('div.actions', {}, button('Cancel', () => close()), button('Use a picture…', guarded(async () => {
        const file = await upload('image/*');
        if (!file) return;
        if (file.size > 4 * 1024 * 1024) throw new Error('That picture is larger than 4 MB.');
        close((await api('POST', 'icons', file)).icon);
      }), 'primary'))];
  }, 'wide');
}

function lookTab(t) {
  const deck = S.doc.cfg.deck;
  const colors = theme();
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
    hardToRead(t, deck) && (t.label || t.icon) && h('p.warn.note', { role: 'status' }, glyph('warning', 16), 'This text is hard to read on its background. Choose a lighter or darker colour.'),
    !t.widget && switchRow('Own icon size', t.iconScale != null, (on) => editTile(null, (x) => { if (on) x.iconScale = deck.iconScale; else delete x.iconScale; }, true)),
    !t.widget && t.iconScale != null && sliderRow('Icon size', t.iconScale, 0.1, 0.9, 0.01, (v) => `${Math.round(v * 100)}%`, set('iconScale'), { k: 'iconScale' }),
    h('h3', {}, 'Colours'),
    colorRow('Background', t.bg, colors.tile, set('bg')),
    colorRow('Text and icon', t.fg, colors.text, set('fg')),
    h('details', { open: !!(t.bg2 || t.borderWidth || t.pressedBg || t.style || t.radius >= 0) }, h('summary', {}, 'More: style, corners, gradient, border'),
      selectRow('Style', t.style ?? '', [['', 'Same as the deck'], ...STYLES], set('style'), { k: 'tstyle' }),
      switchRow('Own corner radius', t.radius >= 0, (on) => editTile(null, (x) => { if (on) x.radius = deck.tileRadius; else delete x.radius; }, true), { k: 'ownr' }),
      t.radius >= 0 && sliderRow('Corner radius', t.radius, 0, 64, 1, (v) => `${v} dp`, set('radius'), { k: 'tradius' }),
      colorRow('Fade to (gradient)', t.bg2, cssColor(t.bg) ?? colors.tile, set('bg2')),
      sliderRow('Border', t.borderWidth ?? 0, 0, 8, 1, (v) => (v ? `${v} dp` : 'None'), set('borderWidth'), { k: 'borderWidth' }),
      colorRow('Border colour', t.border, colors.accent, set('border')),
      colorRow('While pressed', t.pressedBg, colors.tile, set('pressedBg'))),
    t.action?.type === 'toggle' && [
      h('h3', {}, 'While it is on'),
      h('p.hint', {}, 'Without a colour of its own, the button lights up in the accent colour.'),
      textRow('Label', t.onLabel, set('onLabel'), { k: 'onLabel' }), iconRow('Icon', 'onIcon'), colorRow('Background while on', t.onBg, colors.accent, set('onBg'))],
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

export const targets = () => ({
  folders: profile().pages.filter((x) => x.folder).map((x) => [x.id, nameOf(x)]),
  profiles: S.doc.cfg.profiles.map((x) => [x.id, nameOf(x)]),
});

function actionTab(t) {
  const key = S.trigger;
  const ctx = {
    ...targets(), plugins: S.app?.plugins ?? [],
    // A button that still has the name and icon of its old action gets those of the new one.
    onPicked: (got) => editTile(null, (x) => {
      const auto = key === 'action' && (!x.label || x.label === x[key]?.name || ['New button', 'App', 'Website', 'File or folder'].includes(x.label));
      x[key] = got.action;
      if (auto && got.label) { x.label = got.label.slice(0, 40); if (got.icon) x.icon = got.icon; }
    }, true),
  };
  const a = t[key];
  return [
    tabs([['action', 'Tap'], ['holdAction', 'Long press'], ['doubleAction', 'Double tap']].map(([k, n]) => [k, t[k] ? `${n} •` : n]), key,
      (v) => { S.trigger = v; renderPanel(); }, 'Gesture'),
    key === 'doubleAction' && a && h('p.hint', {}, 'With a double tap set, a single tap waits about 0.3 seconds to see whether a second one follows.'),
    actionForm(a ?? null, (next, structural) => editTile(key, (x) => { if (next) x[key] = next; else delete x[key]; }, structural), ctx),
    key === 'action' && a && switchRow('Ask before running', t.confirm, (v) => editTile(null, (x) => { x.confirm = v; }), { hint: 'The phone shows “Are you sure?” first.' }),
    key === 'action' && a && !['folder', 'back', 'profile'].includes(a.type) && [
      keysField({ label: 'Keyboard shortcut on this PC', key: 'pcHotkey', hint: 'Optional. Runs this button from any program, such as ctrl+alt+f1.' },
        t.pcHotkey, (keys) => editTile('pcHotkey', (x) => { if (keys.length) x.pcHotkey = keys; else delete x.pcHotkey; }), true),
      S.app?.hotkeyErrors?.[t.id] && h('p.error', { role: 'alert' }, `This shortcut doesn’t work: ${S.app.hotkeyErrors[t.id]}.`)],
    a && !['folder', 'back', 'profile'].includes(a.type) && h('div.test', {}, button([glyph('play_arrow', 18), 'Test on this PC'], guarded(() => test(t, tile()[key])), 'wide')),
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
    colorRow('Normal colour', w.color, theme().accent, set('color')),
  ];
}

// ---- the page, the profile and the style --------------------------------------------------------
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

/** The PC apps that bring a profile up while they are in front. Used here and on the Profiles page. */
export function appsField(p, change) {
  const list = p.apps ?? [];
  const add = (name) => {
    const clean = name.trim().toLowerCase();
    if (clean && !list.includes(clean)) change([...list, clean]);
  };
  const typed = h('input', { type: 'text', placeholder: 'obs64.exe', 'aria-label': 'Name of the program', spellcheck: 'false', autocomplete: 'off' });
  return h('div.row', {}, h('span.field-label', {}, 'Show it while one of these apps is in front'),
    list.map((a) => h('div.chosen.slim', {}, h('span.grow.clip', {}, a), iconButton('close', `Remove ${a}`, () => change(list.filter((x) => x !== a))))),
    h('div.inline', {}, button('Add an open app…', guarded(async () => { const w = await pickLive('windows'); if (w) add(w.app); }))),
    h('form.with-button', { onsubmit: (e) => { e.preventDefault(); add(typed.value); } }, typed, h('button', { type: 'submit' }, 'Add')),
    h('p.hint', {}, 'Afterwards the phone goes back to the profile it showed before.'));
}

export async function deleteProfile(p) {
  if (!(await confirmBox(`Delete “${nameOf(p)}”?`, `All ${p.pages.length} pages go with it. Undo in the layout editor brings it back until you close this window.`, 'Delete profile', true))) return;
  edit(null, (c) => {
    c.profiles = c.profiles.filter((x) => x.id !== p.id);
    if (c.activeProfile === p.id) c.activeProfile = c.profiles[0].id;
  });
  if (S.profileId === p.id) openProfile(S.doc.cfg.activeProfile);
}
export function duplicateProfile(p) {
  const copy = copyProfile(p, S.doc.cfg, `${nameOf(p)} copy`);
  edit(null, (c) => c.profiles.push(copy));
  return copy;
}

function profileTab() {
  const p = profile();
  const cfg = S.doc.cfg;
  return [
    textRow('Name', p.name, (v) => edit(`${p.id}:name`, () => { profile().name = v; }), { k: 'prname' }),
    switchRow('Use when nothing else fits', cfg.activeProfile === p.id, (v) => { if (v) edit(null, (c) => { c.activeProfile = p.id; }, true); else renderPanel(); }, { hint: 'One profile is always the default.' }),
    appsField(p, (apps) => edit(null, () => { profile().apps = apps; }, true)),
    h('div.inline', {}, button('Duplicate profile', () => openProfile(duplicateProfile(p).id)),
      button('Delete profile', () => deleteProfile(p), 'danger', { disabled: cfg.profiles.length === 1 })),
  ];
}

const swatches = (options, current, onPick, label) => h('div.swatches', { role: 'group', 'aria-label': label }, options.map(([v, name, color]) =>
  h('button.swatch-dot', { type: 'button', title: name, 'aria-label': name, 'aria-pressed': String(v === current), 'data-k': `${label}-${v}`,
    style: { background: color }, onclick: () => onPick(v) }, v === current && glyph('check', 18))));

/** One sample button in each style, in the deck's own colours. */
function stylePicker(d, onPick) {
  const none = { values: {}, metas: new Map(), history: () => [] };
  return h('div.styles', { role: 'group', 'aria-label': 'Button style' }, STYLES.map(([v, name]) => {
    const face = h('span.face');
    drawFace(face, { label: '', icon: 'mi:star' }, faceContext({ ...d, tileStyle: v, tileRadius: 10 }), 52, 40, 1, none);
    return h('button.style', { type: 'button', 'aria-pressed': String(v === d.tileStyle), 'data-k': `style-${v}`, onclick: () => onPick(v) },
      h('span.sample', { style: { background: css(themeColors(d.theme).background) } }, face), name);
  }));
}

function styleTab() {
  const d = S.doc.cfg.deck;
  const back = { type: 'theme', color: '', color2: '', image: '', dim: 0.35, ...d.backdrop };
  const set = (key) => (v) => edit(`deck:${key}`, (c) => { c.deck[key] = v; });
  const setBack = (key, structural) => (v) => edit(structural ? null : `back:${key}`, (c) => { c.deck.backdrop = { ...back, ...c.deck.backdrop, [key]: v }; }, structural);
  const pct = (v) => `${Math.round(v * 100)}%`;
  const dp = (v) => `${v} dp`;
  const colors = theme();
  const light = luminance(themeColors(d.theme).background) > 0.5;
  const own = (key, label) => colorRow(label, d.theme.custom[key], colors[key], (v) => edit(`theme:${key}`, (c) => { c.deck.theme.custom[key] = v; }), { required: true });
  return [
    h('div.clean', {}, h('b', {}, 'Clean look'),
      h('p.hint', {}, 'Dark buttons with white icons, and the accent colour on what is switched on. For every profile. Names, actions and app icons stay.'),
      button('Use the clean look', useCleanLook, 'primary', { 'data-k': 'clean' })),
    h('p.hint', {}, 'For the whole deck, on every page. This window takes the same colours.'),
    h('h3', {}, 'Theme'),
    chips([['dark', 'Dark'], ['amoled', 'Black'], ['light', 'Light'], ['dynamic', 'Wallpaper'], ['custom', 'My own']], d.theme.mode,
      (v) => edit(null, (c) => { c.deck.theme.mode = v; }, true), 'Theme'),
    d.theme.mode === 'dynamic' && h('p.hint', {}, 'The phone takes the colours from its wallpaper (Android 12 or newer). This preview shows the dark theme.'),
    d.theme.mode === 'custom' && [own('background', 'Page'), own('tile', 'Buttons'), own('text', 'Text'), own('accent', 'Accent')],
    h('span.field-label', {}, 'Accent'),
    h('div.inline', {}, swatches(ACCENTS.map(([id, name, onDark, onLight]) => [id, name, light ? onLight : onDark]), d.theme.accent ?? '',
      (v) => edit(null, (c) => { c.deck.theme.accent = v; }, true), 'Accent'),
    button('Standard', () => edit(null, (c) => { c.deck.theme.accent = ''; }, true), 'quiet', { disabled: !d.theme.accent })),
    h('h3', {}, 'Buttons'),
    stylePicker(d, (v) => edit(null, (c) => { c.deck.tileStyle = v; }, true)),
    switchRow('Glow around buttons that are on', d.glow, set('glow')),
    switchRow('Wave while pressing', d.ripple, set('ripple')),
    h('h3', {}, 'Background'),
    chips([['theme', 'Theme'], ['solid', 'Colour'], ['gradient', 'Gradient'], ['animated', 'Moving'], ['image', 'Picture']], back.type, (v) => {
      if (v === 'image' && !back.image) choosePicture(); else setBack('type', true)(v);
    }, 'Background'),
    back.type === 'animated' && h('p.hint', {}, 'It moves slowly on the phone. Here it stands still.'),
    ['solid', 'gradient', 'animated'].includes(back.type) && colorRow('Colour', back.color, colors.background, setBack('color')),
    ['gradient', 'animated'].includes(back.type) && colorRow('Second colour', back.color2, colors.background, setBack('color2')),
    back.type === 'image' && [button('Choose another picture…', choosePicture), sliderRow('Darken', back.dim, 0, 0.9, 0.05, pct, setBack('dim'), { k: 'dim' })],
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

function useCleanLook() {
  const before = S.doc.past.length;
  edit(null, cleanLook, true);
  if (S.doc.past.length === before) toast('Your deck already has the clean look.');
  else offerUndo('Your deck has the clean look now.');
}

const choosePicture = guarded(async () => {
  const file = await upload('image/*');
  if (!file) return;
  if (file.size > 4 * 1024 * 1024) throw new Error('That picture is larger than 4 MB.');
  const { icon } = await api('POST', 'icons?kind=background', file);
  edit(null, (c) => { c.deck.backdrop = { dim: 0.35, ...c.deck.backdrop, type: 'image', image: icon }; }, true);
});

// ---- putting the panel together -----------------------------------------------------------------
export function renderPanel() {
  const { el } = S;
  if (!el || S.mode !== 'layout') return;
  const t = tile();
  const turn = (name) => (v) => { S[name] = v; renderPanel(); el.panel.scrollTop = 0; if (v === 'live') pollVitals().catch(() => {}); };
  if (!t) {
    fill(el.panel, tabs([['page', 'Page'], ['profile', 'Profile'], ['style', 'Style']], S.pageTab, turn('pageTab'), 'Settings for'),
      h('div.body', {}, { page: pageTab, profile: profileTab, style: styleTab }[S.pageTab]()));
    return;
  }
  const does = t.action ? actionLabel(t.action.type, S.app?.plugins) : t.widget ? 'Live value' : 'Does nothing yet';
  fill(el.panel,
    h('div.tile-tools', {}, h('div.grow', {}, h('h2.clip', {}, t.label || t.widget?.metric || 'Button'), h('p.hint.clip', {}, does)),
      iconButton('copy', 'Duplicate (Ctrl+D)', () => paste(t)), iconButton('delete', 'Delete (Del)', removeTile),
      iconButton('close', 'Close (Esc)', () => select(null))),
    tabs([['action', 'Action'], ['look', 'Look'], ['live', 'Live value']], S.tab, turn('tab'), 'Button settings'),
    h('div.body', {}, { look: lookTab, action: actionTab, live: liveTab }[S.tab](t)));
}
