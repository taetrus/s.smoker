import fs from 'node:fs';
import path from 'node:path';

export type RootName = 'session' | 'source' | 'input';
export type Roots = Record<RootName, string>;

/**
 * Real path of p. A relative p is joined to cwd as text, with no normalizing, so the walk sees each
 * ".." after the link before it. A part that does not exist is kept as written. A ".." is applied to the
 * real path that came before it, as the file system does, never to the written text.
 */
function realResolve(p: string, cwd: string): string {
  const abs = path.isAbsolute(p) ? p : cwd + path.sep + p;
  const parsed = path.parse(abs);
  let cur = parsed.root;
  try { cur = fs.realpathSync(cur); } catch { /* keep the root as written */ }
  for (const seg of abs.slice(parsed.root.length).split(/[\\/]+/)) {
    if (seg === '' || seg === '.') continue;
    if (seg === '..') { cur = path.dirname(cur); continue; }
    const next = path.join(cur, seg);
    try { cur = fs.realpathSync(next); } catch { cur = next; }
  }
  return cur;
}

export function makeRoots(session: string, source: string, input: string): Roots {
  const r = (p: string) => realResolve(p, process.cwd());
  return { session: r(session), source: r(source), input: r(input) };
}

function under(root: string, real: string): boolean {
  return real === root || real.startsWith(root.endsWith(path.sep) ? root : root + path.sep);
}

export function insideRoots(roots: Roots, p: string, cwd: string): boolean {
  const real = realResolve(p, cwd);
  return (Object.values(roots) as string[]).some((root) => under(root, real));
}

/** The real path of file in the root, or null when it leaves that root. */
export function resolveIn(roots: Roots, root: RootName, file: string): string | null {
  const base = roots[root];
  if (base === undefined) return null;
  const real = realResolve(file, base);
  return under(base, real) ? real : null;
}
