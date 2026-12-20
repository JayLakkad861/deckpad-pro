// Forms for every action type. Built-in types are described here in the same shape the PC's
// plugins use for theirs (deckpad/plugin.py), so one renderer draws them all.
import { pickApps, pickFile, pickLive, pickSite, recordKeys, stopRecording } from './picker.js';
import { baseName, siteName } from './search.js';
import { areaRow, button, chosenRow, glyph, guarded, h, iconButton, numberRow, row, selectRow, sliderRow, switchRow, textRow } from './ui.js';

const VOL_STEP = (a) => a.op === 'up' || a.op === 'down';
const F = (key, label, kind, extra = {}) => ({ key, label, kind, ...extra });

/** optional: an empty value removes the key. when: shown (and kept) only while true. */
const BUILTIN = {
  open_url: { label: 'Website or link', pick: 'site', byHand: ['url'], fields: [
    F('url', 'Address', 'text', { default: 'https://', hint: 'Also ms-settings:sound, spotify:, mailto:…' })] },
  open_path: { label: 'File or folder', pick: 'file', byHand: ['path'], fields: [
    F('path', 'Path', 'path', { default: '', hint: 'Folder names like %USERPROFILE% work too.' })] },
  launch: { label: 'Launch app', pick: 'app', byHand: ['path', 'args', 'cwd'], fields: [
    F('path', 'Program', 'path', { default: '', hint: 'A name like notepad.exe or chrome, or the full path of an .exe or shortcut.' }),
    F('args', 'Arguments, one per line', 'lines', { optional: true }),
    F('cwd', 'Start in folder', 'folder', { optional: true })] },
  media: { label: 'Media', pick: 'media', fields: [
    F('op', 'Do', 'choice', { default: 'play_pause', options: [['play_pause', 'Play / pause'], ['next', 'Next'], ['prev', 'Previous'], ['stop', 'Stop']] })] },
  volume: { label: 'Volume and microphone', fields: [
    F('op', 'Do', 'choice', { default: 'up', options: [['up', 'Volume up'], ['down', 'Volume down'], ['set', 'Set volume to…'],
      ['toggle_mute', 'Mute / unmute'], ['mute', 'Mute'], ['unmute', 'Unmute'], ['mic_toggle_mute', 'Microphone on / off'],
      ['mic_mute', 'Mute microphone'], ['mic_unmute', 'Unmute microphone']] }),
    F('step', 'Step', 'slider', { default: 5, min: 1, max: 25, unit: '%', when: VOL_STEP }),
    F('value', 'Volume', 'slider', { default: 50, min: 0, max: 100, unit: '%', when: (a) => a.op === 'set' })] },
  audio_output: { label: 'Sound output', pick: 'audio', fields: [] },
  hotkey: { label: 'Keyboard shortcut', fields: [F('keys', 'Keys', 'keys', { default: ['ctrl', 'c'] })] },
  text: { label: 'Type text', fields: [
    F('text', 'Text', 'multiline', { default: '', hint: 'Typed into the app in front. New lines press Enter.' }),
    F('enter', 'Press Enter afterwards', 'switch', { default: false })] },
  multi: { label: 'Several actions in a row', custom: 'multi', template: () => ({ steps: [{ type: 'hotkey', keys: ['ctrl', 'c'] }] }) },
  toggle: { label: 'On / off toggle', custom: 'toggle', template: () => ({ sense: 'mute' }) },
  window: { label: 'Window', fields: [
    F('op', 'Do', 'choice', { default: 'focus', options: [['focus', 'Bring to front'], ['minimize', 'Minimize'], ['maximize', 'Maximize'],
      ['toggle_maximize', 'Maximize / restore'], ['restore', 'Restore'], ['close', 'Close']] }),
    F('app', 'App', 'window', { optional: true }),
    F('launch', 'If it isn’t running, start', 'program', { optional: true, when: (a) => a.op === 'focus' })] },
  script: { label: 'Script', fields: [
    F('shell', 'Run', 'choice', { default: 'powershell', options: [['powershell', 'PowerShell code'], ['cmd', 'Command Prompt commands'],
      ['python', 'Python code'], ['file', 'A script file']] }),
    F('code', 'Code', 'code', { default: '', when: (a) => a.path === undefined }),
    F('path', 'Script file', 'file', { default: '', hint: '.ps1, .bat, .cmd or .py', when: (a) => a.path !== undefined }),
    F('cwd', 'Run in folder', 'folder', { optional: true }),
    F('wait', 'Wait for it to finish', 'switch', { default: false, hint: 'Then a failure shows on the phone, with the script’s output.' }),
    F('timeout', 'Give up after', 'slider', { default: 30, min: 1, max: 120, unit: ' s', when: (a) => a.wait })] },
  system: { label: 'Power and lock', fields: [
    F('op', 'Do', 'choice', { default: 'lock', options: [['lock', 'Lock'], ['display_off', 'Turn the screen off'], ['sleep', 'Sleep'],
      ['hibernate', 'Hibernate'], ['logoff', 'Sign out'], ['restart', 'Restart'], ['shutdown', 'Shut down'], ['cancel_shutdown', 'Cancel a shutdown']] }),
    F('delay', 'After', 'slider', { default: 0, min: 0, max: 300, step: 5, unit: ' s', when: (a) => a.op === 'restart' || a.op === 'shutdown' })] },
  folder: { label: 'Open a folder page', fields: [F('page', 'Page', 'page')] },
  back: { label: 'Close the folder page', fields: [] },
  profile: { label: 'Switch profile', fields: [F('profile', 'Profile', 'profile')] },
  delay: { label: 'Wait', nestedOnly: true, fields: [F('ms', 'Milliseconds', 'number', { default: 200, min: 0, max: 10000 })] },
};

