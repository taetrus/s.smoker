import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, test, vi } from 'vitest'
import { Row, RowList } from './RowList.tsx'

const show = (ui: React.ReactElement) => render(<MemoryRouter>{ui}</MemoryRouter>)

afterEach(() => {
  delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView
})

test('aRowWithAnAddressIsALink', () => {
  show(<RowList label="Scenarios"><Row to="/a/b" name="orders" mark="PASS" /></RowList>)
  expect(screen.getByRole('navigation', { name: 'Scenarios' })).toBeInTheDocument()
  expect(screen.getByRole('link', { name: /orders/ })).toHaveAttribute('href', '/a/b')
  expect(screen.getByRole('link')).not.toHaveAttribute('aria-current')
})

test('a row without an address is no link', () => {
  show(<RowList label="x"><Row name="plain" /></RowList>)
  expect(screen.queryByRole('link')).toBeNull()
  expect(screen.getByText('plain')).toBeInTheDocument()
})

test('theSelectedRowHasAriaCurrent', () => {
  show(<RowList label="x"><Row to="/a" name="one" selected /><Row to="/b" name="two" /></RowList>)
  expect(screen.getByRole('link', { name: 'one' })).toHaveAttribute('aria-current', 'true')
  expect(screen.getByRole('link', { name: 'two' })).not.toHaveAttribute('aria-current')
  expect(screen.getByRole('link', { name: 'one' }).closest('li')).toHaveClass('r--sel')
})

test('theSelectedRowScrollsIntoView', () => {
  const spy = vi.fn()
  Element.prototype.scrollIntoView = spy
  const { rerender } = show(<RowList label="x"><Row to="/a" name="one" /><Row to="/b" name="two" /></RowList>)
  expect(spy).not.toHaveBeenCalled()
  rerender(<MemoryRouter><RowList label="x"><Row to="/a" name="one" /><Row to="/b" name="two" selected /></RowList></MemoryRouter>)
  expect(spy).toHaveBeenCalledTimes(1)
  expect(spy).toHaveBeenCalledWith({ block: 'nearest' })
  expect(spy.mock.contexts[0]).toBe(screen.getByRole('link', { name: 'two' }).closest('li'))
})

test('aQuietRowKeepsItsText', () => {
  show(<RowList label="x"><Row to="/a" name="skipped" sub="not run" value="2 s" quiet /></RowList>)
  const li = screen.getByRole('link').closest('li')!
  expect(li).toHaveClass('r--quiet')
  expect(screen.getByText('skipped')).toBeInTheDocument()
  expect(screen.getByText('not run')).toBeInTheDocument()
  expect(screen.getByText('2 s')).toBeInTheDocument()
})

test('a failing row has its class and actions stay outside the link', () => {
  show(<RowList label="x"><Row to="/a" name="one" failing actions={<button type="button">Approve</button>} /></RowList>)
  const li = screen.getByRole('link').closest('li')!
  expect(li).toHaveClass('r--fail')
  expect(screen.getByRole('link')).not.toContainElement(screen.getByRole('button', { name: 'Approve' }))
})

test('theSecondTextKeepsItsFullTextAsTitle', () => {
  show(<RowList label="x"><Row to="/a" name="run" sub="pipeline 4714, d4e5f6a · second" /></RowList>)
  expect(screen.getByText('pipeline 4714, d4e5f6a · second')).toHaveAttribute('title', 'pipeline 4714, d4e5f6a · second')
})

// Audit 2026-12-08: each row was a Tab stop, so a list of 200 steps put 200 stops before the detail panel.
// Now a list is one Tab stop (the selected row, else the first); the arrow keys, Home and End move inside it.
const three = (selected?: string) => (
  <>
    <button type="button">before</button>
    <RowList label="Steps">
      {['one', 'two', 'three'].map((n) => <Row key={n} to={`/${n}`} name={n} selected={n === selected} />)}
    </RowList>
    <button type="button">after</button>
  </>
)

test('aRowListIsOneTabStopAtTheSelectedRow', async () => {
  show(three('two'))
  await userEvent.click(screen.getByRole('button', { name: 'before' }))
  await userEvent.tab()
  expect(screen.getByRole('link', { name: 'two' })).toHaveFocus()
  await userEvent.tab()
  expect(screen.getByRole('button', { name: 'after' })).toHaveFocus()
  await userEvent.tab({ shift: true })
  expect(screen.getByRole('link', { name: 'two' })).toHaveFocus()
})

test('withoutASelectedRowTheFirstRowIsTheTabStop', async () => {
  show(three())
  await userEvent.click(screen.getByRole('button', { name: 'before' }))
  await userEvent.tab()
  expect(screen.getByRole('link', { name: 'one' })).toHaveFocus()
})

test('theArrowKeysHomeAndEndMoveInsideTheListAndTheLastRowStaysTheTabStop', async () => {
  show(three('two'))
  screen.getByRole('link', { name: 'two' }).focus()
  await userEvent.keyboard('{ArrowDown}')
  expect(screen.getByRole('link', { name: 'three' })).toHaveFocus()
  await userEvent.keyboard('{ArrowDown}')
  expect(screen.getByRole('link', { name: 'three' })).toHaveFocus()
  await userEvent.keyboard('{Home}')
  expect(screen.getByRole('link', { name: 'one' })).toHaveFocus()
  await userEvent.keyboard('{ArrowUp}')
  expect(screen.getByRole('link', { name: 'one' })).toHaveFocus()
  await userEvent.keyboard('{End}')
  expect(screen.getByRole('link', { name: 'three' })).toHaveFocus()
  // Tab out and back: the row the user left is the stop.
  await userEvent.tab()
  await userEvent.tab({ shift: true })
  expect(screen.getByRole('link', { name: 'three' })).toHaveFocus()
})

test('aButtonOfARowStaysATabStop', async () => {
  show(
    <RowList label="x">
      <Row to="/a" name="one" actions={<button type="button">Undo</button>} />
      <Row to="/b" name="two" />
    </RowList>,
  )
  screen.getByRole('link', { name: 'one' }).focus()
  await userEvent.tab()
  expect(screen.getByRole('button', { name: 'Undo' })).toHaveFocus()
})
