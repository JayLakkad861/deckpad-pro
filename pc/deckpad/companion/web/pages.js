// The Plugins, Logs and Settings pages.
import { isDirty, reload as reloadDeck } from './deck.js';
import { pickFile as pickOnPc } from './picker.js';
import { CHOICES, choice, choose } from './themes.js';
import { api, areaRow, button, chips, confirmBox, dialog, download, emptyState, fill, guarded, h, iconButton, numberRow, pickFile, searchBox, selectRow, skeleton, switchRow, textRow, toast } from './ui.js';

const openOnPc = (what) => guarded(() => api('POST', 'open', { what }));
const sheet = (title, ...kids) => h('div.sheet', {}, h('h1', {}, title), kids);

// ---- plugins ------------------------------------------------------------------------------
export const plugins = {
  async open(main) {
    this.list = h('div', {}, skeleton(3, 'Loading the plugins'));
    main.replaceChildren(sheet('Plugins',
      h('p.status', {}, 'Plugins add actions and live values. A plugin that is on shows up in the action list here and on the phone.'),
      h('div.inline', {}, button('New plugin', guarded(async () => {
        this.draw(await api('POST', 'plugins/new'));
        toast('Created a plugin file you can edit. Switch it on to try it.');
      })), button('Open plugins folder', openOnPc('plugins')), button('Reload', guarded(async () => {
        this.draw(await api('POST', 'plugins/reload'));
        toast('Plugins reloaded.');
      }))), this.list));
    this.draw(await api('GET', 'plugins'));
  },
  update() {},
  draw({ plugins: all }) {
    const order = [...all].sort((a, b) => a.bundled - b.bundled || a.name.localeCompare(b.name));
    fill(this.list, h('ul.cards', {}, order.map((p) => this.card(p))));
  },
  card(p) {
    const put = async (body) => this.draw(await api('PUT', `plugins/${encodeURIComponent(p.id)}`, body));
    const id = `pl-${p.id.replace(/\W/g, '')}`;
    const toggle = h('input.toggle', { id, type: 'checkbox', role: 'switch', checked: p.enabled, disabled: !p.usable, 'data-k': id, 'aria-label': `${p.name} on`,
      onchange: async (e) => {
        const on = e.target.checked;
        try {
          if (on && !p.bundled && !(await confirmBox(`Switch on ${p.name}?`,
            'A plugin is a program: it can do anything on this PC that you can. Only switch on plugins you wrote or trust.', 'Switch on'))) { e.target.checked = false; return; }
          await put({ enabled: on });
        } catch (err) { e.target.checked = !on; toast(err.message, 'error'); }
      } });
    return h('li.card', {},
      h('div.line', {}, h('div.grow', {}, h('b', {}, p.name), ' ', h('span.tag', {}, p.bundled ? 'Built in' : `Yours: ${p.file.split(/[\\/]/).pop()}`),
        p.description && h('p', {}, p.description)), toggle),
      p.error && h('p.error', { role: 'alert' }, p.error, ' The Logs page has the details.'),
      p.loaded && p.actions.length > 0 && h('p.hint', {}, `Actions: ${p.actions.join(', ')}`),
      p.loaded && p.metrics.length > 0 && h('p.hint', {}, `Live values: ${p.metrics.join(', ')}`),
      p.loaded && p.settings.length > 0 && this.settings(p, put));
  },
  settings(p, put) {
    const values = { ...p.values };
    for (const f of p.settings) if (f.kind === 'secret') values[f.key] = null;      // null = keep what is saved
    const set = (k) => (v) => { values[k] = v; };
    return h('form.settings', { onsubmit: guarded(async (e) => { e.preventDefault(); await put({ settings: values }); toast(`${p.name} settings saved.`); }) },
      p.settings.map((f) => {
        const o = { hint: f.hint, k: `${p.id}.${f.key}` };
        switch (f.kind) {
          case 'switch': return switchRow(f.label, values[f.key], set(f.key), o);
          case 'number': return numberRow(f.label, values[f.key], set(f.key), { ...o, min: f.min, max: f.max, step: 'any' });
          case 'choice': return selectRow(f.label, values[f.key], f.options, set(f.key), o);
          case 'multiline': return areaRow(f.label, values[f.key], set(f.key), o);
          case 'secret': return textRow(f.label, '', set(f.key), { ...o, type: 'password', placeholder: p.values[f.key] ? 'Saved. Type to replace it.' : '' });
          default: return textRow(f.label, values[f.key], set(f.key), o);
        }
      }), h('button', { type: 'submit' }, 'Save settings'));
  },
};

