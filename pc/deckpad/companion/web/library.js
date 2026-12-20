// Everything a button can do, as a list to search, click or drag onto the deck.
import { PICKED, pickFor } from './actions.js';
import { score } from './search.js';
import { emptyState, glyph, h, searchBox } from './ui.js';

const key = (...keys) => ({ type: 'hotkey', keys });
const media = (op) => ({ type: 'media', op });
const system = (op) => ({ type: 'system', op });
const live = (type, metric, extra) => ({ widget: { type, metric }, ...extra });

/** [group, [label, icon, about, action or tile fields, more tile fields]] */
const CATALOG = [
  ['Open', [
    ['App', 'apps', 'Choose from the apps on this PC', { type: 'launch' }],
    ['Website', 'public', 'An address or one of your bookmarks', { type: 'open_url' }],
    ['File or folder', 'folder', 'Opens it with its usual program', { type: 'open_path' }],
    ['Window', 'desktop', 'Bring an open app to the front, minimize or close it', { type: 'window', op: 'focus' }]]],
  ['Music and sound', [
    ['Play / pause', 'play_arrow', 'Whatever is playing', media('play_pause')],
    ['Next', 'skip_next', 'Next track', media('next')],
    ['Previous', 'skip_previous', 'Previous track', media('prev')],
    ['Louder', 'volume_up', 'Volume up in steps', { type: 'volume', op: 'up', step: 5 }],
    ['Quieter', 'volume_down', 'Volume down in steps', { type: 'volume', op: 'down', step: 5 }],
    ['Sound on', 'volume_up', 'Mutes the speakers and shows whether they are muted', { type: 'toggle', sense: 'mute' }, { onLabel: 'Muted', onIcon: 'mi:volume_off', onBg: '#B3261E' }],
    ['Mic on', 'mic', 'Mutes the microphone and shows whether it is muted', { type: 'toggle', sense: 'mic_mute' }, { onLabel: 'Mic off', onIcon: 'mi:mic_off', onBg: '#B3261E' }],
    ['Sound output', 'headphones', 'Switch to speakers or headphones', { type: 'audio_output' }]]],
  ['Keyboard', [
    ['Shortcut', 'keyboard', 'Keys pressed together', { type: 'hotkey', keys: [] }],
    ['Type text', 'edit', 'Types a text into the app in front', { type: 'text', text: '', enter: false }],
    ['Copy', 'copy', 'Ctrl+C', key('ctrl', 'c')], ['Paste', 'paste', 'Ctrl+V', key('ctrl', 'v')], ['Undo', 'undo', 'Ctrl+Z', key('ctrl', 'z')],
    ['Screenshot', 'screenshot', 'Choose a part of the screen', key('win', 'shift', 's')],
    ['Show desktop', 'desktop', 'Win+D', key('win', 'd')],
    ['Task Manager', 'speed', 'Ctrl+Shift+Esc', key('ctrl', 'shift', 'esc')]]],
  ['This PC', [
    ['Lock', 'lock', 'Locks Windows', system('lock')],
    ['Screen off', 'dark_mode', 'Until you move the mouse', system('display_off')],
    ['Sleep', 'bedtime', 'Asks before it runs', system('sleep'), { confirm: true }],
    ['Restart', 'restart', 'Asks before it runs', { ...system('restart'), delay: 0 }, { confirm: true }],
    ['Shut down', 'power', 'Asks before it runs', { ...system('shutdown'), delay: 0 }, { confirm: true }]]],
  ['Live values', [
    ['CPU', 'speed', 'How busy the processor is', live('gauge', 'cpu.usage', { widget: { type: 'gauge', metric: 'cpu.usage', warn: 70, crit: 90 } })],
    ['GPU', 'games', 'How busy the graphics card is', live('gauge', 'gpu.usage', { widget: { type: 'gauge', metric: 'gpu.usage', warn: 70, crit: 90 } })],
    ['RAM', 'memory', 'Memory in use', live('gauge', 'ram.usage', { widget: { type: 'gauge', metric: 'ram.usage', warn: 75, crit: 90 } })],
    ['GPU temp', 'thermostat', 'Temperature of the graphics card', live('gauge', 'gpu.temp', { widget: { type: 'gauge', metric: 'gpu.temp', warn: 75, crit: 85 } })],
    ['CPU history', 'equalizer', 'A graph of the last minute', live('graph', 'cpu.usage')],
    ['Download', 'download', 'Network speed as a graph', live('graph', 'net.down')],
    ['Drive C:', 'storage', 'How full the drive is', live('bar', 'disk.C.usage', { widget: { type: 'bar', metric: 'disk.C.usage', warn: 85, crit: 95 } })]]],
  ['Deck', [
    ['Folder', 'folder_open', 'Opens a folder page', { type: 'folder' }],
    ['Back', 'undo', 'Closes the folder page', { type: 'back' }],
    ['Switch profile', 'layers', 'Shows another profile', { type: 'profile' }]]],
  ['Advanced', [
    ['Several actions', 'queue_music', 'One after the other', { type: 'multi', steps: [key('ctrl', 'c')] }],
    ['On / off switch', 'sync', 'Two actions in turn', { type: 'toggle', on: media('play_pause'), off: media('play_pause') }],
    ['Script', 'terminal', 'PowerShell, Command Prompt or Python', { type: 'script', shell: 'powershell', code: '' }]]],
];

