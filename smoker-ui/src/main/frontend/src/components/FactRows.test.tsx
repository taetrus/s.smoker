import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { FactRows } from './FactRows.tsx'

test('each fact is a term and a value', () => {
  render(<FactRows rows={[{ label: 'Duration', value: '3 s' }, { label: 'Path', value: <code>a/b</code> }]} />)
  expect(screen.getByText('Duration').tagName).toBe('DT')
  expect(screen.getByText('3 s').tagName).toBe('DD')
  expect(screen.getByText('a/b').closest('dd')).not.toBeNull()
})

// WP-16 fix wave: a label that is data (a key of suite.json) keeps its case and is mono; a fixed label is a capital label
test('a data key keeps its case and is mono, a fixed label is a capital label', () => {
  render(<FactRows rows={[{ label: 'Folder', value: 'C:\\p2' }, { label: 'agentConfig', value: '{}', dataKey: true }]} />)
  const key = screen.getByText('agentConfig')
  expect(key.tagName).toBe('DT')
  expect(key.textContent).toBe('agentConfig')
  expect(key).toHaveClass('kv__key', 'mono')
  expect(screen.getByText('Folder')).not.toHaveClass('kv__key')
})
