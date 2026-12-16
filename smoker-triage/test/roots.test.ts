import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { insideRoots, makeRoots, resolveIn, Roots } from '../src/roots.js';

let tmp: string;
let roots: Roots;
beforeEach(() => {
  tmp = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), 'roots-')));
  for (const d of ['session', 'source', 'source2', 'input', 'outside']) fs.mkdirSync(path.join(tmp, d));
  fs.writeFileSync(path.join(tmp, 'source', 'a.txt'), 'x');
  fs.writeFileSync(path.join(tmp, 'outside', 'secret.txt'), 'x');
  roots = makeRoots(path.join(tmp, 'session'), path.join(tmp, 'source'), path.join(tmp, 'input'));
});
afterEach(() => fs.rmSync(tmp, { recursive: true, force: true }));

describe('insideRoots', () => {
  it('a file in the source root is inside', () => {
    expect(insideRoots(roots, path.join(tmp, 'source', 'a.txt'), tmp)).toBe(true);
    expect(insideRoots(roots, 'source/a.txt', tmp)).toBe(true);
    expect(insideRoots(roots, path.join(tmp, 'source', 'new', 'b.txt'), tmp)).toBe(true);
  });
  it('dot-dot out of the root is outside', () => {
    expect(insideRoots(roots, path.join(tmp, 'source', '..', 'x'), tmp)).toBe(false);
    expect(insideRoots(roots, 'source/../../.ssh/id_rsa', tmp)).toBe(false);
  });
  it('a link out of the root is outside', () => {
    fs.symlinkSync(path.join(tmp, 'outside'), path.join(tmp, 'session', 'link'), 'junction'); // a junction on Windows needs no extra right; the type is ignored elsewhere
    expect(insideRoots(roots, path.join(tmp, 'session', 'link', 'secret.txt'), tmp)).toBe(false);
    expect(insideRoots(roots, path.join(tmp, 'session', 'link', 'later.txt'), tmp)).toBe(false);
    // dot-dot after a link goes up from the link target, not from the link
    expect(insideRoots(roots, tmp + '/session/link/../x.txt', tmp)).toBe(false);
    expect(resolveIn(roots, 'session', 'link/secret.txt')).toBeNull();
  });
  it('a relative dot-dot after a link is resolved through the link', () => {
    fs.symlinkSync(path.join(tmp, 'outside'), path.join(tmp, 'session', 'link'), 'junction'); // a junction on Windows needs no extra right; the type is ignored elsewhere
    expect(insideRoots(roots, 'link/../x.txt', path.join(tmp, 'session'))).toBe(false);
    expect(resolveIn(roots, 'session', 'link/../x.txt')).toBeNull();
  });
  it('a prefix that is not a parent is outside', () => {
    expect(insideRoots(roots, path.join(tmp, 'source2', 'x'), tmp)).toBe(false);
  });
});
