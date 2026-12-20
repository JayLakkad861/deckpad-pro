// Draws tiles the way the phone does (TileView.kt, VitalWidget.kt, DeckScreen.kt). Sizes are in the
// phone's dp, multiplied by `px` (screen pixels per dp in the preview).
import { backdropCss, behind, css, inkFor, inkOn, parse, themeColors, tileLook, withAlpha } from './look.js';
import { cssColor, format, level, scaleMax } from './model.js';
import { play } from './motion.js';
import { glyph, h, imageUrl, pack } from './ui.js';

export function drawIcon(icon, size, color) {
  if (icon.startsWith('mi:')) {
    const name = icon.slice(3);
    if (!pack.icons[name]) return h('span', { style: { fontSize: `${size * 0.8}px`, color } }, '?');
    const g = glyph(name, size);
    g.style.fill = color;
    return g;
  }
  if (icon.startsWith('img:')) {
    const img = h('img', { alt: '', draggable: 'false', style: { width: `${size}px`, height: `${size}px`, objectFit: 'contain' } });
    imageUrl(icon.slice(4)).then((u) => { img.src = u; }, () => { img.alt = '?'; });
    return img;
  }
  return h('span.emoji', { style: { fontSize: `${size * 0.85}px`, color } }, icon);
}

/** live: { values, metas, history(metric, seconds) } */
function widget(tile, w, fg, theme, side, label, showLabel, live, width, height) {
  const meta = live.metas.get(w.metric);
  const v = live.values[w.metric];
  const points = w.type === 'graph' ? live.history(w.metric, w.span ?? 60) : [];
  const max = scaleMax(w.max, meta?.max, v == null ? points.map((p) => p[1]) : [v, ...points.map((p) => p[1])]);
  const normal = cssColor(w.color) ?? css(theme.accent);
  const color = [normal, '#FFB74D', '#EF5350'][level(v, w.warn, w.crit)];
  const text = format(v, meta?.unit ?? '', w.metric);
  const name = showLabel ? tile.label || meta?.label || w.metric : '';
  const part = v == null ? 0 : Math.min(1, Math.max(0, v / max));
  const faint = `color-mix(in srgb, ${fg} 15%, transparent)`;
  const small = `${label}px`;
  if (w.type === 'bar') {
    return h('div.w-bar', { style: { padding: `0 ${side * 0.1}px`, fontSize: small } },
      h('div', { style: { display: 'flex', marginBottom: `${side * 0.06}px` } }, h('span.grow', {}, name), h('b', {}, text)),
      h('div', { style: { height: `${side * 0.14}px`, borderRadius: '99px', background: faint, overflow: 'hidden' } },
        h('div', { 'data-live': part, style: { height: '100%', width: `${part * 100}%`, background: color, borderRadius: '99px' } })));
  }
  if (w.type === 'graph') {
    const top = side * 0.32;
    const gh = Math.max(1, height - top - side * 0.06);
    const seconds = w.span ?? 60;
    const xy = points.map(([age, y]) => [width * (1 - age / seconds), gh * (1 - Math.min(1, Math.max(0, y / max)))]);
    const line = xy.map(([x, y], i) => `${i ? 'L' : 'M'}${x.toFixed(1)} ${y.toFixed(1)}`).join('');
    return h('div.w-graph', {},
      h('div', { style: { display: 'flex', padding: `${side * 0.06}px ${side * 0.08}px`, fontSize: small } },
        h('span.grow', { style: { opacity: 0.8 } }, name), h('b', { style: { fontSize: `${label * 1.25}px` } }, text)),
      xy.length > 1 && h('svg', { width, height: gh, style: { position: 'absolute', left: 0, top: `${top}px` } },
        h('path', { d: `${line}L${xy.at(-1)[0]} ${gh}L${xy[0][0]} ${gh}Z`, fill: color, opacity: 0.22 }),
        h('path', { d: line, fill: 'none', stroke: color, 'stroke-width': 2, 'stroke-linecap': 'round' })));
  }
  const big = side * 0.22;
  if (w.type === 'value') {
    return h('div.w-value', {},
      h('b', { style: { fontSize: `${big * 1.1}px`, color: color === normal ? fg : color } }, text),
      name && h('span.clip', { style: { fontSize: small, opacity: 0.75 } }, name));
  }
  const arc = 2 * Math.PI * 35.75;          // a 270° gauge on a 100x100 canvas
  const ring = (c, share, isLive) => h('circle', { 'data-live': isLive ? share : null, cx: 50, cy: 50, r: 35.75, fill: 'none', stroke: c, 'stroke-width': 8.5,
    'stroke-linecap': 'round', 'stroke-dasharray': `${arc * 0.75 * share} ${arc}`, transform: 'rotate(135 50 50)' });
  return h('div.w-gauge', {},
    h('svg', { viewBox: '0 0 100 100', width: side, height: side }, ring(faint, 1), part > 0 && ring(color, part, true)),
    h('b', { style: { fontSize: `${big}px` } }, text),
    name && h('span.clip', { style: { fontSize: `${label * 0.9}px`, opacity: 0.75, position: 'absolute', bottom: `${side * 0.05}px` } }, name));
}

