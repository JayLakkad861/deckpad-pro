// Fuzzy search that forgives accents, missing letters, initials ("vsc") and one typo. The same rules as the phone's
// AppSearch.kt. No DOM here, so node can test it.
const GAPS = /[^\p{L}\p{N}]+/u;
export const fold = (s) => (s ?? '').normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase();
const words = (s) => s.split(GAPS).filter(Boolean);

function oneTypo(a, b) {
  let i = 0;
  while (i < a.length && i < b.length && a[i] === b[i]) i++;
  const [x, y] = [a.slice(i), b.slice(i)];
  if (x.length === y.length) return x.slice(1) === y.slice(1) || (x.length >= 2 && x[0] === y[1] && x[1] === y[0] && x.slice(2) === y.slice(2));
  if (x.length === y.length + 1) return x.slice(1) === y;
  return y.length === x.length + 1 && y.slice(1) === x;
}
function inOrder(text, q) {
  if (text[0] !== q[0]) return false;
  let at = 0;
  for (const c of q) { at = text.indexOf(c, at) + 1; if (!at) return false; }
  return at <= q.length * 4;
}

/** 0 = no match; higher = better. */
export function score(name, query) {
  const q = fold(query).trim();
  if (!q) return 1;
  const text = fold(name);
  const [list, parts] = [words(text), words(q)];
  const [squeezed, joined] = [list.join(''), parts.join('')];
  if (!joined) return 0;
  if (text === q) return 100;
  if (text.startsWith(q) || squeezed.startsWith(joined)) return 90;
  if (parts.every((p) => list.some((w) => w.startsWith(p)))) return 80;
  if (joined.length > 1 && list.map((w) => w[0]).join('').startsWith(joined)) return 70;
  if (text.includes(q) || squeezed.includes(joined)) return 60;
  if (joined.length >= 4 && list.some((w) => oneTypo(w.slice(0, joined.length), joined) || oneTypo(w.slice(0, joined.length + 1), joined))) return 40;
  return joined.length >= 3 && inOrder(squeezed, joined) ? 20 : 0;
}

/** The section an app is listed under: A to Z, or # for anything else. */
export const letter = (name) => { const c = fold(name)[0]?.toUpperCase() ?? ''; return c >= 'A' && c <= 'Z' ? c : '#'; };

export const APP_FILTERS = [['all', 'All'], ['recent', 'Recent'], ['favorites', 'Favorites'], ['store', 'Store'], ['desktop', 'Desktop'], ['games', 'Games']];

export function findApps(apps, query, filter = 'all') {
  const shown = {
    all: () => [...apps],
    recent: () => apps.filter((a) => a.used > 0).sort((a, b) => b.used - a.used).slice(0, 40),
    favorites: () => apps.filter((a) => a.fav),
    store: () => apps.filter((a) => a.kind === 'store'),
    desktop: () => apps.filter((a) => a.kind !== 'store'),
    games: () => apps.filter((a) => a.game),
  }[filter]();
  const q = fold(query).trim();
  if (!q) {
    return filter === 'recent' ? shown
      : shown.sort((a, b) => (letter(a.name) === '#') - (letter(b.name) === '#') || fold(a.name).localeCompare(fold(b.name)));
  }
  return shown.map((a) => [a, Math.max(score(a.name, q), q.length > 2 && fold(a.publisher).startsWith(q) ? 10 : 0)])
    .filter(([, s]) => s > 0)
    .sort(([a, x], [b, y]) => y - x || !!b.fav - !!a.fav || a.name.length - b.name.length)
    .map(([a]) => a);
}

// ---- web addresses the way people type them -------------------------------------------------
const HOST = /^(localhost|\[[0-9a-f:]+\]|[^\s/?#:@.]+(\.[^\s/?#:@.]+)+)(:\d{1,5})?([/?#]\S*)?$/i;
/** "github.com" becomes "https://github.com"; null = not something that can be opened. */
export function webAddress(text) {
  const t = text.trim();
  if (!t || /\s/.test(t)) return null;
  const scheme = /^([a-z][a-z0-9+.-]*):(?!\d)/i.exec(t)?.[1].toLowerCase();
  if (!scheme) return HOST.test(t) ? `https://${t}` : null;
  if (['file', 'javascript', 'data', 'vbscript'].includes(scheme)) return null;
  if (scheme === 'http' || scheme === 'https') return HOST.test(t.slice(t.indexOf('://') + 3)) ? t : null;
  return t;
}
export function siteName(url) {
  if (!url.includes('://')) return url.split(':')[0];
  return url.split('://')[1].split(/[/?#]/)[0].replace(/^www\./, '') || url.split(':')[0];
}
export const baseName = (path) => (path ?? '').replace(/[\\/]+$/, '').split(/[\\/]/).pop() ?? '';
