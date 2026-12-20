// The Profiles page: every profile as a card with a small picture of its first page.
import { S, edit, ensureLoaded, nameOf, openProfile, showOnPhone, watchers } from './deck.js';
import { miniDeck } from './face.js';
import { appsField, deleteProfile, duplicateProfile } from './inspector.js';
import { copyProfile } from './model.js';
import { api, button, dialog, emptyState, fill, glyph, guarded, h, iconButton, menu, skeleton, toast } from './ui.js';

const find = (id) => S.doc.cfg.profiles.find((p) => p.id === id);
const firstPage = (p) => p.pages.find((x) => !x.folder) ?? p.pages[0];
const empty = { id: '_', name: '', pages: [{ id: 'p1', name: 'Main', rows: 3, cols: 5, tiles: [] }] };

/** A profile that isn't in the deck yet, with ids of its own. */
function add(source, name) {
  const copy = copyProfile({ apps: [], ...source }, S.doc.cfg, name);
  edit(null, (c) => c.profiles.push(copy));
  return copy;
}

export const profiles = {
  async open(main, app, _, go) {
    const list = h('div', {}, skeleton(2, 'Loading the profiles'));
    this.go = go;
    this.list = list;
    main.replaceChildren(h('div.sheet.broad', {}, h('div.line', {}, h('div.grow', {}, h('h1', {}, 'Profiles'),
      h('p.status', {}, 'Each profile is a deck of its own, with its own pages. Choose one on the phone, or let the app in front choose.')),
    button([glyph('add', 18), 'New profile'], guarded(() => this.create()), 'primary')), list));
    await ensureLoaded(app);
    this.redraw = () => this.draw();
    watchers.add(this.redraw);
    this.draw();
  },
  close() { watchers.delete(this.redraw); },
  update(app) {
    const key = JSON.stringify(app.phones);
    if (key !== this.phones) { this.phones = key; this.draw(); }
  },
  draw() {
    const { cfg } = S.doc;
    fill(this.list, h('ul.profiles', {}, cfg.profiles.map((p) => this.card(p, cfg))));
  },
  card(p, cfg) {
    const on = S.app.phones.filter((x) => x.online);
    const shown = on.some((x) => x.profile === p.id);
    const normal = p.pages.filter((x) => !x.folder).length;
    const open = () => { openProfile(p.id); this.go('layout'); };
    const apps = p.apps ?? [];
    return h('li.card.profile-card', {},
      h('button.preview', { type: 'button', 'aria-label': `Edit ${nameOf(p)}`, 'data-k': `open-${p.id}`, onclick: open }, miniDeck(firstPage(p), cfg.deck, 296, p.pages)),
      h('div.line', {}, h('div.grow', {}, h('b.clip', { title: nameOf(p) }, nameOf(p)),
        h('p.hint', {}, `${normal} ${normal === 1 ? 'page' : 'pages'}${apps.length ? ` · with ${apps.join(', ')}` : ''}`)),
      iconButton('more', `Options for ${nameOf(p)}`, (e) => this.options(e.currentTarget, p, on.length), { 'aria-haspopup': 'menu', 'data-k': `more-${p.id}` })),
      h('div.tags', {}, cfg.activeProfile === p.id && h('span.tag', {}, 'Opens first'), shown && h('span.tag.on', {}, glyph('phone', 14), 'On the phone')));
  },
  options(anchor, p, phones) {
    menu(anchor, [
      ['Edit buttons', () => { openProfile(p.id); this.go('layout'); }],
      ['Show on the phone', guarded(() => showOnPhone(p)), { disabled: !phones }],
      ['Rename…', () => this.rename(p)],
      ['Open with PC apps…', () => this.apps(p)],
      ['Open first', () => edit(null, (c) => { c.activeProfile = p.id; }), { checked: S.doc.cfg.activeProfile === p.id }],
      ['Duplicate', () => { const c = duplicateProfile(p); toast(`“${nameOf(c)}” is added.`); }],
      null,
      ['Delete…', () => deleteProfile(p), { danger: true, disabled: S.doc.cfg.profiles.length === 1 }]]);
  },
  async rename(p) {
    const name = await dialog('Rename the profile', (close) => {
      const input = h('input', { id: 'pr-name', type: 'text', value: p.name, maxlength: 40, autofocus: true });
      return h('form', { onsubmit: (e) => { e.preventDefault(); if (input.value.trim()) close(input.value.trim()); } },
        h('label', { for: 'pr-name' }, 'Name'), input, h('div.actions', {}, button('Cancel', () => close()), h('button.primary', { type: 'submit' }, 'Rename')));
    });
    if (name) edit(null, () => { find(p.id).name = name; });
  },
  apps(p) {
    return dialog(`When to show “${nameOf(p)}”`, (close) => {
      const box = h('div');
      const draw = () => fill(box, appsField(find(p.id), (apps) => { edit(null, () => { find(p.id).apps = apps; }); draw(); }));
      draw();
      return [box, h('div.actions', {}, button('Done', () => close(), 'primary'))];
    });
  },
  async create() {
    const list = h('div.starters', {}, skeleton(4, 'Loading the starter decks'));
    const answer = dialog('New profile', (close) => {
      const option = (icon, name, about, picture, value) => h('button.starter', { type: 'button', onclick: () => close(value) },
        picture, h('span.line', {}, glyph(icon, 20), h('span.grow', {}, h('b', {}, name), h('span.hint', {}, about))));
      api('POST', 'library/templates.list', {}).then(({ templates }) => list.replaceChildren(
        ...templates.map((t) => option(t.icon, t.name, t.about, miniDeck(firstPage(t), S.doc.cfg.deck, 232, t.pages), t)),
        option('add', 'Empty', 'Start with a page without buttons', miniDeck(empty.pages[0], S.doc.cfg.deck, 232), { ...empty, name: 'New profile' })),
      (e) => list.replaceChildren(emptyState('warning', 'The starter decks can’t be loaded', e.message)));
      return [h('p.hint', {}, 'Start with a ready-made deck or an empty one. You can change everything later.'), list];
    }, 'large');
    const t = await answer;
    if (!t) return;
    const p = add(t, t.name);
    openProfile(p.id);
    this.go('layout');
    toast(t.note ?? `“${t.name}” is added.`, '', t.note && { label: 'OK', run: () => {} });
  },
};
