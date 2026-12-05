import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { Panel } from './Panel.tsx'

test('thePanelIsARegionWithTheNameOfItsHead', () => {
  render(<Panel label="Scenarios" count="12" actions={<button>Go</button>}><p>body</p></Panel>)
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
