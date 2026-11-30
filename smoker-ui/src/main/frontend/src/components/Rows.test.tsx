import userEvent from '@testing-library/user-event'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { expect, test } from 'vitest'
import { Fold, RowLink, Rows } from './Rows.tsx'

function renderRows(ui: React.ReactElement) {
  return render(<MemoryRouter>{ui}</MemoryRouter>)
}

test('a RowLink is a link with the name', () => {
  renderRows(
    <Rows>
      <RowLink to="/a" status="FAIL" name="orders-create" sub="s004 set quantity" fact="1 difference" />
    </Rows>,
  )
  const link = screen.getByRole('link', { name: /orders-create/ })
  expect(link).toHaveAttribute('href', '/a')
  expect(link).toHaveTextContent('Failed')
  expect(link).toHaveTextContent('s004 set quantity')
  expect(link).toHaveTextContent('1 difference')
  expect(link).toHaveClass('row--fail')
})

test('the rows are a list', () => {
  renderRows(
    <Rows boxed>
      <RowLink to="/a" name="a" />
      <RowLink to="/b" name="b" />
    </Rows>,
  )
  expect(screen.getAllByRole('listitem')).toHaveLength(2)
  expect(screen.getByRole('list')).toHaveClass('rows--boxed')
})

test('a passed row has no failure tint', () => {
  renderRows(
    <Rows>
      <RowLink to="/a" status="PASS" name="a" />
    </Rows>,
  )
  expect(screen.getByRole('link')).not.toHaveClass('row--fail')
})

test('a Fold is closed at the start and shows its label', () => {
  const { container } = renderRows(
    <Rows>
      <Fold status="PASS" label="11 scenarios" fact="Show">
        <RowLink to="/a" name="about-dialog" />
      </Fold>
    </Rows>,
  )
  expect(screen.getByText('11 scenarios')).toBeInTheDocument()
  expect(container.querySelector('details')).not.toHaveAttribute('open')
})

test('a row without a status has no empty status cell', () => {
  renderRows(
    <Rows>
      <RowLink to="/a" name="a" fact="3 steps" />
    </Rows>,
  )
  const link = screen.getByRole('link')
  expect(link).toHaveClass('row--plain')
  expect(link.firstElementChild).toHaveClass('name')
})

test('a Fold shows its word when closed and openFact when open', async () => {
  const { container } = renderRows(
    <Rows>
      <Fold status="PASS" label="11 passed" fact="Show" openFact="Hide">
        <RowLink to="/a" name="about-dialog" />
      </Fold>
    </Rows>,
  )
  const summary = container.querySelector('summary') as HTMLElement
  expect(summary).toHaveTextContent('Show')
  await userEvent.click(summary)
  expect(summary).toHaveTextContent('Hide')
  expect(summary).not.toHaveTextContent('Show')
  await userEvent.click(summary)
  expect(summary).toHaveTextContent('Show')
})

test('aRowWithoutAFactKeepsAnEmptyFactCellThatTheNarrowLayoutHides', () => {
  // The CSS rule `.row .fact:empty { display: none }` (480 px) needs the class on the empty cell: no empty second line.
  const { container } = renderRows(
    <Rows>
      <RowLink to="/a" name="a" />
    </Rows>,
  )
  const cell = container.querySelector('.row .fact') as HTMLElement
  expect(cell).toBeEmptyDOMElement()
})
