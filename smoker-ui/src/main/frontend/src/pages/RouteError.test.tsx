import { screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { json, mockApi, open, detail, RUN_ID } from '../test-utils.tsx'

afterEach(() => vi.unstubAllGlobals())

const needed = () => json({ error: 'ui: token needed' }, 401)

async function expectTokenState() {
  expect(await screen.findByText('This page needs the link of the server')).toBeInTheDocument()
  expect(
    screen.getByText('Start the ui command again, or copy the line that starts with "ui:" from its terminal.'),
  ).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Back to sessions' })).toBeNull()
}

test('aRequestWithStatus401ShowsTheTokenState', async () => {
  mockApi({ '/api/v1/sessions': needed })
  open('/')
  await expectTokenState()
})

test('aRunThatAnswersWithStatus401ShowsTheTokenState', async () => {
  mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    [`/api/v1/sessions/s/runs/${RUN_ID}`]: needed,
  })
  open(`/sessions/s/runs/${RUN_ID}`)
  await expectTokenState()
})

test('otherFailuresStillOfferTheWayBack', async () => {
  mockApi({ '/api/v1/sessions': () => json({ error: 'broken' }, 500) })
  open('/')
  expect(await screen.findByText('broken')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Back to sessions' })).toBeInTheDocument()
})
