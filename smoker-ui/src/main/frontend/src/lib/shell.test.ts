import { expect, test } from 'vitest'
import { shellSafe } from './shell.ts'

// biome-ignore lint/suspicious/noTemplateCurlyInString: `${x}` is a test value: a text that a shell would expand
test.each(['/work/a"b', '/work/a`b', '/work/50%', '/work/a\tb', '/work/a$(x)', '/work/a$HOME', '/work/${x}', '/work/a\u201cb', '/work/a\u201db', '/work/a\u201eb', '/work/a!b', 'C:\\x\\'])(
  '%j is not safe',
  (text) => expect(shellSafe(text)).toBe(false),
)

test.each(['/home/a b/c', 'C:\\Users\\a b\\\u015f', '\\\\server\\D$\\x', '\\\\server\\D$'])('%j is safe', (text) =>
  expect(shellSafe(text)).toBe(true),
)

test.each(["/a'b", '/a\u2018b\u2019', '/a\u201fb', '/a\u00abb\u00bb', '/~/a#b&c;d', '/a(b)', '/\u015f'])('%j stays safe', (text) =>
  expect(shellSafe(text)).toBe(true),
)
