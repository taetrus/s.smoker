import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { namesPatchUrl } from '../api.ts'
import { detail, json, mockApi, open } from '../test-utils.tsx'
import type { LintRow, Names } from '../types.ts'

afterEach(() => vi.unstubAllGlobals())

const summaryOf = (item: HTMLElement) => item.querySelector('summary') as HTMLElement

const row = (extra: Partial<LintRow>): LintRow => ({ window: 'Orders', proposedName: 'orders.save', state: 'none', ...extra })

function names(entries: LintRow[], extra: Partial<Names> = {}) {
  const body: Names = {
    counts: { unnamed: 5, proposed: 4, fromFields: 1, fromText: 2, fromLabels: 1, autoNames: 0 },
    baseline: { present: true, results: 5, inBaseline: 3, newCount: 2, notFound: 0 },
    entries,
    canWrite: true,
    ...extra,
  }
  mockApi({ '/api/v1/sessions/s': () => json(detail()), '/api/v1/sessions/s/names': () => json(body) })
  open('/sessions/s/names')
}

test('theThreeFacts', async () => {
  names([row({ field: 'saveButton' })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  expect(screen.getByText('5 without a name')).toBeInTheDocument()
  expect(screen.getByText('4 with a proposal')).toBeInTheDocument()
  expect(screen.getByText('2 new since the baseline')).toBeInTheDocument()
})

test('countsOfZeroReadAsPlainSentences', async () => {
  names([row({})], {
    counts: { unnamed: 0, proposed: 0, fromFields: 0, fromText: 0, fromLabels: 0, autoNames: 0 },
    baseline: { present: true, results: 0, inBaseline: 0, newCount: 0, notFound: 0 },
  })
  expect(await screen.findByText('Each component has a name')).toBeInTheDocument()
  expect(screen.getByText('No proposal')).toBeInTheDocument()
  expect(screen.getByText('Nothing new since the baseline')).toBeInTheDocument()
  expect(screen.queryByText(/^0 /)).toBeNull()
})

test('withoutABaselineTheThirdFactSaysSo', async () => {
  names([row({})], { baseline: { present: false, results: 0, inBaseline: 0, newCount: 0, notFound: 0 } })
  expect(await screen.findByText('No baseline file yet')).toBeInTheDocument()
})

test('aRowHasWindowComponentProposedNameAndTheNewMark', async () => {
  names([row({ field: 'saveButton', state: 'new' }), row({ field: 'cancelButton', proposedName: 'orders.cancel', state: 'baseline' })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  const items = screen.getAllByRole('group').map(summaryOf)
  expect(items).toHaveLength(2)
  expect(within(items[0]).getByText('Orders')).toBeInTheDocument()
  expect(within(items[0]).getByText('saveButton')).toBeInTheDocument()
  expect(within(items[0]).getByText('orders.save')).toHaveClass('mono')
  expect(within(items[0]).getByText('new')).toBeInTheDocument()
  expect(within(items[1]).queryByText('new')).toBeNull()
})

test('withoutBaselineThereIsNoNewMark', async () => {
  names([row({ field: 'saveButton', state: 'new' })], { baseline: { present: false, results: 0, inBaseline: 0, newCount: 0, notFound: 0 } })
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  expect(screen.queryByText('new')).toBeNull()
})

test.each([
  [{ field: 'f', text: 't', label: 'l' }, 'f'],
  [{ text: 't', label: 'l' }, 't'],
  [{ label: 'l' }, 'l'],
])('componentIsFieldElseTextElseLabel %j', async (fields, shown) => {
  names([row(fields as Partial<LintRow>)])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  const summary = screen.getByRole('group').querySelector('summary') as HTMLElement
  expect(within(summary).getByText(shown)).toBeInTheDocument()
})

test('aRowOpensToAllFieldsThatHaveAValue', async () => {
  names([row({ field: 'saveButton', runtimeClass: 'javax.swing.JButton', declaringClass: 'p.OrdersView', type: 'JButton', text: 'Save', label: 'Save order', autoName: 'jButton1', source: 'field' })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  const details = screen.getByRole('group')
  expect(details).not.toHaveAttribute('open')
  await userEvent.click(details.querySelector('summary') as HTMLElement)
  for (const label of ['Window', 'Runtime class', 'Declaring class', 'Field', 'Type', 'Text', 'Label', 'Generated name', 'Proposed name', 'Source']) {
    expect(within(details).getByText(label)).toBeInTheDocument()
  }
  expect(within(details).getByText('javax.swing.JButton')).toBeInTheDocument()
  expect(within(details).getByText('jButton1')).toBeInTheDocument()
})

test('aFieldWithoutAValueDoesNotShow', async () => {
  names([row({ field: 'saveButton' })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  const details = screen.getByRole('group')
  expect(within(details).queryByText('Declaring class')).toBeNull()
  expect(within(details).queryByText('Text')).toBeNull()
})

test('theTextOfAPasswordFieldNeverShows', async () => {
  names([row({ field: 'pw', runtimeClass: 'javax.swing.JPasswordField', type: 'JPasswordField', text: 'hunter2' })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  expect(screen.getAllByText('pw').length).toBeGreaterThan(0)
  expect(document.body.textContent).not.toContain('hunter2')
})

test('downloadLinksToThePatch', async () => {
  names([row({ field: 'saveButton' })])
  const link = await screen.findByRole('link', { name: 'Download names.patch' })
  expect(link).toHaveAttribute('href', namesPatchUrl('s'))
  expect(link).toHaveAttribute('download')
})

test('noEntryShowsTheEmptyState', async () => {
  names([], { counts: { unnamed: 0, proposed: 0, fromFields: 0, fromText: 0, fromLabels: 0, autoNames: 0 } })
  expect(await screen.findByText('No component to show')).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Download names.patch' })).toBeNull()
})

test('aRowWithoutAProposalSaysSo', async () => {
  names([row({ field: 'x', proposedName: undefined })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  expect(within(summaryOf(screen.getByRole('group'))).getByText('No proposal')).toBeInTheDocument()
})

const password = (extra: Partial<LintRow>) => row({ runtimeClass: 'javax.swing.JPasswordField', type: 'JPasswordField', text: 'hunter2', ...extra })

test.each([
  ['a label', { label: 'Password' }],
  ['no label', {}],
])('thePasswordTextShowsNowhereForAnEntryWithoutAFieldAnd %s', async (_name, extra) => {
  names([password({ ...extra, proposedName: 'hunter2', autoName: 'hunter2', source: 'text' })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  const group = screen.getByRole('group')
  await userEvent.click(summaryOf(group))
  expect(document.body.textContent).not.toContain('hunter2')
  expect(document.body.innerHTML).not.toContain('hunter2')
  const shown = within(summaryOf(group)).getByText('Password', { exact: false })
  expect(shown).toBeInTheDocument()
})

test('aPasswordEntryWithoutFieldTextOrLabelShowsItsTypeAndNoText', async () => {
  names([password({})])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  expect(within(summaryOf(screen.getByRole('group'))).getByText('JPasswordField')).toBeInTheDocument()
  expect(document.body.innerHTML).not.toContain('hunter2')
})

test('aProposalThatDoesNotComeFromTheTextOfAPasswordStaysVisible', async () => {
  names([password({ field: 'pw', proposedName: 'login.pw', source: 'field' })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  expect(within(summaryOf(screen.getByRole('group'))).getByText('login.pw')).toBeInTheDocument()
  expect(document.body.innerHTML).not.toContain('hunter2')
})

test('anEntryWithoutFieldTextAndLabelShowsItsTypeOrAPlainSentence', async () => {
  names([row({ type: 'JButton' }), row({ proposedName: 'x.y' })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  const [first, second] = screen.getAllByRole('group').map(summaryOf)
  expect(within(first).getByText('JButton')).toBeInTheDocument()
  expect(within(second).getByText('No field, text or label')).toBeInTheDocument()
})

test('aTextOf2000CharactersWrapsAndCrashesNothing', async () => {
  const long = 'abcdefghij'.repeat(200)
  names([row({ text: long })])
  await screen.findByRole('heading', { level: 1, name: 'Names' })
  const group = screen.getByRole('group')
  expect(within(summaryOf(group)).getByText(long)).toHaveClass('nrow__component')
  await userEvent.click(summaryOf(group))
  expect(within(group).getAllByText(long).length).toBeGreaterThan(0)
})

const zero = { unnamed: 0, proposed: 0, fromFields: 0, fromText: 0, fromLabels: 0, autoNames: 0 }

test('theQuestionOfWriteBaselineHasTheCounts', async () => {
  names([row({})], { baseline: { present: true, results: 9, inBaseline: 5, newCount: 4, notFound: 2 } })
  await userEvent.click(await screen.findByRole('button', { name: 'Write baseline' }))
  expect(screen.getByText('Write the baseline? 4 new results join it. 2 entries that were not found leave it.')).toBeInTheDocument()
})

test('theQuestionUsesTheSingularForOne', async () => {
  names([row({})], { baseline: { present: true, results: 9, inBaseline: 8, newCount: 1, notFound: 1 } })
  await userEvent.click(await screen.findByRole('button', { name: 'Write baseline' }))
  expect(screen.getByText('Write the baseline? 1 new result joins it. 1 entry that was not found leaves it.')).toBeInTheDocument()
})

test('withoutABaselineFileTheQuestionHasTheNumberOfResults', async () => {
  names([row({})], { baseline: { present: false, results: 14, inBaseline: 0, newCount: 0, notFound: 0 } })
  // the second text of the button that writes (spec section 5.5)
  expect(await screen.findByRole('button', { name: 'Write baseline' })).toHaveAccessibleDescription('Writes the baseline file. You can take it back.')
  await userEvent.click(await screen.findByRole('button', { name: 'Write baseline' }))
  expect(screen.getByText('Write the baseline? It gets 14 results.')).toBeInTheDocument()
})

test('withoutLintDataTheButtonIsNotAvailableAndThePageSaysWhy', async () => {
  names([], { counts: zero, canWrite: false })
  expect(await screen.findByText('No lint data yet. Record a scenario or run the session.')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Write baseline' })).toBeDisabled()
  expect(screen.queryByText('Writes the baseline file. You can take it back.')).not.toBeInTheDocument()
})

function writable(post: () => Response) {
  const before: Names = {
    counts: zero, baseline: { present: true, results: 5, inBaseline: 3, newCount: 2, notFound: 0 }, entries: [row({ field: 'a' })], canWrite: true,
  }
  const after: Names = { ...before, baseline: { present: true, results: 5, inBaseline: 5, newCount: 0, notFound: 0 }, undo: { what: 'baseline', text: 'wrote the baseline', at: Date.now(), can: true } }
  let written = false
  const fetchMock = mockApi({
    '/api/v1/sessions/s': () => json(detail()),
    '/api/v1/sessions/s/names': () => json(written ? after : before),
    'POST /api/v1/sessions/s/names/baseline': () => {
      const response = post()
      if (response.ok) written = true
      return response
    },
  })
  open('/sessions/s/names')
  return fetchMock
}

test('afterTheWriteThePageShowsTheNewCountsAndTheUndoLine', async () => {
  const fetchMock = writable(() => json({}))
  expect(await screen.findByText('2 new since the baseline')).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Write baseline' }))
  await userEvent.click(screen.getByRole('button', { name: 'Write' }))
  expect(await screen.findByText('Nothing new since the baseline')).toBeInTheDocument()
  expect(screen.getByText(/Last change in the UI: wrote the baseline · today/)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Undo' })).toBeInTheDocument()
  expect(fetchMock.mock.calls.filter((c) => c[1]?.method === 'POST')).toHaveLength(1)
})

test('a409ShowsTheTextOfTheServer', async () => {
  writable(() => json({ error: 'names: a run of this session is in progress' }, 409))
  await userEvent.click(await screen.findByRole('button', { name: 'Write baseline' }))
  await userEvent.click(screen.getByRole('button', { name: 'Write' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('names: a run of this session is in progress')
  expect(screen.getByRole('button', { name: 'Cancel' })).toHaveFocus()
})
