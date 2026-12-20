// node --test tests/web/look.test.mjs     (also run by pytest when node is installed: test_web.py)
import assert from 'node:assert/strict';
import { test } from 'node:test';
import * as L from '../../deckpad/companion/web/look.js';
import * as S from '../../deckpad/companion/web/search.js';

test('the window follows the theme of the deck', () => {
  assert.equal(L.windowTheme({ mode: 'dark' }).palette, 'dark');
  assert.equal(L.windowTheme({ mode: 'amoled' }).palette, 'amoled');
  assert.equal(L.windowTheme({ mode: 'light' }).palette, 'light');
  assert.equal(L.windowTheme({ mode: 'dynamic' }).palette, 'dark');
  assert.equal(L.windowTheme({ mode: 'light' }, 'dark').palette, 'dark');
  assert.equal(L.windowTheme(undefined).palette, 'dark');
});

test('every accent can be read in every palette', () => {
  const surface = { dark: '#2A323E', amoled: '#20262F', light: '#DCE2EA' };
  for (const palette of ['dark', 'amoled', 'light']) {
    for (const accent of ['', ...L.ACCENTS.map((a) => a[0])]) {
      const t = L.windowTheme({ mode: 'dark', accent }, palette);
      assert.ok(L.contrast(L.parse(t.accent), L.parse(surface[palette])) >= 4.5, `${palette} ${accent}`);
      assert.ok(L.contrast(L.parse(t.onAccent), L.parse(t.accent)) >= 4.5, `on ${palette} ${accent}`);
    }
  }
  // A colour of one's own that can't be read is replaced.
  const odd = L.windowTheme({ mode: 'custom', custom: { background: '#000000', accent: '#101010' } });
  assert.equal(odd.accent, '#6cb6ff');
});

test('a warning for labels nobody can read', () => {
  const deck = { theme: { mode: 'dark' }, tileStyle: 'flat', backdrop: { type: 'theme' } };
  assert.equal(L.hardToRead({ bg: '#FFFFFF', fg: '#FFFF00' }, deck), true);
  assert.equal(L.hardToRead({ bg: '#1565C0', fg: '#FFFFFF' }, deck), false);
  assert.equal(L.hardToRead({}, deck), false);
});

const apps = [{ name: 'Visual Studio Code', kind: 'desktop', used: 5, fav: true }, { name: 'Éditeur', kind: 'store' }, { name: '7-Zip', kind: 'desktop', used: 9 },
  { name: 'Steam', kind: 'desktop', game: true, publisher: 'Valve' }];
const names = (q, f) => S.findApps(apps, q, f).map((a) => a.name);
test('finding apps', () => {
  assert.deepEqual(names(''), ['Éditeur', 'Steam', 'Visual Studio Code', '7-Zip']);
  assert.deepEqual(names('vsc'), ['Visual Studio Code']);
  assert.deepEqual(names('edit'), ['Éditeur']);
  assert.deepEqual(names('staem'), ['Steam']);
  assert.deepEqual(names('valve'), ['Steam']);
  assert.deepEqual(names('', 'recent'), ['7-Zip', 'Visual Studio Code']);
  assert.deepEqual(names('', 'favorites'), ['Visual Studio Code']);
  assert.deepEqual(names('', 'games'), ['Steam']);
  assert.deepEqual(names('nothing here'), []);
});

test('web addresses', () => {
  assert.equal(S.webAddress('github.com'), 'https://github.com');
  assert.equal(S.webAddress('localhost:3000'), 'https://localhost:3000');
  assert.equal(S.webAddress('ms-settings:sound'), 'ms-settings:sound');
  for (const bad of ['', 'two words', 'javascript:alert(1)', 'file:///c:/x', 'hello']) assert.equal(S.webAddress(bad), null, bad);
  assert.equal(S.siteName('https://www.github.com/a?b'), 'github.com');
  assert.equal(S.baseName('C:\\Games\\play.exe'), 'play.exe');
});
