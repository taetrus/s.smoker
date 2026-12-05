import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { FactRows } from './FactRows.tsx'

test('each fact is a term and a value', () => {
  render(<FactRows rows={[{ label: 'Duration', value: '3 s' }, { label: 'Path', value: <code>a/b</code> }]} />)
  expect(screen.getByText('Duration').tagName).toBe('DT')
  expect(screen.getByText('3 s').tagName).toBe('DD')
  expect(screen.getByText('a/b').closest('dd')).not.toBeNull()
})