function entries(plugins) {
  const own = CATALOG.flatMap(([group, list]) => list.map(([label, icon, about, what, more = {}]) => ({ group, label, icon, about, what, more, words: `${label} ${about}` })));
  const extra = plugins.map((p) => ({ group: p.plugin, label: p.label, icon: 'plugin', about: p.hint || `Added by ${p.plugin}`, words: `${p.label} ${p.plugin}`, more: {},
    what: { type: p.type, ...Object.fromEntries(p.fields.filter((f) => f.default !== undefined).map((f) => [f.key, f.default])) } }));
  return [...own, ...extra];
}

/**
 * The fields of a new button for a catalog entry, or undefined when the picker was closed.
 * ctx: { folders, profiles } as [id, name] lists.
 */
export async function makeTile(e, ctx) {
  if (e.what.widget) return { ...e.what, label: e.label, icon: '', ...(e.what.widget.type === 'graph' ? { colSpan: 2 } : {}) };
  const base = { label: e.label, icon: e.icon === 'plugin' || e.icon === 'layers' ? 'mi:bolt' : `mi:${e.icon}`, ...e.more };
  if (PICKED.has(e.what.type)) {
    const got = await pickFor(e.what.type);
    return got && { ...base, label: (got.label || e.label).slice(0, 40), icon: got.icon || base.icon, action: got.action };
  }
  const action = structuredClone(e.what);
  if (action.type === 'folder') action.page = ctx.folders[0]?.[0] ?? '';
  if (action.type === 'profile') action.profile = ctx.profiles[0]?.[0] ?? '';
  return { ...base, ...(action.type === 'folder' && ctx.folders[0] ? { label: ctx.folders[0][1] } : {}), action };
}

/** The list itself. onPick(entry) = clicked or Enter; onGrab(event, entry) = the mouse went down on it. */
export function catalog(plugins, onPick, onGrab = null, props = {}) {
  let query = '';
  const list = h('div.catalog');
  const draw = () => {
    const found = entries(plugins).map((e) => [e, query.trim() ? Math.max(score(e.label, query), score(e.group, query) ? 30 : 0, score(e.words, query) >= 60 ? 50 : 0) : 1]).filter(([, s]) => s);
    if (query.trim()) found.sort((a, b) => b[1] - a[1]);
    const kids = [];
    let last = null;
    for (const [e] of found) {
      if (!query.trim() && e.group !== last) { last = e.group; kids.push(h('h3', {}, last)); }
      kids.push(h(`button.entry${onGrab ? '.drag' : ''}`, { type: 'button', title: e.about, onclick: () => onPick(e), onpointerdown: onGrab && ((ev) => onGrab(ev, e)) },
        h('span.entry-icon', {}, glyph(e.icon, 20)), h('span.grow', {}, h('b.clip', {}, e.label), h('span.hint.clip', {}, e.about))));
    }
    list.replaceChildren(...(kids.length ? kids : [emptyState('search', `Nothing matches “${query}”`, 'Try a word like music, window or screenshot.')]));
  };
  draw();
  return [searchBox('Search actions', '', (v) => { query = v; draw(); }, props), list];
}