// ---- log ----------------------------------------------------------------------------------
const LINE = /^(\d{4}-\d\d-\d\d) (\d\d:\d\d:\d\d),\d+ (\w+)\s+([\w.]+): (.*)$/;
const RANK = { DEBUG: 0, INFO: 1, WARNING: 2, ERROR: 3, CRITICAL: 3 };
export const logPage = {
  async open(main) {
    Object.assign(this, { pos: '', entries: [], min: this.min ?? 0, query: this.query ?? '' });
    this.view = h('div.log', { tabindex: 0, role: 'log', 'aria-live': 'off', 'aria-label': 'Log' }, skeleton(8, 'Loading the log'));
    const bar = h('div');
    const draw = () => bar.replaceChildren(chips([[0, 'Everything'], [2, 'Warnings and errors'], [3, 'Errors only']], this.min, (v) => { this.min = v; draw(); this.draw(); }, 'Show'));
    draw();
    main.replaceChildren(h('div.sheet.full', {}, h('h1', {}, 'Logs'), h('p.status', {}, 'What DeckPad did on this PC. Useful when a button doesn’t do what you expect.'),
      h('div.inline', {}, searchBox('Search the log', this.query, (v) => { this.query = v; this.draw(); }), bar, h('span.grow'), button('Open the file', openOnPc('log'))), this.view));
    await this.tick();
  },
  update() { return this.tick(); },
  async tick() {
    if (this.busy) return;
    this.busy = true;
    try {
      const view = this.view;
      const r = await api('GET', `log?pos=${this.pos}`);
      if (view !== this.view) return;               // the page was reopened meanwhile
      if (r.restarted) this.entries = [];
      this.pos = r.pos;
      for (const text of r.text.split(/\r?\n/)) {
        const m = LINE.exec(text);
        if (m) this.entries.push({ day: m[1], time: m[2], level: m[3], from: m[4].replace(/^deckpad\./, ''), text: m[5] });
        else if (text && this.entries.length) this.entries.at(-1).text += `\n${text}`;     // a traceback belongs to its line
      }
      this.entries = this.entries.slice(-3000);
      if (r.text || r.restarted || this.view.querySelector('.skeleton')) this.draw();
    } finally { this.busy = false; }
  },
  draw() {
    const q = this.query.trim().toLowerCase();
    const end = this.view.scrollHeight - this.view.scrollTop - this.view.clientHeight < 40;
    const rows = this.entries.filter((e) => (RANK[e.level] ?? 1) >= this.min && (!q || `${e.from} ${e.text}`.toLowerCase().includes(q)));
    this.view.replaceChildren(...(rows.length ? rows.map((e) => h(`div.${e.level.toLowerCase()}`, {}, h('time', { title: e.day }, e.time), h('span.from', {}, e.from), h('span.text', {}, e.text)))
      : [emptyState('terminal', this.entries.length ? 'Nothing matches' : 'The log is empty', this.entries.length ? 'Try another word, or show everything.' : 'New lines appear here by themselves.')]));
    if (end) this.view.scrollTop = this.view.scrollHeight;
  },
};