/** The needle moves from the last value to the new one, like on the phone. */
function glide(el) {
  const needle = el.querySelector('[data-live]');
  const [from, to] = [Number(el.dataset.part), Number(needle?.dataset.live ?? 0)];
  if (needle && el.dataset.part && from !== to) {
    const arc = (share) => `${2 * Math.PI * 35.75 * 0.75 * share} ${2 * Math.PI * 35.75}`;
    play(needle, needle.tagName === 'circle' ? [{ strokeDasharray: arc(from) }, { strokeDasharray: arc(to) }] : [{ width: `${from * 100}%` }, { width: `${to * 100}%` }], '--value');
  }
  el.dataset.part = to;
}

/** What every face on a page needs to know, worked out once. */
export function faceContext(deck) {
  const theme = themeColors(deck.theme);
  return { deck, theme, under: withAlpha(behind(deck.backdrop, theme), 1) };
}

/** The inside and look of one tile, width x height pixels. `on` = draw a toggle's "on" look. */
export function drawFace(el, tile, { deck, theme, under }, width, height, px, live, on = false) {
  const custom = on && (tile.onLabel || tile.onIcon || tile.onBg);
  const t = custom ? { ...tile, label: tile.onLabel || tile.label, icon: tile.onIcon || tile.icon,
    bg: tile.onBg || tile.bg, bg2: tile.onBg ? '' : tile.bg2 } : tile;
  const style = t.style || deck.tileStyle;
  // Switched on without a colour of its own: the whole button is in the accent.
  const lit = on && !t.bg && style !== 'outlined';
  const look = tileLook({ style, bg: lit ? theme.accent : parse(t.bg) ?? theme.tile, bg2: lit ? null : parse(t.bg2),
    text: lit ? inkFor(theme.accent) : parse(t.fg) ?? theme.text, under, accent: theme.accent, own: lit || !!t.bg });
  const fg = css(look.text);
  const side = Math.min(width, height);
  const labelSize = Math.max(side * deck.labelScale, 8 * px);
  const radius = Math.min((t.radius >= 0 ? t.radius : deck.tileRadius) * px, side / 2);
  Object.assign(el.style, {
    borderRadius: `${radius}px`, color: fg, background: `linear-gradient(${css(look.top)}, ${css(look.bottom)})`,
    boxShadow: on && deck.glow ? `0 0 ${12 * px}px ${2 * px}px ${css(withAlpha(theme.accent, 0.35))}` : 'none',
  });
  const line = (w, top, bottom = top) => h('span.edge', { style: { padding: `${w * px}px`, background: `linear-gradient(${top}, ${bottom})` } });
  const border = on && !lit && (!custom || !t.bg) ? line(3, css(theme.accent))
    : t.borderWidth > 0 ? line(t.borderWidth, cssColor(t.border) ?? css(theme.accent))
      : look.edge && line(look.edge[2], css(look.edge[0]), css(look.edge[1]));
  const pos = t.labelPos ?? 'bottom';
  const roomy = side >= 36 * px;
  if (t.widget) {
    el.replaceChildren(widget(t, t.widget, fg, theme, side, labelSize, deck.showLabels && pos !== 'hidden' && roomy,
      live, width, height), ...(border ? [border] : []));
    glide(el);
    return;
  }
  const showIcon = t.icon && pos !== 'only';
  const showLabel = t.label && (pos === 'only' ? !showIcon : deck.showLabels && pos !== 'hidden' && roomy);
  const label = showLabel && h('span.label', { style: { fontSize: `${labelSize}px`, fontWeight: t.bold ? 700 : 500 } }, t.label);
  const icon = showIcon && drawIcon(t.icon, side * (t.iconScale ?? deck.iconScale), fg);
  el.replaceChildren(...[...(pos === 'top' ? [label, icon] : [icon, label]), border].filter(Boolean));
}

