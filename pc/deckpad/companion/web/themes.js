// The window's own colours: the same as the deck's, unless another choice was made in Settings.
import { windowTheme } from './look.js';
import { setTheme } from './ui.js';

export const CHOICES = [['', 'Same as the phone'], ['dark', 'Dark'], ['amoled', 'Black'], ['light', 'Light'], ['system', 'Same as Windows']];
const dark = matchMedia('(prefers-color-scheme: dark)');
let deckTheme = { mode: 'dark' };

export const choice = () => localStorage.getItem('look') ?? '';
export function choose(v) { localStorage.setItem('look', v); follow(deckTheme); }
/** Called whenever the deck's theme may have changed. */
export function follow(theme) {
  deckTheme = theme ?? deckTheme;
  const c = choice();
  setTheme(windowTheme(deckTheme, c === 'system' ? (dark.matches ? 'dark' : 'light') : c));
}
dark.addEventListener('change', () => follow());
