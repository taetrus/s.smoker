import { render, screen, waitFor } from '@testing-library/react'
import { expect, test } from 'vitest'
import { useBuildChoice } from '../lib/buildChoice.ts'
import type { Builds } from '../types.ts'
import { BuildSelect, noBuild } from './BuildSelect.tsx'

const list = [
  { name: '4711', modifiedAt: 1000 },
  { name: '4712', modifiedAt: 2000 },
]

function Probe({ id }: { id: string }) {
  return <output aria-label="choice">{useBuildChoice(id)[0] ?? 'default'}</output>
}

test('the default is the first option and is selected', () => {
  const builds: Builds = { token: true, default: { name: 'current', path: 'C:\\b\\current', exists: true }, list }
  render(<BuildSelect id="p1" builds={builds} />)
  const select = screen.getByLabelText('Build') as HTMLSelectElement
  const options = Array.from(select.options).map((o) => o.textContent)
  expect(options).toEqual(['current (default)', '4711', '4712'])
  expect(select.selectedOptions[0].textContent).toBe('current (default)')
})

test('without a default the newest build is selected', async () => {
  render(
    <>
      <BuildSelect id="p2" builds={{ token: true, list }} />
      <Probe id="p2" />
    </>,
  )
  expect((screen.getByLabelText('Build') as HTMLSelectElement).selectedOptions[0].textContent).toBe('4712')
  await waitFor(() => expect(screen.getByLabelText('choice')).toHaveTextContent('4712'))
})

test('a default that does not exist shows (default, not found)', () => {
  render(<BuildSelect id="p3" builds={{ token: true, default: { name: 'current', path: 'x', exists: false }, list }} />)
  expect(screen.getByRole('option', { name: 'current (default, not found)' })).toBeInTheDocument()
})

test('token false renders nothing', () => {
  const { container } = render(<BuildSelect id="p4" builds={{ token: false, list: [] }} />)
  expect(container).toBeEmptyDOMElement()
})

test('noBuild is true only for a token without a default and without a list', () => {
  expect(noBuild({ token: true, list: [] })).toBe(true)
  expect(noBuild({ token: true, list })).toBe(false)
  expect(noBuild({ token: false, list: [] })).toBe(false)
  expect(noBuild({ token: true, default: { name: 'c', path: 'p', exists: true }, list: [] })).toBe(false)
})
