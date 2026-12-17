import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { Panel } from './Panel.tsx'

test('thePanelIsARegionWithTheNameOfItsHead', () => {
  render(<Panel label="Scenarios" count="12" actions={<button type="button">Go</button>}><p>body</p></Panel>)
  const region = screen.getByRole('region', { name: 'Scenarios' })
  expect(region).toContainElement(screen.getByRole('heading', { level: 2, name: 'Scenarios' }))
  expect(region).toHaveTextContent('12')
  expect(region).toContainElement(screen.getByRole('button', { name: 'Go' }))
  expect(region).toContainElement(screen.getByText('body'))
})

test('levelOneGivesAnH1', () => {
  render(<Panel label="Run" level={1}>x</Panel>)
  expect(screen.getByRole('heading', { level: 1, name: 'Run' })).toBeInTheDocument()
})

test('levelLabelGivesANamedRegionWithoutAHeading', () => {
  render(<Panel label="Steps" level="label">x</Panel>)
  expect(screen.getByRole('region', { name: 'Steps' })).toBeInTheDocument()
  expect(screen.queryByRole('heading')).toBeNull()
})

test('aFootIsTheLastRowAfterTheBodyAndTheHeadingCanTakeTheFocus', () => {
  const heading = { current: null as HTMLHeadingElement | null }
  render(<Panel label="Steps" headingRef={heading} foot={<p data-testid="foot">message</p>}><p>body</p></Panel>)
  const region = screen.getByRole('region', { name: 'Steps' })
  expect(region.lastElementChild).toBe(screen.getByTestId('foot'))
  expect(region.querySelector('.pb')).not.toContainElement(screen.getByTestId('foot'))
  heading.current?.focus()
  expect(screen.getByRole('heading', { name: 'Steps' })).toHaveFocus()
})

test('theCountFollowsTheLabelWithNoSpaceBetweenThem', () => {
  // No break opportunity between the last word of the label and the count: at large text the count does not wrap alone (audit 2026-12-06).
  render(<Panel label="Run · Yesterday 23:34" level="label" count={4}>x</Panel>)
  const count = screen.getByText('4')
  expect(count.previousSibling).toBe(screen.getByText('Run · Yesterday 23:34'))
  expect(count.parentElement?.textContent).toBe('Run · Yesterday 23:344')
})