/** Picks what an action needs. Resolves with { label, icon, action } or undefined. */
export async function pickFor(type, action = null) {
  switch (type) {
    case 'launch': return pickApps();
    case 'open_path': return pickFile();
    case 'open_url': return pickSite(action?.url);
    case 'audio_output': return pickLive('audio');
    default: return undefined;
  }
}
export const PICKED = new Set(['launch', 'open_path', 'open_url', 'audio_output']);

/** What was picked, as [icon, title, detail]. */
function chosen(a) {
  switch (a.type) {
    case 'launch': return ['apps', a.name || baseName(a.path) || 'No app chosen yet', a.path];
    case 'open_path': return ['folder', baseName(a.path) || 'Nothing chosen yet', a.path];
    case 'open_url': return ['public', siteName(a.url ?? '') || 'No website yet', a.url];
    case 'audio_output': return ['headphones', a.name || 'No output chosen yet', 'Sends the PC’s sound there'];
    default: return ['music_note', a.name || a.app || 'Any media app', a.app ? 'Only this app' : 'Whatever is playing'];
  }
}
export const actionLabel = (type, plugins = []) => BUILTIN[type]?.label ?? plugins.find((p) => p.type === type)?.label ?? type;
const NOT_NESTED = new Set(['multi', 'toggle', 'folder', 'back', 'profile']);

const unquote = (s) => s.trim().replace(/^"(.*)"$/, '$1');     // Explorer's "Copy as path" adds quotes

/** late: call back when typing is finished, not after each letter. */
export function keysField(f, value, set, late = false) {
  const parse = (s) => s.split('+').map((x) => x.trim().toLowerCase()).filter(Boolean);
  return row(f.label, (id) => {
    const input = h('input', { id, type: 'text', value: (value ?? []).join('+'), spellcheck: 'false', autocomplete: 'off',
      'data-k': f.key, [late ? 'onchange' : 'oninput']: () => set(parse(input.value)) });
    let recording = false;
    const rec = button('Record', async () => {
      if (recording) { stopRecording(); return; }
      recording = true;
      rec.textContent = 'Press the keys…';
      rec.classList.add('rec');
      const keys = await recordKeys();
      recording = false;
      rec.textContent = 'Record';
      rec.classList.remove('rec');
      if (keys.length) { input.value = keys.join('+'); set(keys); }
    });
    return h('div.with-button', {}, input, rec);
  }, f.hint ?? 'Click Record and press the keys together, or type them: ctrl+shift+esc, win+d, alt+f4.');
}