// ---- settings -----------------------------------------------------------------------------
export const settings = {
  open(main, app) {
    const s = app.settings;
    const put = async (values) => { Object.assign(s, await api('PUT', 'settings', values)); };
    const now = (key) => async (v, e) => {
      try { await put({ [key]: v }); toast('Saved.'); } catch (err) { toast(err.message, 'error'); this.open(main, { ...app, settings: s }); }
      return e;
    };
    const form = { ...s };
    main.replaceChildren(sheet('Settings',
      h('section', {}, h('h2', {}, 'General'),
        app.autostart.supported && switchRow('Start with Windows', app.autostart.enabled, guarded(async (v) => {
          app.autostart.enabled = (await api('PUT', 'autostart', { enabled: v })).enabled;
          toast(v ? 'DeckPad starts when you sign in.' : 'DeckPad no longer starts by itself.');
        })),
        h('span.field-label', {}, 'Colours of this window'),
        (() => {
          const box = h('div');
          const draw = () => fill(box, chips(CHOICES, choice(), (v) => { choose(v); draw(); }, 'Colours of this window'));
          draw();
          return box;
        })(),
        h('p.hint', {}, '“Same as the phone” follows the theme and accent of your deck. Change those in the layout editor under Style.')),
      app.update && h('section', {}, h('h2', {}, 'Updates'), this.updates(app, s, now)),
      h('section', {}, h('h2', {}, 'Connection'),
        switchRow('Connect over USB', s.adb_reverse, now('adb_reverse')),
        switchRow('Allow Wi-Fi', s.lan_enabled, now('lan_enabled'), { hint: 'Lets paired phones connect over your home network, encrypted. Windows may ask about the firewall. To use it, pair the phone again after switching this on.' }),
        switchRow('Phones may edit the deck', s.phone_edit, now('phone_edit'), { hint: 'Whoever edits the deck decides what its buttons run on this PC. Switch this off if other people use the phone.' }),
        h('form', { onsubmit: guarded(async (e) => {
          e.preventDefault();
          const moved = form.port !== s.port;
          if (moved && !(await confirmBox('Change the port?', 'Phones remember the old port, so you have to pair them again.', 'Change port'))) return;
          const { port, adb_path, vitals_interval_ms, lhm_url } = form;
          await put({ port, adb_path, vitals_interval_ms, lhm_url });
          toast('Saved.');
        }) },
        numberRow('Port', s.port, (v) => { form.port = v; }, { min: 1024, max: 65535 }),
        textRow('Path to adb', s.adb_path, (v) => { form.adb_path = v.trim().replace(/^"(.*)"$/, '$1'); }, { hint: 'Only needed when USB shows “adb not found”. The file adb.exe or the folder it is in.' }),
        h('h2', {}, 'PC vitals'),
        numberRow('Measure every (milliseconds)', s.vitals_interval_ms, (v) => { form.vitals_interval_ms = v; }, { min: 250, max: 10000, hint: 'Only while a phone shows live values.' }),
        textRow('LibreHardwareMonitor address', s.lhm_url, (v) => { form.lhm_url = v.trim(); }, { hint: 'For CPU temperature. In LibreHardwareMonitor, switch on Options > Remote Web Server.' }),
        h('button.primary', { type: 'submit' }, 'Save'))),
      h('section', {}, h('h2', {}, 'Folders'),
        folderList('Extra places to look for apps', 'For portable programs that have no entry in the Start menu.', s.app_folders, (app_folders) => put({ app_folders }), 'None yet.'),
        folderList('Folders the phone may browse', 'The file picker on the phone shows these folders and what is in them, nothing else. This window can open every folder.',
          s.browse_folders, (browse_folders) => put({ browse_folders }), 'None. The phone can’t browse this PC.', KNOWN)),
      h('section', {}, h('h2', {}, 'Backup'),
        h('p.hint', {}, 'A backup holds all profiles, the style and your pictures, but no paired phones or plugin settings. Before you share one, check that no button contains something private, such as a key in a web request.'),
        h('div.inline', {}, button('Save a backup', guarded(async () => {
          download(await api('GET', 'backup', undefined, 'blob'), `deckpad-${new Date().toLocaleDateString('sv')}.zip`);
        })), button('Restore or import…', guarded(restore)))),
      h('section', {}, h('h2', {}, 'Files'),
        h('div.inline', {}, button('Open the data folder', openOnPc('data')), button('Open config.json', openOnPc('config')))),
      h('p.hint', {}, `DeckPad Pro ${app.version} on ${app.pc}`)));
  },
  updates(app, s, now) {
    const box = h('div');
    const draw = (u, checked) => {
      const a = u.available;
      fill(box, a ? h('div.card', {}, h('b', {}, `Version ${a.version} is available`), a.notes && h('p.notes', {}, a.notes),
        u.canInstall ? button('Install and restart', guarded(async () => {
          if (isDirty() && !(await confirmBox('Install now?', 'You have unsaved changes in the layout editor. They will be lost.', 'Install', true))) return;
          toast('Downloading. DeckPad restarts by itself when it is done.');
          await api('POST', 'update/install');
        }), 'primary') : h('p.hint', {}, `Download it from ${u.page}`))
        : h('p.hint', {}, checked ? `${app.version} is the newest version.` : `You have version ${app.version}.`));
    };
    draw(app.update);
    return [switchRow('Look for updates once a day', s.update_check, now('update_check'), { hint: 'Asks GitHub whether there is a new version. Apart from your own buttons and plugins, DeckPad uses the internet for nothing else.' }),
      box, button('Check now', guarded(async () => draw(await api('POST', 'update/check'), true)))];
  },
  update() {},
};

