import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { expect, it } from 'vitest'
import type { Waiting } from '../types.ts'
import { WaitingLine } from './WaitingLine.tsx'

const entry = (extra: Partial<Waiting> = {}): Waiting => ({ sessionName: 'p2.product', origin: 'pipeline 4711, a1b2c3d', since: Date.now(), limitS: 60, ...extra })
const show = (waiting?: Waiting[]) => render(<MemoryRouter><WaitingLine waiting={waiting} /></MemoryRouter>)

it('one entry', () => {
  const now = new Date()
  const since = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 13, 2).getTime()
  show([entry({ since })])
  expect(screen.getByText(/waits for this machine/).textContent).toBe('1 run waits for this machine: p2.product, pipeline 4711, a1b2c3d (since 13:02).')
})

it('two entries', () => {
  show([entry(), entry({ sessionName: 'spike.master', origin: 'pipeline 88, 99f0e1a' })])
  expect(screen.getByText(/wait for this machine/).textContent).toBe(
    '2 runs wait for this machine: p2.product, pipeline 4711, a1b2c3d; spike.master, pipeline 88, 99f0e1a.',
  )
})

it('an entry without an origin shows command line', () => {
  show([entry({ origin: undefined })])
  expect(screen.getByText(/waits for this machine/)).toHaveTextContent('p2.product, command line (since')
})

it('the origin ui reads UI and a build shows its name', () => {
  show([entry({ origin: 'ui', build: 'D:\\builds\\p2\\4712' })])
  expect(screen.getByText(/waits for this machine/)).toHaveTextContent('p2.product, UI, 4712 (since')
})

it('a listed session is a link, an unlisted one is text', () => {
  show([entry({ sessionId: 'p2' }), entry({ sessionName: 'other' })])
  expect(screen.getByRole('link', { name: 'p2.product' })).toHaveAttribute('href', '/sessions/p2')
  expect(screen.queryByRole('link', { name: 'other' })).toBeNull()
  expect(screen.getByText(/other/)).toBeInTheDocument()
})

it('no entry renders nothing', () => {
  const a = show([])
  expect(a.container).toBeEmptyDOMElement()
  a.unmount()
  const b = show(undefined)
  expect(b.container).toBeEmptyDOMElement()
})