// ---- the phone's screen ---------------------------------------------------------------------
// 800 x 360 dp: a 20:9 phone like the Realme 6i, held sideways. 48 dp at the top are the phone's own bar, and the page
// dots take 14 dp at the bottom when there is more than one page to swipe to.
export const SCREEN = [800, 360];
const TOP = 48;
const DOTS = 14;

export function geometry(deck, page, pages, px) {
  const [w, hgt] = SCREEN;
  const { rows, cols } = page;
  const gap = deck.tileSpacing * px;
  const pad = deck.pagePadding * px;
  const dots = !page.folder && pages.filter((p) => !p.folder).length > 1 ? DOTS * px : 0;
  const [W, H] = [w * px - 2 * pad, (hgt - TOP) * px - dots - 2 * pad];
  let cw = Math.max(0, (W - gap * (cols - 1)) / cols);
  let ch = Math.max(0, (H - gap * (rows - 1)) / rows);
  if (deck.tileAspect > 0) { if (cw / ch > deck.tileAspect) cw = ch * deck.tileAspect; else ch = cw / deck.tileAspect; }
  const x0 = pad + (W - (cw * cols + gap * (cols - 1))) / 2;
  const y0 = TOP * px + pad + (H - (ch * rows + gap * (rows - 1))) / 2;
  return {
    px, width: w * px, height: hgt * px, cw, ch, gap, dots,
    box: (t) => ({ left: x0 + t.col * (cw + gap), top: y0 + t.row * (ch + gap),
      width: cw * (t.colSpan ?? 1) + gap * ((t.colSpan ?? 1) - 1), height: ch * (t.rowSpan ?? 1) + gap * ((t.rowSpan ?? 1) - 1) }),
    cellAt: (x, y) => ({ row: Math.floor((y - y0 + gap / 2) / (ch + gap)), col: Math.floor((x - x0 + gap / 2) / (cw + gap)) }),
  };
}
export const place = (node, b) => Object.assign(node.style, Object.fromEntries(Object.entries(b).map(([k, v]) => [k, `${v}px`])));

/** The screen without its buttons: background, the phone's bar and the page dots. */
export function drawScreen(g, { deck, theme, under }, page, pages, names) {
  const ink = css(inkOn(theme.text, under));
  const back = h('div.backdrop', { style: { background: backdropCss(deck.backdrop, theme) } });
  if (deck.backdrop?.type === 'image' && deck.backdrop.image?.startsWith('img:')) {
    const dim = Math.min(0.9, Math.max(0, deck.backdrop.dim ?? 0.35));
    imageUrl(deck.backdrop.image.slice(4)).then((u) => {
      back.style.background = `linear-gradient(rgb(0 0 0 / ${dim}), rgb(0 0 0 / ${dim})), url("${u}") center / cover`;
    }, () => {});
  }
  const swipe = pages.filter((p) => !p.folder);
  const size = { fontSize: `${14 * g.px}px`, height: `${TOP * g.px}px`, padding: `0 ${12 * g.px}px`, gap: `${8 * g.px}px`, color: ink };
  return h('div.screen', { style: { width: `${g.width}px`, height: `${g.height}px` } }, back,
    h('div.phone-bar', { style: size, 'aria-hidden': 'true' }, names.link != null && h('span.dot.on', { style: { width: `${10 * g.px}px`, height: `${10 * g.px}px` } }), names.link,
      h('span.grow'), names.profile, glyph('queue_music', 22 * g.px)),
    g.dots > 0 && h('div.phone-dots', { style: { height: `${g.dots}px`, gap: `${6 * g.px}px` }, 'aria-hidden': 'true' },
      swipe.map((p) => h('span', { style: { width: `${(p === page ? 18 : 6) * g.px}px`, height: `${6 * g.px}px`, background: ink, opacity: p === page ? 0.9 : 0.45 } }))));
}

const still = { values: {}, metas: new Map(), history: () => [] };
/** A small picture of a page, `width` pixels wide. */
export function miniDeck(page, deck, width, pages = [page]) {
  const g = geometry(deck, page, pages, width / SCREEN[0]);
  const ctx = faceContext(deck);
  const screen = drawScreen(g, ctx, page, pages, { link: null, profile: '' });
  screen.classList.add('mini');
  screen.setAttribute('aria-hidden', 'true');
  for (const t of page.tiles) {
    const b = g.box(t);
    const face = h('span.face');
    const node = h('span.tile', {}, face);
    place(node, b);
    drawFace(face, t, ctx, b.width, b.height, g.px, still);
    screen.append(node);
  }
  return screen;
}
