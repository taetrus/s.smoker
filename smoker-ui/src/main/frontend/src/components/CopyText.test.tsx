import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { CopyText } from './CopyText.tsx'

const text = 'java -jar "smoker-cli.jar" run --session "C:\\work"'

beforeEach(() => {
  vi.useRealTimers()
})
afterEach(() => {
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

test('shows the text and a button with the label', () => {
  render(<CopyText text={text} label="Copy command" />)
  expect(document.querySelector('code')).toHaveTextContent(text)
  expect(screen.getByRole('button', { name: 'Copy command' })).toBeInTheDocument()
})

test('copies the text, says Copied and clears it after 2 s', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
  const writeText = vi.fn().mockResolvedValue(undefined)
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
  render(<CopyText text={text} label="Copy command" />)
  await user.click(screen.getByRole('button', { name: 'Copy command' }))
  expect(writeText).toHaveBeenCalledWith(text)
  expect(screen.getByRole('status')).toHaveTextContent('Copied')
  await act(async () => {
    vi.advanceTimersByTime(2100)
  })
  expect(screen.getByRole('status')).toBeEmptyDOMElement()
})

test('on a failure it selects the text and says Press Ctrl+C', async () => {
  const user = userEvent.setup()
  const writeText = vi.fn().mockRejectedValue(new Error('denied'))
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
  render(<CopyText text={text} label="Copy command" />)
  await user.click(screen.getByRole('button', { name: 'Copy command' }))
  expect(await screen.findByText('Press Ctrl+C')).toBeInTheDocument()
  expect(window.getSelection()?.toString()).toBe(text)
})

test('without a clipboard it also asks for Ctrl+C', async () => {
  const user = userEvent.setup()
  vi.stubGlobal('navigator', { ...navigator, clipboard: undefined })
  render(<CopyText text={text} label="Copy command" />)
  await user.click(screen.getByRole('button', { name: 'Copy command' }))
  expect(await screen.findByText('Press Ctrl+C')).toBeInTheDocument()
})

test('each argument is one unit that does not break inside, and the text stays exact', () => {
  render(<CopyText text={text} label="Copy command" />)
  const code = document.querySelector('code') as HTMLElement
  expect(code.textContent).toBe(text)
  const args = Array.from(code.querySelectorAll('.arg')).map((a) => a.textContent)
  expect(args).toEqual(['java', '-jar', '"smoker-cli.jar"', 'run', '--session', '"C:\\work"'])
})

test('a quoted argument with spaces stays one unit', () => {
  render(<CopyText text={'run --agent "C:\\Program Files\\a.jar" x'} label="Copy command" />)
  const args = Array.from(document.querySelectorAll('.arg')).map((a) => a.textContent)
  expect(args).toEqual(['run', '--agent', '"C:\\Program Files\\a.jar"', 'x'])
})

// WP-16 browser pass D-10: a long path wraps at a folder, not inside a name; the text stays exact
test('a path has a break chance after each separator', () => {
  const path = '/private/tmp/wp16-pass/session/scenarios/greet-bad.json'
  render(<CopyText text={path} label="Copy path" />)
  const code = document.querySelector('code') as HTMLElement
  expect(code.textContent).toBe(path)
  expect(code.querySelectorAll('wbr')).toHaveLength(6)
  render(<CopyText text={'C:\\work\\p2'} label="Copy path" />)
  const second = document.querySelectorAll('code')[1] as HTMLElement
  expect(second.textContent).toBe('C:\\work\\p2')
  expect(second.querySelectorAll('wbr')).toHaveLength(2)
})