const KNOWN = [['desktop', 'Desktop'], ['documents', 'Documents'], ['downloads', 'Downloads'], ['program_files', 'Program Files'], ['program_files_x86', 'Program Files (x86)']];

/** A list of folders with Remove and Add. known = names that stand for a Windows folder. */
function folderList(title, hint, folders, save, none, known = []) {
  const box = h('div.row');
  let list = folders;
  const draw = () => {
    const change = guarded(async (next) => { await save(next); list = next; draw(); });
    const rest = known.filter(([id]) => !list.includes(id));
    fill(box, h('h3', {}, title), h('p.hint', {}, hint),
      list.length ? list.map((f) => { const name = known.find(([id]) => id === f)?.[1] ?? f;
        return h('div.chosen.slim', {}, h('span.grow.clip', { title: name }, name), iconButton('close', `Remove ${name}`, () => change(list.filter((x) => x !== f)))); })
        : h('p', {}, none),
      h('div.inline', {}, button('Add a folder…', guarded(async () => {
        const path = await pickOnPc({ folder: true });
        if (path && !list.includes(path)) await change([...list, path]);
      })), rest.map(([id, name]) => button(`+ ${name}`, () => change([...list, id]), 'quiet'))));
  };
  draw();
  return box;
}

async function restore() {
  const file = await pickFile('.zip');
  if (!file) return;
  const d = await api('POST', 'backup/check', file);
  const runs = [d.scripts && `${d.scripts} script${d.scripts > 1 ? 's' : ''}`, d.launches && `${d.launches} button${d.launches > 1 ? 's' : ''} that start${d.launches > 1 ? '' : 's'} a program`].filter(Boolean).join(' and ');
  const mode = await dialog('Use this backup?', (close) => [
    h('p', {}, `${d.profiles.length === 1 ? 'Profile' : 'Profiles'} ${d.profiles.join(', ')} with ${d.tiles} buttons and ${d.icons} pictures.`),
    runs && h('p.warn', {}, `It contains ${runs}. If it isn’t your own backup, look at those buttons before you press them.`),
    d.plugins.length > 0 && h('p', {}, `It uses these plugins: ${d.plugins.join(', ')}.`),
    isDirty() && h('p.warn', {}, 'You have unsaved changes in the layout editor. They will be lost.'),
    h('div.actions', {}, button('Cancel', () => close()), button('Replace my whole deck', () => close('replace'), 'danger'), button('Add its profiles', () => close('add'), 'primary'))]);
  if (!mode) return;
  await api('POST', `backup/restore?mode=${mode}`, file);
  await reloadDeck();
  toast(mode === 'add' ? 'The profiles were added.' : 'Your deck was replaced by the backup.');
}