/** One form field. set(value, structural): structural = other fields may appear or disappear. */
function field(f, a, set, ctx) {
  const value = a[f.key] ?? f.default;
  const o = { hint: f.hint, k: f.key };
  const text = (s) => set(f.optional && !s.trim() ? undefined : s);
  switch (f.kind) {
    case 'choice': return selectRow(f.label, f.key === 'shell' && a.path !== undefined ? 'file' : value, f.options, (v) => set(v, true), o);
    case 'switch': return switchRow(f.label, value, (v) => set(v, true), o);
    case 'multiline': return areaRow(f.label, value, text, o);
    case 'code': return areaRow(f.label, value, text, { ...o, rows: 8, mono: true });
    case 'lines': return areaRow(f.label, (value ?? []).join('\n'), (s) => {
      const list = s.split('\n').filter((x) => x.trim());
      set(list.length ? list : undefined);
    }, { ...o, rows: 2 });
    case 'path': return textRow(f.label, value, (s) => text(unquote(s)), o);
    case 'program': case 'file': case 'folder': return row(f.label, (id) => {
      const input = h('input', { id, type: 'text', value: value ?? '', spellcheck: 'false', autocomplete: 'off', 'data-k': f.key, oninput: () => text(unquote(input.value)) });
      const browse = guarded(async () => {
        const got = f.kind === 'program' ? await pickApps() : await pickFile({ folder: f.kind === 'folder' });
        if (!got || got.manual) return;
        input.value = got.action?.path ?? got;
        text(input.value);
      });
      return h('div.with-button', {}, input, button('Choose…', browse));
    }, f.hint);
    case 'window': return row(f.label, (id) => h('div.with-button', {},
      h('input', { id, type: 'text', value: value ?? '', placeholder: 'The window in front', spellcheck: 'false', autocomplete: 'off', 'data-k': f.key, oninput: (e) => text(e.target.value.trim()) }),
      button('Choose…', guarded(async () => { const w = await pickLive('windows'); if (w) set(w.app, true); }))), f.hint);
    case 'number': return numberRow(f.label, value, (v) => set(v), { ...o, min: f.min, max: f.max, step: 'any' });
    case 'slider': return sliderRow(f.label, value, f.min, f.max, f.step ?? 1, (v) => `${v}${f.unit}`, (v) => set(v), o);
    case 'keys': return keysField(f, a[f.key], set);
    case 'page': return ctx.folders.length ? selectRow(f.label, value, ctx.folders, (v) => set(v), o)
      : h('p.hint', {}, 'There are no folder pages in this profile yet. Click an empty part of the deck, then switch on “Folder page” for a page.');
    case 'profile': return selectRow(f.label, value, ctx.profiles, (v) => set(v), o);
    default: return textRow(f.label, value, text, o);
  }
}

function template(type, ctx) {
  const def = BUILTIN[type] ?? ctx.plugins.find((p) => p.type === type);
  const a = { type, ...(def.template?.() ?? {}) };
  for (const f of def.fields ?? []) {
    if (f.kind === 'page') a.page = ctx.folders[0]?.[0] ?? '';
    else if (f.kind === 'profile') a.profile = ctx.profiles[0]?.[0] ?? '';
    else if (f.default !== undefined && (!f.when || f.when(a))) a[f.key] = f.default;
  }
  return a;
}

/**
 * The editor for one action. onChange(action | null, structural).
 * ctx: { folders, profiles, plugins } as [id, name] lists and the plugin catalog, and onPicked({ label, icon, action })
 * to use the name and icon of what was picked as well.
 */
export function actionForm(action, onChange, ctx, nested = false) {
  let cur = action;
  const put = (next, structural = false) => { cur = next; onChange(cur, structural); };
  const set = (key, value, structural) => {
    const next = { ...cur };
    if (value === undefined) delete next[key]; else next[key] = value;
    put(next, structural);
  };
  const picked = (got) => { cur = got.action; if (ctx.onPicked && !nested) ctx.onPicked(got); else put(cur, true); };
  const def = cur && (BUILTIN[cur.type] ?? ctx.plugins.find((p) => p.type === cur.type));
  const names = Object.entries(BUILTIN).filter(([t, d]) => (nested ? !NOT_NESTED.has(t) : !d.nestedOnly)).map(([t, d]) => [t, d.label]);
  const groups = Map.groupBy ? Map.groupBy(ctx.plugins, (p) => p.plugin)
    : ctx.plugins.reduce((m, p) => m.set(p.plugin, [...(m.get(p.plugin) ?? []), p]), new Map());
  const pick = h('select', { 'aria-label': 'Action', 'data-k': `type${nested ? '-n' : ''}`,
    onchange: guarded(async (e) => {
      const type = e.target.value;
      if (!PICKED.has(type)) { put(type === '' ? null : template(type, ctx), true); return; }
      const got = await pickFor(type);
      if (got) picked(got); else pick.value = cur?.type ?? '';
    }) },
  !nested && h('option', { value: '' }, 'Nothing'),
  names.map(([t, label]) => h('option', { value: t }, label)),
  [...groups].map(([plugin, list]) => h('optgroup', { label: plugin }, list.map((p) => h('option', { value: p.type }, p.label)))),
  cur && !def && h('option', { value: cur.type }, `${cur.type} (plugin is off or missing)`));
  pick.value = cur?.type ?? '';
  const parts = [pick];
  if (!cur) return h('div.form', {}, parts);
  if (!def) parts.push(h('p.hint', {}, 'This action comes from a plugin that is switched off or missing. See the Plugins page.'));
  else if (def.custom === 'multi') parts.push(multiForm(cur, put, ctx));
  else if (def.custom === 'toggle') parts.push(toggleForm(cur, put, ctx));
  else {
    if (def.hint) parts.push(h('p.hint', {}, def.hint));
    if (def.pick) {
      const [icon, title, detail] = chosen(cur);
      parts.push(chosenRow(glyph(icon, 24), title, detail, 'Change', guarded(async () => {
        if (cur.type !== 'media') { const got = await pickFor(cur.type, cur); if (got) picked(got); return; }
        const app = await pickLive('media');
        if (app) put({ ...cur, ...app }, true);
      }), 'change'));
      if (cur.type === 'media' && cur.app) parts.push(button('Use any media app', () => { const { app, name, ...rest } = cur; put(rest, true); }, 'quiet'));
    }
    const byHand = h('details', { open: !!def.byHand && !cur[def.byHand[0]] }, h('summary', {}, cur.type === 'launch' ? 'Path and options' : 'Type it instead'));
    for (const f of def.fields) {
      if (f.when && !f.when(cur)) continue;
      (def.byHand?.includes(f.key) ? byHand : { append: (x) => parts.push(x) }).append(field(f, cur, (v, structural) => {
        if (cur.type === 'script' && f.key === 'shell') {      // "file" isn't a shell: it means path instead of code
          const { shell, code, path, ...rest } = cur;
          put(v === 'file' ? { ...rest, path: path ?? '' } : { ...rest, shell: v, code: code ?? '' }, true);
          return;
        }
        if (def.byHand?.[0] === f.key && cur.name) { const { name, ...rest } = cur; cur = rest; }     // typed: no longer what was picked
        set(f.key, v, structural);
        if (!structural) return;
        // A choice was made: drop values that no longer apply and fill in newly shown ones.
        const next = { ...cur };
        for (const g of def.fields) {
          if (!g.when) continue;
          if (!g.when(next)) delete next[g.key];
          else if (next[g.key] === undefined && g.default !== undefined) next[g.key] = g.default;
        }
        put(next, true);
      }, ctx));
    }
    if (def.byHand) parts.push(byHand);
  }
  return h('div.form', {}, parts);
}

