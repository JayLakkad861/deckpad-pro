// Movement that CSS can't do alone: things that glide to a new place, and things that fade before they go.
// The times come from tokens.css. With "Animation effects" off in Windows nothing moves. Every animation can be
// interrupted: the next one starts from where things are on the screen at that moment.
const still = () => document.hidden || matchMedia('(prefers-reduced-motion: reduce)').matches;
const token = (name) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();
const timing = (time, easing) => ({ duration: parseFloat(token(time)), easing: token(easing) });

export function play(el, frames, time = '--in', easing = '--arrive') {
  if (el && !still()) el.animate(frames, timing(time, easing));
}

/** Fades an element out, then removes it. It can't be used any more meanwhile. */
export function leave(el, to = { opacity: 0, translate: '0 8px' }) {
  if (!el?.isConnected || el.inert) return;
  if (still()) { el.remove(); return; }
  el.inert = true;
  const time = timing('--out', '--leave');
  el.animate([{}, to], { ...time, fill: 'forwards' });
  setTimeout(() => el.remove(), time.duration);
}

/**
 * What happened between two drawings of the same page. Both are maps of id -> { left, top, width, height }.
 * { moved: [[id, dx, dy, scaleX, scaleY]], added: [id], gone: [id] }
 */
export function difference(before, after) {
  const moved = [];
  const added = [];
  for (const [id, b] of after) {
    const a = before.get(id);
    if (!a) { added.push(id); continue; }
    const [dx, dy, sx, sy] = [a.left - b.left, a.top - b.top, b.width ? a.width / b.width : 1, b.height ? a.height / b.height : 1];
    if (Math.abs(dx) > 0.5 || Math.abs(dy) > 0.5 || Math.abs(sx - 1) > 0.01 || Math.abs(sy - 1) > 0.01) moved.push([id, dx, dy, sx, sy]);
  }
  return { moved, added, gone: [...before.keys()].filter((id) => !after.has(id)) };
}

/** Where every tile is on the screen right now, also in the middle of a movement or under the mouse. */
export function positions(screen) {
  const all = new Map();
  if (!screen?.isConnected) return all;
  const r = screen.getBoundingClientRect();
  for (const el of screen.querySelectorAll('[data-id]:not([inert])')) {
    const b = el.getBoundingClientRect();
    all.set(el.dataset.id, { left: b.left - r.left, top: b.top - r.top, width: b.width, height: b.height, el });
  }
  return all;
}

/** Lets the tiles of a page just drawn glide from where they were. */
export function settle(screen, before) {
  if (still()) return;
  const now = positions(screen);
  const { moved, added, gone } = difference(before, now);
  for (const [id, dx, dy, sx, sy] of moved) {
    play(now.get(id).el, [{ transformOrigin: '0 0', transform: `translate(${dx}px, ${dy}px) scale(${sx}, ${sy})` }, { transformOrigin: '0 0', transform: 'none' }]);
  }
  for (const id of added) play(now.get(id).el, [{ opacity: 0, transform: 'scale(.85)' }, {}]);
  for (const id of gone) {
    const { el, left, top } = before.get(id);
    el.removeAttribute('data-id');
    el.style.transform = '';
    Object.assign(el.style, { left: `${left}px`, top: `${top}px` });
    screen.append(el);
    leave(el, { opacity: 0, transform: 'scale(.85)' });
  }
}

/** A different page of the deck comes in from the side it is on. way: -1 left, 1 right, 0 = only a fade. */
export function turn(screen, way) {
  for (const el of screen.querySelectorAll('.tile, .empty')) play(el, [{ opacity: 0, transform: `translateX(${way * 24}px)` }, {}]);
}
