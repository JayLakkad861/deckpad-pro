// Draws tiles the way the phone does (TileView.kt, VitalWidget.kt, Theme.kt). Sizes are in the
// phone's dp, multiplied by `px` (screen pixels per dp in the preview).
import { cssColor, format, level, scaleMax } from './model.js';
import { glyph, h, imageUrl, pack } from './ui.js';

const THEMES = {
  amoled: { background: '#000000', tile: '#161616', text: '#FFFFFF', accent: '#64B5F6' },
  dark: { background: '#121212', tile: '#2A2A2E', text: '#FFFFFF', accent: '#90CAF9' },
  light: { background: '#EEF0F3', tile: '#FFFFFF', text: '#1B1B1F', accent: '#1565C0' },
};

export function themeColors(theme) {
  if (theme.mode === 'custom') {
    const c = theme.custom ?? {};
    return Object.fromEntries(Object.entries(THEMES.amoled).map(([k, v]) => [k, cssColor(c[k]) ?? v]));
  }
  return THEMES[theme.mode] ?? THEMES.dark;      // "dynamic" takes its colours from the phone's wallpaper
}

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
  const normal = cssColor(w.color) ?? theme.accent;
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
        h('div', { style: { height: '100%', width: `${part * 100}%`, background: color, borderRadius: '99px' } })));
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
  const ring = (c, share) => h('circle', { cx: 50, cy: 50, r: 35.75, fill: 'none', stroke: c, 'stroke-width': 8.5,
    'stroke-linecap': 'round', 'stroke-dasharray': `${arc * 0.75 * share} ${arc}`, transform: 'rotate(135 50 50)' });
  return h('div.w-gauge', {},
    h('svg', { viewBox: '0 0 100 100', width: side, height: side }, ring(faint, 1), part > 0 && ring(color, part)),
    h('b', { style: { fontSize: `${big}px` } }, text),
    name && h('span.clip', { style: { fontSize: `${label * 0.9}px`, opacity: 0.75, position: 'absolute', bottom: `${side * 0.05}px` } }, name));
}

/** The inside and look of one tile, width x height pixels. `on` = draw a toggle's "on" look. */
export function drawFace(el, tile, deck, theme, width, height, px, live, on = false) {
  const custom = on && (tile.onLabel || tile.onIcon || tile.onBg);
  const t = custom ? { ...tile, label: tile.onLabel || tile.label, icon: tile.onIcon || tile.icon,
    bg: tile.onBg || tile.bg, bg2: tile.onBg ? '' : tile.bg2 } : tile;
  const bg = cssColor(t.bg) ?? theme.tile;
  const bg2 = cssColor(t.bg2);
  const fg = cssColor(t.fg) ?? theme.text;
  const side = Math.min(width, height);
  const labelSize = Math.max(side * deck.labelScale, 8 * px);
  const line = on && !custom ? `${3 * px}px solid ${theme.accent}`
    : t.borderWidth > 0 ? `${t.borderWidth * px}px solid ${cssColor(t.border) ?? theme.accent}` : 'none';
  Object.assign(el.style, {
    borderRadius: `${Math.min(deck.tileRadius * px, side / 2)}px`, color: fg,
    background: bg2 ? `linear-gradient(${bg}, ${bg2})` : bg,
  });
  const border = line !== 'none' && h('span.edge', { style: { border: line } });
  const pos = t.labelPos ?? 'bottom';
  const roomy = side >= 36 * px;
  if (t.widget) {
    el.replaceChildren(widget(t, t.widget, fg, theme, side, labelSize, deck.showLabels && pos !== 'hidden' && roomy,
      live, width, height), ...(border ? [border] : []));
    return;
  }
  const showIcon = t.icon && pos !== 'only';
  const showLabel = t.label && (pos === 'only' ? !showIcon : deck.showLabels && pos !== 'hidden' && roomy);
  const label = showLabel && h('span.label', { style: { fontSize: `${labelSize}px`, fontWeight: t.bold ? 700 : 500 } }, t.label);
  const icon = showIcon && drawIcon(t.icon, side * (t.iconScale ?? deck.iconScale), fg);
  el.replaceChildren(...[...(pos === 'top' ? [label, icon] : [icon, label]), border].filter(Boolean));
}