function multiForm(action, put, ctx) {
  let cur = action;
  const steps = () => cur.steps ?? [];
  const update = (list, structural) => { cur = { ...cur, steps: list }; put(cur, structural); };
  const move = (i, d) => { const l = [...steps()]; const [s] = l.splice(i, 1); l.splice(i + d, 0, s); update(l, true); };
  return h('div', {},
    steps().map((s, i) => h('fieldset.step', {},
      h('legend', {}, `Step ${i + 1}`),
      h('div.step-tools', {},
        iconButton('up', 'Move up', () => move(i, -1), { disabled: i === 0 }),
        iconButton('down', 'Move down', () => move(i, 1), { disabled: i === steps().length - 1 }),
        iconButton('delete', 'Remove step', () => update(steps().filter((_, j) => j !== i), true), { disabled: steps().length === 1 })),
      actionForm(s, (a, structural) => update(steps().map((x, j) => (j === i ? a : x)), structural), ctx, true))),
    h('div.inline', {},
      button('Add step', () => update([...steps(), { type: 'hotkey', keys: [] }], true), '', { disabled: steps().length >= 50 }),
      button('Add wait', () => update([...steps(), { type: 'delay', ms: 200 }], true), '', { disabled: steps().length >= 50 })),
    switchRow('Stop at the first step that fails', cur.stopOnError !== false, (v) => {
      const { stopOnError, ...rest } = cur;
      cur = v ? rest : { ...rest, stopOnError: false };
      put(cur);
    }));
}

function toggleForm(action, put, ctx) {
  let cur = action;
  const branch = (key) => actionForm(cur[key] ?? { type: 'media', op: 'play_pause' }, (a, s) => { cur = { ...cur, [key]: a }; put(cur, s); }, ctx, true);
  const own = !cur.sense;
  return h('div', {},
    selectRow('Follows', cur.sense ?? '', [['mute', 'Whether the speakers are muted'], ['mic_mute', 'Whether the microphone is muted'], ['', 'Its own on / off state']],
      (v) => put(v ? { type: 'toggle', sense: v } : { type: 'toggle', on: { type: 'media', op: 'play_pause' }, off: { type: 'media', op: 'play_pause' } }, true),
      { k: 'sense', hint: own ? 'Each tap switches between the two actions below.' : 'The tile shows the PC’s real state, even when you mute with the keyboard.' }),
    own && h('fieldset.step', {}, h('legend', {}, 'When it is off, a tap does'), branch('on')),
    own && h('fieldset.step', {}, h('legend', {}, 'When it is on, a tap does'), branch('off')));
}
