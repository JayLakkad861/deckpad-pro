// The Phones, Plugins, Log and Settings pages.
import { isDirty, reload as reloadDeck } from './deck.js';
import { api, areaRow, button, confirmBox, dialog, download, fill, guarded, h, numberRow, pickFile, selectRow, switchRow, textRow, toast } from './ui.js';

const ago = (s) => {
  const m = Math.round((Date.now() / 1000 - s) / 60);
  return m < 1 ? 'just now' : m < 60 ? `${m} min ago` : m < 2880 ? `${Math.round(m / 60)} h ago` : new Date(s * 1000).toLocaleDateString();
};
const openOnPc = (what) => guarded(() => api('POST', 'open', { what }));
const sheet = (title, ...kids) => h('div.sheet', {}, h('h1', {}, title), kids);

// ---- phones -------------------------------------------------------------------------------
export const phones = {
  pairing: null,
  open(main, app) {
    this.status = h('p.status');
    this.list = h('div');
    this.box = h('div');
    main.replaceChildren(sheet('Phones', this.status, this.list, this.box));
    this.known = null;
    this.update(app);
  },
  update(app) {
    this.app = app;
    this.status.textContent = `USB: ${app.usb === 'off' ? 'switched off in Settings' : app.usb}. ${app.settings.lan_enabled ? 'Wi-Fi: allowed.' : 'Wi-Fi: off.'}`;
    const key = JSON.stringify(app.phones);
    if (key !== this.known) {
      if (this.known && this.pairing && app.pairing === 0) {
        const old = JSON.parse(this.known).map((p) => p.id + p.created);
        const fresh = app.phones.find((p) => !old.includes(p.id + p.created));
        if (fresh) { toast(`Paired with ${fresh.name}.`); this.pairing = null; }
      }
      this.known = key;
      fill(this.list, app.phones.length ? h('ul.cards', {}, app.phones.map((p) => h('li.card.line', {},
        h(`span.dot${p.online ? '.on' : ''}`), h('div.grow', {}, h('b', {}, p.name), h('p.hint', {}, p.online ? 'Connected' : `Last connected ${ago(p.lastSeen)}`)),
        button('Unpair', guarded(async () => {
          if (!(await confirmBox(`Unpair ${p.name}?`, 'It can’t control this PC any more until you pair it again.', 'Unpair', true))) return;
          await api('DELETE', `phones/${encodeURIComponent(p.id)}`);
          toast(`${p.name} is unpaired.`);
        }), 'danger')))) : h('p', {}, 'No phone is paired yet. Plug the phone in with USB debugging on, then pair it.'));
    }
    if (this.pairing && app.pairing === 0 && Date.now() > this.pairing.until - 1000) this.pairing = null;
    this.drawPairing(app);
  },
  async pair() {
    const r = await api('POST', 'pair');
    this.pairing = { ...r, until: Date.now() + r.seconds * 1000 };
    this.drawPairing(this.app);
  },
  async install() {
    this.installing = true;
    this.drawPairing(this.app);
    try {
      await api('POST', 'phone-app');
      toast('DeckPad is installed on the phone.');
    } finally {
      this.installing = false;
      this.drawPairing(this.app);
    }
  },
  drawPairing(app) {
    const p = this.pairing;
    if (!p) {
      fill(this.box, h('div.inline', {}, button('Pair a phone', guarded(() => this.pair()), 'primary', { 'data-k': 'pair' }),
        app?.phoneApp && button('Install the app on the phone', guarded(() => this.install()), '', { 'data-k': 'install', disabled: !!this.installing })),
      this.installing ? h('p.hint', { role: 'status' }, 'Installing… Keep the phone unlocked and allow it there if it asks.')
        : app?.phoneApp && h('p.hint', {}, 'Installs or updates DeckPad on the phone that is plugged in. Pairing is kept.'));
      return;
    }
    const left = h('p.hint', {}, `The code works for ${Math.max(0, Math.round((p.until - Date.now()) / 1000))} more seconds.`);
    fill(this.box, h('div.card.pair', {},
      h('img', { alt: 'Pairing QR code', src: `data:image/png;base64,${p.qr}` }),
      h('div', {}, h('p', {}, 'In DeckPad on the phone, tap ', h('b', {}, 'Scan QR code'), '. Or enter this code by hand:'),
        h('p.code', {}, p.code), h('p.hint', {}, `Address ${p.hosts.join(' or ')}, port ${p.port}`),
        h('p.hint', {}, 'Fingerprint ', h('code', {}, p.fingerprint.match(/.{4}/g).join(' '))), left,
        button('Stop pairing', guarded(async () => { await api('DELETE', 'pair'); this.pairing = null; this.drawPairing(this.app); }), '', { 'data-k': 'stop' }))));
  },
};

