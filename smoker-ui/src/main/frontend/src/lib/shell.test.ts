import { expect, test } from 'vitest'
import { shellSafe } from './shell.ts'

test.each(['/work/a"b', '/work/a`b', '/work/50%', '/work/a\tb', '/work/a$(x)', '/work/a$HOME', '/work/${x}', 'C:\\x\\'])(
  '%j is not safe',
  (text) => expect(shellSafe(text)).toBe(false),
)

test.each(['/home/a b/c', 'C:\\Users\\a b\\\u015f', '\\\\server\\D$\\x', '\\\\server\\D$'])('%j is safe', (text) =>
  expect(shellSafe(text)).toBe(true),
)
