// node --test tests/web/clean.test.mjs     (also run by pytest when node is installed: test_web.py)
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { cleanIcon, cleanLook } from '../../deckpad/companion/web/clean.js';

const pack = JSON.parse(readFileSync(new URL('../../deckpad/companion/web/icons.json', import.meta.url), 'utf8'));
const deck = () => ({ deck: { tileStyle: 'neumorphic', glow: true, haptics: false, backdrop: { type: 'image', image: 'img:a.png', dim: 0.5 },
  theme: { mode: 'light', accent: 'mint', custom: { tile: '#123456' } } },
profiles: [{ id: 'a', pages: [{ id: 'p', rows: 1, cols: 3, tiles: [
  { id: 't1', row: 0, col: 0, label: 'Mic', icon: '🎙', bg: '#00695C', bg2: '#000000', fg: '#FFFFFF', radius: 3, iconScale: 0.8, bold: true, onLabel: 'Off', onIcon: '🚫', onBg: '#B71C1C',
    action: { type: 'toggle', sense: 'mic_mute' } },
  { id: 't2', row: 0, col: 1, label: 'Steam', icon: 'img:0123.png', bg: '#111111', action: { type: 'launch', path: 'steam.exe' } },
  { id: 't3', row: 0, col: 2, label: 'CPU', icon: '', widget: { type: 'gauge', metric: 'cpu.usage', warn: 70, color: '#FF0000' } }] }] }] });

test('only the look changes', () => {
  const cfg = deck();
  cleanLook(cfg);
  const [mic, steam, cpu] = cfg.profiles[0].pages[0].tiles;
  assert.deepEqual(mic, { id: 't1', row: 0, col: 0, label: 'Mic', icon: 'mi:mic', bg: '', bg2: '', fg: '', bold: true, onLabel: 'Off', onIcon: 'mi:mic_off', onBg: '',
    action: { type: 'toggle', sense: 'mic_mute' } });
  assert.equal(steam.icon, 'img:0123.png');
  assert.deepEqual(cpu.widget, { type: 'gauge', metric: 'cpu.usage', warn: 70 });
  assert.equal(cfg.deck.haptics, false);
  assert.deepEqual(cfg.deck.backdrop, { type: 'theme', image: 'img:a.png', dim: 0.5 });
  assert.deepEqual(cfg.deck.theme, { mode: 'dark', accent: 'blue', custom: { tile: '#123456' } });
  const once = JSON.stringify(cfg);
  cleanLook(cfg);
  assert.equal(JSON.stringify(cfg), once);
});

test('every emoji of the icon list gets a built-in icon, short texts stay', () => {
  for (const type of [undefined, 'launch', 'multi', 'script', 'some.plugin']) {
    for (const x of [...pack.emoji, '🦊', '🇮🇳']) {
      const icon = cleanIcon(x, type && { type });
      assert.ok(pack.icons[icon.slice(3)], `${x} became ${icon}`);
    }
  }
  for (const x of ['', 'A1', '42', 'OK', 'ß', 'mi:star', 'img:x.png']) assert.equal(cleanIcon(x), x);
});
