// The Devices page: which phones are paired and connected, pairing a new one, installing the app on it.
import { api, button, confirmBox, emptyState, fill, glyph, guarded, h, iconButton, menu, toast } from './ui.js';

const ago = (s) => {
  const m = Math.round((Date.now() / 1000 - s) / 60);
  return m < 1 ? 'just now' : m < 60 ? `${m} min ago` : m < 2880 ? `${Math.round(m / 60)} h ago` : new Date(s * 1000).toLocaleDateString();
};

export const devices = {
  pairing: null,
  open(main, app) {
    this.status = h('div.facts');
    this.list = h('div');
    this.box = h('div');
    main.replaceChildren(h('div.sheet', {}, h('h1', {}, 'Devices'), this.status, this.list, this.box));
    this.known = null;
    this.update(app);
  },
  close() { this.box = null; },
  update(app) {
    this.app = app;
    const usb = app.usb === 'off' ? 'Switched off in Settings' : app.usb;
    const fact = (icon, name, text) => h('div.fact', {}, glyph(icon, 20), h('div', {}, h('b', {}, name), h('p.hint', {}, text)));
    fill(this.status, fact('phone', 'USB', usb), fact('wifi', 'Wi-Fi', app.settings.lan_enabled ? 'Allowed' : 'Off. Switch it on in Settings to use the phone without a cable.'));
    const key = JSON.stringify(app.phones);
    if (key !== this.known) {
      if (this.known && this.pairing && app.pairing === 0) {
        const old = JSON.parse(this.known).map((p) => p.id + p.created);
        const fresh = app.phones.find((p) => !old.includes(p.id + p.created));
        if (fresh) { toast(`Paired with ${fresh.name}.`); this.pairing = null; }
      }
      this.known = key;
      fill(this.list, app.phones.length ? h('ul.cards', {}, app.phones.map((p) => this.card(p)))
        : emptyState('phone', 'No phone is paired yet', 'Plug the phone in with USB debugging on, install the app on it, then pair it.'));
    }
    if (this.pairing && app.pairing === 0 && Date.now() > this.pairing.until - 1000) this.pairing = null;
    this.draw();
  },
  card(p) {
    const how = { usb: 'Connected over USB', wifi: 'Connected over Wi-Fi' }[p.link] ?? 'Connected';
    const unpair = guarded(async () => {
      if (!(await confirmBox(`Unpair ${p.name}?`, 'It can’t control this PC any more until you pair it again.', 'Unpair', true))) return;
      await api('DELETE', `phones/${encodeURIComponent(p.id)}`);
      toast(`${p.name} is unpaired.`);
    });
    return h('li.card.line', {}, h('span.badge.small', {}, glyph('phone', 22)),
      h('div.grow', {}, h('b', {}, p.name), h(`p.state${p.online ? '.on' : ''}`, {}, h(`span.dot${p.online ? '.on' : ''}`), p.online ? how : `Last connected ${ago(p.lastSeen)}`)),
      iconButton('more', `Options for ${p.name}`, (e) => menu(e.currentTarget, [['Unpair…', unpair, { danger: true }]]), { 'aria-haspopup': 'menu', 'data-k': `more-${p.id}` }));
  },
  async pair() {
    const r = await api('POST', 'pair');
    this.pairing = { ...r, until: Date.now() + r.seconds * 1000 };
    this.draw();
  },
  async install() {
    this.installing = true;
    this.draw();
    try {
      await api('POST', 'phone-app');
      toast('DeckPad is installed on the phone.');
    } finally {
      this.installing = false;
      this.draw();
    }
  },
  draw() {
    const { app, pairing: p } = this;
    if (!this.box) return;                // another page is open by now
    if (!p) {
      fill(this.box, h('div.inline', {}, button('Pair a phone', guarded(() => this.pair()), 'primary', { 'data-k': 'pair' }),
        app.phoneApp && button(this.installing ? 'Installing…' : 'Install the app on the phone', guarded(() => this.install()), '', { 'data-k': 'install', disabled: !!this.installing })),
      this.installing ? h('p.hint', { role: 'status' }, 'Keep the phone unlocked and allow it there if it asks.')
        : app.phoneApp && h('p.hint', {}, 'Installs or updates DeckPad on the phone that is plugged in. Pairing is kept.'));
      return;
    }
    fill(this.box, h('div.card.pair', {},
      h('img', { alt: 'Pairing QR code', src: `data:image/png;base64,${p.qr}`, width: 220, height: 220 }),
      h('div', {}, h('h2', {}, 'Pair a phone'), h('p', {}, 'In DeckPad on the phone, tap ', h('b', {}, 'Scan QR code'), '. Or enter this code by hand:'),
        h('p.code', {}, p.code), h('p.hint', {}, `Address ${p.hosts.join(' or ')}, port ${p.port}`),
        h('p.hint', {}, 'Fingerprint ', h('code', {}, p.fingerprint.match(/.{4}/g).join(' '))),
        h('p.hint', {}, `The code works for ${Math.max(0, Math.round((p.until - Date.now()) / 1000))} more seconds.`),
        button('Stop pairing', guarded(async () => { await api('DELETE', 'pair'); this.pairing = null; this.draw(); }), '', { 'data-k': 'stop' }))));
  },
};
