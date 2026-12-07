import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach } from 'vitest'
import { forgetBuildChoices } from './lib/buildChoice.ts'

// Vitest has no globals here, so Testing Library does not clean up by itself.
afterEach(() => {
  cleanup()
  forgetBuildChoices()
})
