// Small helpers: talking to the PC app, building DOM, form controls, dialogs.
import { leave } from './motion.js';

// ---- API ----------------------------------------------------------------------------------
// The tray opens the window with the key in the #fragment. It is kept for reloads of this window
// only, and removed from the address.
const start = new URLSearchParams(location.hash.slice(1));
const fromUrl = start.get('key');
/** The tray's "Pair a new phone" opens the window straight on the pairing card. */
export const startPairing = start.get('pair') === '1';
/** The page to open first: what the tray asked for, or the last one when this window is reloaded. */
export const startPage = start.get('page') ?? sessionStorage.getItem('page');
if (fromUrl) {
  sessionStorage.setItem('key', fromUrl);
  history.replaceState(null, '', location.pathname);
}

export class ApiError extends Error {
  constructor(message, status, code) { super(message); this.status = status; this.code = code; }
}

/** data: undefined = no body, a Blob/ArrayBuffer is sent as it is, anything else as JSON. */
export async function api(method, path, data, as = 'json') {
  const raw = data instanceof Blob || data instanceof ArrayBuffer;
  let r;
  try {
    r = await fetch(`/api/${path}`, {
      method, headers: { 'X-DeckPad-Key': sessionStorage.getItem('key') ?? '' },
      body: data === undefined ? undefined : raw ? data : JSON.stringify(data),
    });
  } catch {
    throw new ApiError('DeckPad Pro is not running', 0);
  }
  if (!r.ok) {
    const e = await r.json().catch(() => ({}));
    throw new ApiError(e.error ?? `Error ${r.status}`, r.status, e.code);
  }
  return as === 'blob' ? r.blob() : r.json();
}

// ---- DOM ----------------------------------------------------------------------------------
const SVG = 'http://www.w3.org/2000/svg';
const SVG_TAGS = new Set(['svg', 'path', 'circle', 'linearGradient', 'stop', 'defs']);

