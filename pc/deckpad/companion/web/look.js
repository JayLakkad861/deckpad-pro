// Colours: the deck's themes, the look of each button style, and this window's own theme. No DOM here, so node can
// test it. The rules match the phone's Theme.kt, Tokens.kt, TileLook.kt and DeckBackground.kt.

/** "#RRGGBB" or "#AARRGGBB" (Android order) to [r, g, b, a] with a from 0 to 1; null when it isn't a colour. */
export function parse(hex) {
  const m = /^#([0-9a-f]{2})?([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec((hex ?? '').trim());
  return m ? [...m.slice(2).map((x) => parseInt(x, 16)), m[1] ? parseInt(m[1], 16) / 255 : 1] : null;
}
export const css = ([r, g, b, a = 1]) => `rgb(${Math.round(r)} ${Math.round(g)} ${Math.round(b)} / ${+a.toFixed(3)})`;
export const hex = (c) => `#${c.slice(0, 3).map((x) => Math.round(x).toString(16).padStart(2, '0')).join('')}`;
export const withAlpha = (c, a) => [c[0], c[1], c[2], a];
export const mix = (a, b, t) => a.map((x, i) => x + ((b[i] ?? 1) - x) * t);
/** a drawn on top of b. */
export function over(a, b) {
  const alpha = a[3] + b[3] * (1 - a[3]);
  if (!alpha) return [0, 0, 0, 0];
  return [...[0, 1, 2].map((i) => (a[i] * a[3] + b[i] * b[3] * (1 - a[3])) / alpha), alpha];
}
export function luminance(c) {
  const [r, g, b] = c.map((x) => { const v = x / 255; return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
export function contrast(a, b) {
  const [x, y] = [luminance(a), luminance(b)];
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}
const WHITE = [255, 255, 255, 1];
const BLACK = [0, 0, 0, 1];
const INK = [17, 17, 17, 1];

// ---- themes of the deck -------------------------------------------------------------------
const THEMES = {
  amoled: ['#000000', '#161616', '#FFFFFF', '#64B5F6'],
  dark: ['#0E1116', '#1F2630', '#F2F5F9', '#6CB6FF'],
  light: ['#EEF0F3', '#FFFFFF', '#1B1B1F', '#1565C0'],
};
/** id, name, colour on dark themes, colour on light ones. */
export const ACCENTS = [
  ['blue', 'Signal blue', '#6CB6FF', '#0B5CAD'], ['mint', 'Mint', '#4FD8B4', '#00695A'], ['violet', 'Violet', '#B79CFF', '#6240C4'],
  ['coral', 'Coral', '#FF9478', '#AD3517'], ['amber', 'Amber', '#F5C04E', '#7A5000']];

/** { background, tile, text, accent } as [r, g, b, a]. "dynamic" takes its colours from the phone's wallpaper: dark here. */
export function themeColors(theme) {
  const base = THEMES[theme?.mode] ?? (theme?.mode === 'custom' ? THEMES.amoled : THEMES.dark);
  const own = theme?.mode === 'custom' ? theme.custom ?? {} : {};
  const [background, tile, text, accent] = ['background', 'tile', 'text', 'accent'].map((k, i) => parse(own[k]) ?? parse(base[i]));
  const preset = ACCENTS.find((a) => a[0] === theme?.accent);
  const light = luminance(background) > 0.5;
  return { background, tile, text, accent: preset ? parse(preset[light ? 3 : 2]) : parse(theme?.accent) ?? accent };
}

// ---- this window --------------------------------------------------------------------------
const SURFACE3 = { dark: '#2A323E', amoled: '#20262F', light: '#DCE2EA' };
const STANDARD = { dark: '#6CB6FF', amoled: '#6CB6FF', light: '#0B5CAD' };

/** Which of tokens.css's palettes fits the deck's theme, and the accent. The deck's accent is used if it can be read. */
export function windowTheme(theme, forced = '') {
  const deck = themeColors(theme);
  const own = luminance(deck.background) > 0.5 ? 'light' : luminance(deck.background) === 0 ? 'amoled' : 'dark';
  const palette = forced || own;
  let accent = deck.accent;
  const preset = ACCENTS.find((a) => a[0] === theme?.accent);
  if (preset) accent = parse(preset[palette === 'light' ? 3 : 2]);
  else if (!theme?.accent && theme?.mode !== 'custom') accent = parse(STANDARD[palette]);
  if (contrast(accent, parse(SURFACE3[palette])) < 4.5) accent = parse(STANDARD[palette]);
  return { palette, accent: hex(accent), onAccent: contrast(INK, accent) >= contrast(WHITE, accent) ? '#0b0f14' : '#ffffff' };
}

// ---- behind the buttons ---------------------------------------------------------------------
const fades = (backdrop, theme, t) => [
  parse(backdrop?.color) ?? mix(theme.background, theme.accent, t ?? (luminance(theme.background) > 0.5 ? 0.22 : 0.28)),
  parse(backdrop?.color2) ?? theme.background];

/** The colour labels are really read on, as far as it can be known. */
export function behind(backdrop, theme) {
  switch (backdrop?.type) {
    case 'solid': return parse(backdrop.color) ?? theme.background;
    case 'gradient': case 'animated': return mix(...fades(backdrop, theme, 0.25), 0.5);
    case 'image': return mix([136, 136, 136, 1], BLACK, Math.min(0.9, Math.max(0, backdrop.dim ?? 0.35)));
    default: return theme.background;
  }
}
/** A CSS background for everything but pictures. The moving background is shown as a still. */
export function backdropCss(backdrop, theme) {
  const [a, b] = fades(backdrop, theme);
  switch (backdrop?.type) {
    case 'solid': return css(parse(backdrop.color) ?? theme.background);
    case 'gradient': return `linear-gradient(to bottom right, ${css(a)}, ${css(b)})`;
    case 'animated': return `radial-gradient(circle at 43% 56%, ${css(withAlpha(a, 0.85))}, ${css(withAlpha(a, 0))} 55%), `
      + `radial-gradient(circle at 61% 80%, ${css(withAlpha(a, 0.55))}, ${css(withAlpha(a, 0))} 44%), ${css(b)}`;
    default: return css(theme.background);
  }
}
/** The text colour for what stands directly on the background. */
export function inkOn(text, back) {
  if (contrast(text, back) >= 4.5) return text;
  return contrast(WHITE, back) >= contrast(BLACK, back) ? WHITE : BLACK;
}

// ---- button styles --------------------------------------------------------------------------
export const STYLES = [['flat', 'Flat'], ['glass', 'Glass'], ['neumorphic', 'Soft'], ['outlined', 'Outlined']];

const readable = (text, on, min = 3) =>
  (contrast(text, on) >= min ? text : contrast(WHITE, on) >= contrast(BLACK, on) ? WHITE : INK);

function visible(c, on) {
  const goal = luminance(on) > 0.4 ? BLACK : WHITE;
  let t = 0;
  while (t < 1 && contrast(mix(withAlpha(c, 1), goal, t), on) < 3) t += 0.1;
  return mix(withAlpha(c, 1), goal, Math.min(1, t));
}

/** { top, bottom, text, edge: [top, bottom, width] | null }. own = the button has a colour of its own. */
export function tileLook({ style, bg, bg2 = null, text, under, accent, own }) {
  const solid = withAlpha(under, 1);
  if (style === 'glass') {
    const tint = withAlpha(bg, own ? 0.45 : 0.3);
    const shine = luminance(solid) > 0.5 ? 0.35 : 0.14;
    const top = over(withAlpha(WHITE, shine), tint);
    const bottom = over(withAlpha(WHITE, shine * 0.3), bg2 ? withAlpha(bg2, 0.45) : tint);
    return { top, bottom, text: readable(text, mix(over(top, solid), over(bottom, solid), 0.5)),
      edge: [withAlpha(WHITE, 0.4), withAlpha(WHITE, 0.1), 1] };
  }
  if (style === 'neumorphic') {
    return { top: mix(bg, WHITE, 0.1), bottom: mix(bg2 ?? bg, BLACK, 0.16), text, edge: [mix(bg, WHITE, 0.28), mix(bg2 ?? bg, BLACK, 0.45), 1.5] };
  }
  if (style === 'outlined') {
    const line = own ? visible(bg, solid) : withAlpha(accent, 0.75);
    const fill = withAlpha(line, 0.1);
    return { top: fill, bottom: fill, text: readable(text, over(fill, solid)), edge: [line, line, 2] };
  }
  return { top: bg, bottom: bg2 ?? bg, text, edge: null };
}

/** Black or white, whichever reads better on c. */
export const inkFor = (c) => (contrast(INK, c) >= contrast(WHITE, c) ? INK : WHITE);

/** True when a label is hard to read on its button (below 3:1, the limit for large text). */
export function hardToRead(tile, deck) {
  const theme = themeColors(deck.theme);
  const under = withAlpha(behind(deck.backdrop, theme), 1);
  const bg = parse(tile.bg) ?? theme.tile;
  const look = tileLook({ style: tile.style || deck.tileStyle, bg, bg2: parse(tile.bg2), text: parse(tile.fg) ?? theme.text, under,
    accent: theme.accent, own: !!tile.bg });
  return contrast(look.text, over(look.top, under)) < 3 || contrast(look.text, over(look.bottom, under)) < 3;
}
