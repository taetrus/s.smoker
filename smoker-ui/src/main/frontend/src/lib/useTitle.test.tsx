import { render } from '@testing-library/react'
import { expect, test } from 'vitest'
import { useTitle } from './useTitle.ts'

function Probe({ title }: { title: string }) {
  useTitle(title)
  return null
}

test('the title of the tab ends with the product name', () => {
  const { rerender } = render(<Probe title="Runs" />)
  expect(document.title).toBe('Runs - s.smoker')
  rerender(<Probe title="Names" />)
  expect(document.title).toBe('Names - s.smoker')
})