/** h('button.primary', { onclick }, 'Save') */
export function h(spec, props = {}, ...kids) {
  const [tag, ...classes] = spec.split('.');
  const el = SVG_TAGS.has(tag) ? document.createElementNS(SVG, tag) : document.createElement(tag || 'div');
  if (classes.length) el.setAttribute('class', classes.join(' '));
  for (const [k, v] of Object.entries(props ?? {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'style') Object.assign(el.style, v);
    else if (k === 'value' || k === 'checked' || k === 'disabled') el[k] = v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  el.append(...kids.flat(9).filter((x) => x != null && x !== false));
  return el;
}

/** Replaces an element's content, keeping scroll position and focus (found again by data-k). */
export function fill(el, ...kids) {
  const key = el.contains(document.activeElement) ? document.activeElement.dataset.k : null;
  const same = () => [...el.querySelectorAll(`[data-k="${CSS.escape(key)}"]`)];
  const index = key ? same().indexOf(document.activeElement) : -1;
  const top = el.scrollTop;
  el.replaceChildren(...kids.flat(9).filter((x) => x != null && x !== false));
  el.scrollTop = top;
  if (key) same()[index]?.focus({ preventScroll: true });
}

export const pack = { icons: {}, emoji: [] };
export async function loadIcons() { Object.assign(pack, await (await fetch('icons.json')).json()); }

// Material icons this window needs besides the ones for buttons (Apache License 2.0, like icons.json).
const OWN = {
  close: 'M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  check: 'M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z',
  more: 'M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z',
  right: 'M10 6 8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z',
  up: 'M7.41 15.41 12 10.83l4.59 4.58L18 14l-6-6-6 6z',
  down: 'M7.41 8.59 12 13.17l4.59-4.58L18 10l-6 6-6-6z',
  phone: 'M17 1.01 7 1c-1.1 0-2 .9-2 2v18c0 1.1.9 2 2 2h10c1.1 0 2-.9 2-2V3c0-1.1-.9-1.99-2-1.99zM17 19H7V5h10v14z',
  layers: 'M11.99 18.54 4.62 12.81 3 14.07l9 7 9-7-1.63-1.27-7.38 5.74zM12 16l7.36-5.73L21 9l-9-7-9 7 1.63 1.27L12 16z',
  plugin: 'M20.5 11H19V7c0-1.1-.9-2-2-2h-4V3.5C13 2.12 11.88 1 10.5 1S8 2.12 8 3.5V5H4c-1.1 0-1.99.9-1.99 2v3.8H3.5c1.49 0 2.7 1.21 2.7 2.7s-1.21 2.7-2.7 2.7H2V20c0 1.1.9 2 2 2h3.8v-1.5c0-1.49 1.21-2.7 2.7-2.7 1.49 0 2.7 1.21 2.7 2.7V22H17c1.1 0 2-.9 2-2v-4h1.5c1.38 0 2.5-1.12 2.5-2.5S21.88 11 20.5 11z',
  warning: 'M1 21h22L12 2 1 21zm12-3h-2v-2h2v2zm0-4h-2v-4h2v4z',
};
export const glyph = (name, size = 18) =>
  h('svg.glyph', { viewBox: '0 0 24 24', width: size, height: size, 'aria-hidden': 'true' }, h('path', { d: OWN[name] ?? pack.icons[name] ?? '' }));

// Uploaded images need the key, so they are fetched once and shown from memory.
const images = new Map();
export function imageUrl(name) {
  if (!images.has(name)) {
    images.set(name, api('GET', `icons/${encodeURIComponent(name)}`, undefined, 'blob').then(URL.createObjectURL));
    images.get(name).catch(() => images.delete(name));
  }
  return images.get(name);
}

/** act: { label, run } adds a button, such as Undo. */
export function toast(text, kind = '', act = null) {
  const el = h(`div.toast${kind ? `.${kind}` : ''}`, {}, h('span', {}, text),
    act && h('button', { type: 'button', onclick: () => { leave(el); act.run(); } }, act.label));
  const box = document.getElementById('toasts');
  box.append(el);
  while (box.children.length > 3) box.firstChild.remove();
  setTimeout(() => leave(el), kind === 'error' || act ? 7000 : 3500);
  return el;
}

/** Runs an async handler and shows its error instead of losing it. */
export const guarded = (fn) => async (...args) => {
  try { return await fn(...args); } catch (e) { toast(e.message, 'error'); return undefined; }
};

// ---- form controls ------------------------------------------------------------------------
let serial = 0;

/** A labelled control. `make` gets the id to put on the input. */
export function row(label, make, hint) {
  const id = `f${++serial}`;
  return h('div.row', {}, h('label', { for: id }, label), make(id), hint && h('p.hint', {}, hint));
}

export const textRow = (label, value, onInput, { hint, k, placeholder, type = 'text' } = {}) =>
  row(label, (id) => h('input', { id, type, value: value ?? '', placeholder, 'data-k': k, spellcheck: 'false',
    autocomplete: 'off', oninput: (e) => onInput(e.target.value) }), hint);

export const areaRow = (label, value, onInput, { hint, k, rows = 4, mono } = {}) =>
  row(label, (id) => h(`textarea${mono ? '.mono' : ''}`, { id, rows, value: value ?? '', 'data-k': k, spellcheck: 'false',
    oninput: (e) => onInput(e.target.value) }), hint);

/** Number box. Calls back with a valid number only (or null when `empty` is allowed). */
export const numberRow = (label, value, onInput, { hint, k, min, max, step = 1, empty, placeholder } = {}) =>
  row(label, (id) => h('input', { id, type: 'number', value: value ?? '', min, max, step, placeholder, 'data-k': k,
    oninput: (e) => {
      const s = e.target.value.trim();
      const n = Number(s);
      const ok = s === '' ? !!empty && !e.target.validity.badInput
        : Number.isFinite(n) && (min == null || n >= min) && (max == null || n <= max) && (step !== 1 || Number.isInteger(n));
      e.target.classList.toggle('bad', !ok);
      if (ok) onInput(s === '' ? null : n);
    } }), hint);

export const sliderRow = (label, value, min, max, step, show, onInput, { k } = {}) =>
  row(label, (id) => {
    const out = h('output', { for: id }, show(value));
    return h('div.slider', {}, h('input', { id, type: 'range', min, max, step, value, 'data-k': k,
      oninput: (e) => { const v = Number(e.target.value); out.textContent = show(v); onInput(v); } }), out);
  });

export const selectRow = (label, value, options, onChange, { hint, k } = {}) =>
  row(label, (id) => {
    const known = options.some((o) => o[0] === value);
    const el = h('select', { id, 'data-k': k, onchange: (e) => onChange(e.target.value) },
      !known && h('option', { value: value ?? '' }, value ? `${value} (missing)` : 'Choose…'),
      options.map(([v, text]) => h('option', { value: v }, text)));
    el.value = value ?? '';
    return el;
  }, hint);

export const switchRow = (label, value, onChange, { hint, k } = {}) => {
  const id = `f${++serial}`;
  return h('div.row.switch', {}, h('label', { for: id }, label),
    h('input.toggle', { id, type: 'checkbox', role: 'switch', checked: !!value, 'data-k': k, onchange: (e) => onChange(e.target.checked) }),
    hint && h('p.hint', {}, hint));
};

export function tabs(options, current, onPick, label) {
  return h('div.seg', { role: 'group', 'aria-label': label }, options.map(([v, text]) =>
    h('button', { type: 'button', 'aria-pressed': String(v === current), 'data-k': `seg-${v}`, onclick: () => onPick(v) }, text)));
}

export const button = (text, onclick, cls = '', props = {}) =>
  h(`button${cls ? `.${cls}` : ''}`, { type: 'button', onclick, ...props }, text);

export const iconButton = (name, title, onclick, props = {}) =>
  h('button.icon', { type: 'button', title, 'aria-label': title, onclick, ...props }, glyph(name));

// ---- dialogs ------------------------------------------------------------------------------
/** build(close) returns the dialog's content. Resolves with what close(value) was given. */
export function dialog(title, build, cls = '') {
  return new Promise((resolve) => {
    let result;
    const d = h(`dialog${cls ? `.${cls}` : ''}`, { 'aria-label': title, onclose: () => {
      d.inert = true;
      setTimeout(() => d.remove(), 200);     // style.css fades it out meanwhile
      resolve(result);
    } });
    const close = (v) => { result = v; d.close(); };
    d.append(h('header.dialog-head', {}, h('h2', {}, title), iconButton('close', 'Close', () => close(result))), ...[build(close)].flat(9).filter((x) => x != null && x !== false && x !== ""));
    document.body.append(d);
    d.showModal();
  });
}

export const confirmBox = (title, text, ok, danger = false) => dialog(title, (close) => [
  h('p', {}, text),
  h('div.actions', {}, button('Cancel', () => close(false)),
    button(ok, () => close(true), danger ? 'danger' : 'primary', { autofocus: true }))]);

export function pickFile(accept) {
  return new Promise((resolve) => {
    const i = h('input', { type: 'file', accept, onchange: () => resolve(i.files[0] ?? null), oncancel: () => resolve(null) });
    i.click();
  });
}

export function download(blob, name) {
  const a = h('a', { href: URL.createObjectURL(blob), download: name });
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 10000);
}

// ---- menus, chips, empty pages --------------------------------------------------------------
/** A popup list next to `anchor`. items: [text, run, { danger, disabled, checked }] or null for a line. */
export function menu(anchor, items) {
  document.querySelector('.menu')?.remove();
  const close = (focus) => {
    leave(box, { opacity: 0 });
    removeEventListener('pointerdown', outside, true);
    if (focus) anchor.focus();
  };
  const outside = (e) => { if (!box.contains(e.target)) close(false); };
  const box = h('div.menu', { role: 'menu', onkeydown: (e) => {
    const list = [...box.querySelectorAll('button:not(:disabled)')];
    const at = list.indexOf(document.activeElement);
    if (e.key === 'Escape' || e.key === 'Tab') { e.preventDefault(); e.stopPropagation(); close(true); }
    if (e.key === 'ArrowDown') { e.preventDefault(); list[(at + 1) % list.length]?.focus(); }
    if (e.key === 'ArrowUp') { e.preventDefault(); list.at(at - 1)?.focus(); }
  } }, items.map((item) => (item ? h(`button${item[2]?.danger ? '.danger' : ''}`, { type: 'button', role: 'menuitem', disabled: !!item[2]?.disabled,
    onclick: () => { close(true); item[1](); } }, h('span.grow', {}, item[0]), item[2]?.checked && glyph('check', 16)) : h('hr'))));
  (anchor.closest('dialog') ?? document.body).append(box);
  const a = anchor.getBoundingClientRect();
  const b = box.getBoundingClientRect();
  box.style.left = `${Math.max(8, Math.min(a.right - b.width, innerWidth - b.width - 8))}px`;
  box.style.top = `${a.bottom + b.height + 12 > innerHeight ? Math.max(8, a.top - b.height - 4) : a.bottom + 4}px`;
  addEventListener('pointerdown', outside, true);
  box.querySelector('button:not(:disabled)')?.focus();
}

export const chips = (options, current, onPick, label) =>
  h('div.chips', { role: 'group', 'aria-label': label }, options.map(([v, text]) =>
    h('button.chip', { type: 'button', 'aria-pressed': String(v === current), 'data-k': `chip-${v}`, onclick: () => onPick(v) }, text)));

export const searchBox = (label, value, onInput, props = {}) =>
  h('label.search', {}, glyph('search', 18), h('input', { type: 'search', placeholder: label, 'aria-label': label, value, spellcheck: 'false',
    autocomplete: 'off', oninput: (e) => onInput(e.target.value), ...props }));

export const emptyState = (icon, title, text, ...actions) =>
  h('div.nothing', {}, h('span.badge', {}, glyph(icon, 32)), h('h2', {}, title), h('p', {}, text), actions.length > 0 && h('div.inline', {}, actions));

export const skeleton = (n = 6, label = 'Loading') =>
  h('div.skeleton', { role: 'status', 'aria-label': label }, Array.from({ length: n }, () => h('div')));

/** The row that shows what was picked. */
export const chosenRow = (icon, title, detail, text, onclick, k) =>
  h('div.chosen', {}, icon, h('div.grow', {}, h('b.clip', { title }, title), detail && h('p.hint.clip', { title: detail }, detail)),
    button(text, onclick, '', { 'data-k': k }));

export function setTheme({ palette, accent, onAccent }) {
  const root = document.documentElement;
  if (root.dataset.theme !== palette) root.dataset.theme = palette;
  root.style.setProperty('--accent', accent);
  root.style.setProperty('--on-accent', onAccent);
}
