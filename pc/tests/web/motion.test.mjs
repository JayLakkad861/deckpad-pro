// node --test tests/web/motion.test.mjs     (also run by pytest when node is installed: test_web.py)
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { difference } from '../../deckpad/companion/web/motion.js';

const box = (left, top, width = 100, height = 80) => ({ left, top, width, height });

test('what moved, came and went between two drawings of a page', () => {
  const before = new Map([['stays', box(0, 0)], ['moves', box(110, 0)], ['grows', box(0, 90)], ['goes', box(110, 90)]]);
  const after = new Map([['stays', box(0.2, 0)], ['moves', box(220, 90)], ['grows', box(0, 90, 200)], ['comes', box(110, 0)]]);
  assert.deepEqual(difference(before, after), { moved: [['moves', -110, -90, 1, 1], ['grows', 0, 0, 0.5, 1]], added: ['comes'], gone: ['goes'] });
});

test('a page without any size yet', () => {
  assert.deepEqual(difference(new Map([['a', box(0, 0, 0, 0)]]), new Map([['a', box(0, 0, 0, 0)]])), { moved: [], added: [], gone: [] });
});
