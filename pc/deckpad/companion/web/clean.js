// "Clean look": plain buttons with white icons, and the accent only on what is switched on. No DOM here, so node can test it.
import { allTiles } from './model.js';

/** The built-in icon that says the same as an emoji. */
const ICONS = {
  '⏯': 'play_arrow', '▶': 'play_arrow', '⏸': 'pause', '⏮': 'skip_previous', '⏭': 'skip_next', '⏹': 'stop', '⏩': 'fast_forward', '⏪': 'fast_rewind',
  '🔀': 'shuffle', '🔁': 'repeat', '🔊': 'volume_up', '🔉': 'volume_down', '🔈': 'volume_mute', '🔇': 'volume_off', '🎙': 'mic', '🎤': 'mic',
  '🎧': 'headphones', '🎵': 'music_note', '🎶': 'music_note', '📻': 'radio', '📢': 'campaign', '🎮': 'games', '🕹': 'games', '🎬': 'movie', '📺': 'live_tv',
  '📷': 'photo_camera', '📸': 'photo_camera', '🎥': 'videocam', '📹': 'videocam', '🔴': 'videocam', '🌐': 'language', '🌍': 'public', '🌎': 'public',
  '🌏': 'public', '🔗': 'link', '🗺': 'map', '📁': 'folder', '📂': 'folder_open', '📄': 'file', '📝': 'edit', '✏': 'edit', '🖊': 'edit', '💻': 'laptop',
  '🖥': 'desktop', '⌨': 'keyboard', '🖱': 'mouse', '💾': 'save', '📊': 'equalizer', '📈': 'equalizer', '🧮': 'calculate', '🔒': 'lock', '🔓': 'lock_open',
  '⏻': 'power', '⏼': 'power', '🔌': 'power', '⚡': 'bolt', '💡': 'lightbulb', '🌙': 'dark_mode', '💤': 'bedtime', '☀': 'light_mode', '🔆': 'brightness',
  '🔄': 'restart', '↩': 'undo', '↪': 'redo', '⬅': 'undo', '⚙': 'settings', '🔧': 'build', '🛠': 'build', '🔨': 'build', '🚀': 'rocket', '🐛': 'bug',
  '🐙': 'code', '💬': 'chat', '🗨': 'chat', '✉': 'email', '📧': 'email', '📨': 'send', '📞': 'call', '☎': 'call', '🔔': 'notifications', '⭐': 'star',
  '🌟': 'star', '❤': 'favorite', '🔥': 'bolt', '➕': 'add', '➖': 'remove', '🏠': 'home', '🛒': 'shopping_cart', '☕': 'coffee', '🐱': 'pets', '🐶': 'pets',
  '🌡': 'thermostat', '⏰': 'alarm', '⏱': 'timer', '⏲': 'timer', '🕐': 'schedule', '📅': 'calendar', '📆': 'calendar', '🗑': 'delete', '📋': 'paste',
  '✂': 'cut', '🔍': 'search', '🔎': 'search', '☁': 'cloud', '⬇': 'download', '⬆': 'upload', '📶': 'wifi', '🔋': 'battery', '👁': 'visibility',
};
/** For an emoji without a twin: what the button does. */
const BY_ACTION = {
  media: 'music_note', volume: 'volume_up', toggle: 'power', launch: 'apps', open_url: 'language', open_path: 'folder', hotkey: 'keyboard', text: 'edit',
  window: 'open_in_new', system: 'settings', folder: 'folder', back: 'undo', profile: 'dashboard', audio_output: 'headphones', multi: 'bolt', script: 'terminal',
};
const bare = (x) => x.replace(/[\uFE0E\uFE0F]/g, '').trim();

/** `on` = it stands for the "on" look. Pictures, built-in icons and short texts such as "A1" stay. */
export function cleanIcon(icon, action, on = false) {
  if (!icon || icon.startsWith('mi:') || icon.startsWith('img:')) return icon ?? '';
  const x = bare(icon);
  if (on && x === '🚫') return action?.sense === 'mic_mute' ? 'mi:mic_off' : action?.sense === 'mute' ? 'mi:volume_off' : 'mi:visibility_off';
  if (ICONS[x]) return `mi:${ICONS[x]}`;
  if (!/\p{Extended_Pictographic}|\p{Regional_Indicator}/u.test(x)) return icon;
  return `mi:${BY_ACTION[action?.type] ?? 'star'}`;
}

/** What makes one button look different from the others. */
const OWN = ['bg2', 'pressedBg', 'border', 'style', 'onBg'];
function cleanTile(t) {
  t.icon = cleanIcon(t.icon, t.action);
  if (t.onIcon) t.onIcon = cleanIcon(t.onIcon, t.action, true);
  t.bg = '';
  t.fg = '';
  for (const k of OWN) if (k in t) t[k] = '';
  if ('borderWidth' in t) t.borderWidth = 0;
  for (const k of ['iconScale', 'radius']) delete t[k];
  if (t.widget) delete t.widget.color;
}

/** Changes the look of every button of every profile. What they do, their names and their places stay. */
export function cleanLook(cfg) {
  allTiles(cfg).forEach(cleanTile);
  Object.assign(cfg.deck, { tileStyle: 'flat', glow: false, tileRadius: 16, tileSpacing: 10, iconScale: 0.34, labelScale: 0.14 });
  cfg.deck.backdrop = { ...cfg.deck.backdrop, type: 'theme' };
  cfg.deck.theme = { ...cfg.deck.theme, mode: 'dark', accent: 'blue' };
}