// ---- plugins ------------------------------------------------------------------------------
export const plugins = {
  async open(main) {
    this.list = h('div');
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
      p.error && h('p.error', { role: 'alert' }, p.error, ' The Log page has the details.'),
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
    this.view = h('div.log', { tabindex: 0, 'aria-label': 'Log' });
    main.replaceChildren(h('div.sheet.full', {}, h('h1', {}, 'Log'), h('div.inline', {},
      h('input', { type: 'search', placeholder: 'Filter', 'aria-label': 'Filter the log', value: this.query, oninput: (e) => { this.query = e.target.value; this.draw(); } }),
      (() => {
        const s = h('select', { 'aria-label': 'Show', onchange: (e) => { this.min = Number(e.target.value); this.draw(); } },
          h('option', { value: 0 }, 'Everything'), h('option', { value: 2 }, 'Warnings and errors'), h('option', { value: 3 }, 'Errors only'));
        s.value = this.min;
        return s;
      })(),
      button('Open the file', openOnPc('log'))), this.view));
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
      if (r.text || r.restarted) this.draw();
    } finally { this.busy = false; }
  },
  draw() {
    const q = this.query.trim().toLowerCase();
    const end = this.view.scrollHeight - this.view.scrollTop - this.view.clientHeight < 40;
    const rows = this.entries.filter((e) => (RANK[e.level] ?? 1) >= this.min && (!q || `${e.from} ${e.text}`.toLowerCase().includes(q)));
    this.view.replaceChildren(...(rows.length ? rows.map((e) => h(`div.${e.level.toLowerCase()}`, {}, h('time', { title: e.day }, e.time), h('span.from', {}, e.from), h('span.text', {}, e.text)))
      : [h('p.hint', {}, 'Nothing matches.')]));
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
        }))),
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
          if (isDirty() && !(await confirmBox('Install now?', 'You have unsaved changes on the Deck page. They will be lost.', 'Install', true))) return;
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

async function restore() {
  const file = await pickFile('.zip');
  if (!file) return;
  const d = await api('POST', 'backup/check', file);
  const runs = [d.scripts && `${d.scripts} script${d.scripts > 1 ? 's' : ''}`, d.launches && `${d.launches} button${d.launches > 1 ? 's' : ''} that start${d.launches > 1 ? '' : 's'} a program`].filter(Boolean).join(' and ');
  const mode = await dialog('Use this backup?', (close) => [
    h('p', {}, `${d.profiles.length === 1 ? 'Profile' : 'Profiles'} ${d.profiles.join(', ')} with ${d.tiles} buttons and ${d.icons} pictures.`),
    runs && h('p.warn', {}, `It contains ${runs}. If it isn’t your own backup, look at those buttons before you press them.`),
    d.plugins.length > 0 && h('p', {}, `It uses these plugins: ${d.plugins.join(', ')}.`),
    isDirty() && h('p.warn', {}, 'You have unsaved changes on the Deck page. They will be lost.'),
    h('div.actions', {}, button('Cancel', () => close()), button('Replace my whole deck', () => close('replace'), 'danger'), button('Add its profiles', () => close('add'), 'primary'))]);
  if (!mode) return;
  await api('POST', `backup/restore?mode=${mode}`, file);
  await reloadDeck();
  toast(mode === 'add' ? 'The profiles were added.' : 'Your deck was replaced by the backup.');
}
