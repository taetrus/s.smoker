import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { App } from './App.tsx'

test('the root component renders the heading s.smoker', () => {
  render(<App />)
  expect(screen.getByRole('heading', { name: 's.smoker' })).toBeInTheDocument()
})
