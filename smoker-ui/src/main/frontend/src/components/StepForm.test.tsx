import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import type { ComponentEntry, Components, FieldProblem, StepTree } from '../types.ts'
import { StepForm } from './StepForm.tsx'

const entry = (name: string, type = 'JLabel', extra: Partial<ComponentEntry> = {}): ComponentEntry => ({ name, type, window: 'Demo', ...extra })
function comps(entries: ComponentEntry[], windows = ['Demo']): Components {
  return { source: 'golden', step: 's004', position: 'before', windows, unnamed: 0, components: entries }
}

function show(step: StepTree | null, components: Components | null = comps([entry('demo.name', 'JTextField')]), problems: FieldProblem[] = [], loading = false) {
  const onDone = vi.fn()
  const onCancel = vi.fn()
  render(<StepForm step={step} components={components} loading={loading} problems={problems} onDone={onDone} onCancel={onCancel} />)
  return { onDone, onCancel }
}
const stepOf = (action: Record<string, unknown>, extra: Record<string, unknown> = {}): StepTree => ({ id: 's001', name: 'one', action, ...extra })
const applied = (onDone: ReturnType<typeof vi.fn>) => onDone.mock.calls.at(-1)![0] as StepTree
const apply = () => userEvent.click(screen.getByRole('button', { name: 'Apply' }))
const control = (label: string) => screen.queryByLabelText(label) ?? screen.queryByRole('group', { name: label })

test('theFieldsChangeWithTheActionType', async () => {
  const table: Record<string, { must: string[]; more: string[] }> = {
    CLICK: { must: ['Component'], more: ['Click', 'Mouse button', 'Row', 'Column', 'Path'] },
    SET_TEXT: { must: ['Component', 'Value'], more: [] },
    SELECT: { must: ['Component', 'Value', 'Items', 'Path', 'Paths'], more: [] },
    KEY: { must: ['Key'], more: ['Modifiers', 'Component'] },
    WAIT: { must: ['Wait (ms)'], more: [] },
    CLOSE_WINDOW: { must: ['Window'], more: [] },
    WAIT_FOR: { must: ['Component', 'Attribute', 'Matches'], more: ['Time limit (ms)'] },
    SET_CELL: { must: ['Component', 'Row', 'Column', 'Value'], more: [] },
  }
  const every = ['Component', 'Value', 'Items', 'Key', 'Wait (ms)', 'Window', 'Path', 'Paths', 'Click', 'Mouse button', 'Row', 'Column', 'Modifiers', 'Attribute', 'Matches', 'Time limit (ms)']
  for (const [type, fields] of Object.entries(table)) {
    const { unmount } = render(
      <StepForm step={stepOf({ type })} components={comps([])} loading={false} problems={[]} onDone={() => {}} onCancel={() => {}} />,
    )
    expect(screen.getByLabelText('Action')).toHaveValue(type)
    for (const label of every) {
      const found = control(label)
      if (fields.must.includes(label)) {
        expect(found, `${type} ${label}`).not.toBeNull()
        expect(found!.closest('details'), `${type} ${label} not in the fold`).toBeNull()
      } else if (fields.more.includes(label)) {
        expect(found, `${type} ${label}`).not.toBeNull()
        expect(found!.closest('details'), `${type} ${label} in the fold`).not.toBeNull()
      } else {
        expect(found, `${type} ${label} absent`).toBeNull()
      }
    }
    if (fields.more.length > 0) expect(screen.getByText('More')).toBeInTheDocument()
    else expect(screen.queryByText('More')).not.toBeInTheDocument()
    unmount()
  }
})

test('aNewStepHasAClickAndTheNameAndGroup', async () => {
  const { onDone } = show(null)
  await userEvent.type(screen.getByLabelText('Step name'), 'fresh')
  await userEvent.type(screen.getByLabelText('Group'), 'Form')
  await userEvent.type(screen.getByLabelText('Component'), 'demo.go')
  await apply()
  expect(applied(onDone)).toEqual({ name: 'fresh', group: 'Form', action: { type: 'CLICK', locator: { name: 'demo.go' } } })
})

test('aPickedComponentSetsTheLocatorName', async () => {
  const { onDone } = show(stepOf({ type: 'CLICK', locator: { name: 'old', windowTitle: 'Demo' } }))
  await userEvent.click(screen.getByLabelText('Component'))
  await userEvent.click(screen.getByRole('option', { name: /demo\.name/ }))
  await apply()
  expect(applied(onDone).action.locator).toEqual({ name: 'demo.name', windowTitle: 'Demo' })
})

test('changeOfTheTypeKeepsTheLocatorAndDropsTheFieldsOfTheOldType', async () => {
  const { onDone } = show(
    stepOf({ type: 'CLICK', locator: { name: 'demo.x' }, count: 2, button: 3, row: 1, path: ['a'], future: 'k' }, { group: 'G', extra: 1 }),
  )
  await userEvent.selectOptions(screen.getByLabelText('Action'), 'SET_TEXT')
  await userEvent.type(screen.getByLabelText('Value'), 'v')
  await apply()
  expect(applied(onDone)).toEqual({ id: 's001', name: 'one', group: 'G', extra: 1, action: { type: 'SET_TEXT', locator: { name: 'demo.x' }, future: 'k', value: 'v' } })
})

test('closeWindowSelectsFromTheWindows', async () => {
  const { onDone } = show(stepOf({ type: 'CLOSE_WINDOW', locator: { windowTitle: 'Demo' } }), comps([], ['Demo', 'Settings']))
  const field = screen.getByLabelText('Window')
  expect(field).toHaveValue('Demo')
  const options = Array.from(document.querySelectorAll(`datalist#${field.getAttribute('list')} option`)).map((o) => o.getAttribute('value'))
  expect(options).toEqual(['Demo', 'Settings'])
  await userEvent.clear(field)
  await userEvent.type(field, 'Settings')
  await apply()
  expect(applied(onDone).action).toEqual({ type: 'CLOSE_WINDOW', locator: { windowTitle: 'Settings' } })
})

test('keyHasFourCheckBoxesAndWritesTheMask', async () => {
  const { onDone } = show(stepOf({ type: 'KEY', value: 'S' }))
  const group = screen.getByRole('group', { name: 'Modifiers' })
  expect(within(group).getAllByRole('checkbox').map((c) => c.getAttribute('aria-label') ?? c.parentElement?.textContent)).toEqual(['Ctrl', 'Shift', 'Alt', 'Meta'])
  await userEvent.click(within(group).getByLabelText('Ctrl'))
  await userEvent.click(within(group).getByLabelText('Shift'))
  await apply()
  expect(applied(onDone).action).toEqual({ type: 'KEY', value: 'S', modifiers: 192 })
  await userEvent.click(within(group).getByLabelText('Ctrl'))
  await userEvent.click(within(group).getByLabelText('Shift'))
  await apply()
  expect(applied(onDone).action).toEqual({ type: 'KEY', value: 'S' })
})

test('keyShowsTheMaskOfTheFile', () => {
  show(stepOf({ type: 'KEY', value: 'S', modifiers: 512 }))
  const group = screen.getByRole('group', { name: 'Modifiers' })
  expect(within(group).getByLabelText('Alt')).toBeChecked()
  expect(within(group).getByLabelText('Ctrl')).not.toBeChecked()
})

test('clickHasSingleOrDoubleAndLeftOrRight', async () => {
  const { onDone } = show(stepOf({ type: 'CLICK', locator: { name: 'demo.x' } }))
  const count = screen.getByLabelText('Click')
  const button = screen.getByLabelText('Mouse button')
  expect(count).toHaveValue('single')
  expect(button).toHaveValue('left')
  await userEvent.selectOptions(count, 'double')
  await userEvent.selectOptions(button, 'right')
  await apply()
  expect(applied(onDone).action).toEqual({ type: 'CLICK', locator: { name: 'demo.x' }, count: 2, button: 3 })
  await userEvent.selectOptions(count, 'single')
  await userEvent.selectOptions(button, 'left')
  await apply()
  expect(applied(onDone).action).toEqual({ type: 'CLICK', locator: { name: 'demo.x' } })
})

test('pathIsOneLabelOnEachLine', async () => {
  const { onDone } = show(stepOf({ type: 'CLICK', locator: { name: 'demo.tree' }, path: ['Root', 'src'] }))
  const path = screen.getByLabelText('Path')
  expect(path).toHaveValue('Root\nsrc')
  await userEvent.type(path, '\nMain.java\n\n')
  await apply()
  expect(applied(onDone).action.path).toEqual(['Root', 'src', 'Main.java'])
  await userEvent.clear(path)
  await apply()
  expect(applied(onDone).action).not.toHaveProperty('path')
})

test('aNumberFieldWritesANumberAndAWrongTextStaysForTheCheck', async () => {
  const { onDone } = show(stepOf({ type: 'SET_CELL', locator: { name: 'demo.items' }, row: 0, column: 'Qty', value: '7' }))
  const row = screen.getByLabelText('Row')
  expect(row).toHaveValue('0')
  await userEvent.clear(row)
  await userEvent.type(row, '3')
  await apply()
  expect(applied(onDone).action).toMatchObject({ row: 3, column: 'Qty', value: '7' })
  await userEvent.clear(row)
  await userEvent.type(row, 'x')
  await apply()
  expect(applied(onDone).action.row).toBe('x')
})

test('aSelectedTableShowsItsCellsWithRowAndColumnNumbers', () => {
  const table = entry('demo.items', 'JTable', {
    cells: [
      ['Apple', '3'],
      ['Pear', '5'],
    ],
    rowCount: 2,
  })
  show(stepOf({ type: 'SET_CELL', locator: { name: 'demo.items' }, row: 0, column: 'Qty', value: '7' }), comps([table]))
  const help = screen.getByRole('table', { name: 'Cells of demo.items' })
  expect(within(help).getAllByRole('columnheader').map((h) => h.textContent)).toEqual(['', 'column 0', 'column 1'])
  const rows = within(help).getAllByRole('row').slice(1)
  expect(rows[1]).toHaveTextContent('row 1')
  expect(rows[1]).toHaveTextContent('Pear')
  expect(rows[1]).toHaveTextContent('5')
  expect(screen.getByText('Type the header text of the column, or its number.')).toBeInTheDocument()
})

test('aSelectedTreeShowsItsRowsAndTheRootText', () => {
  const tree = entry('demo.tree', 'JTree', { items: ['src', 'Main.java'] })
  show(stepOf({ type: 'SELECT', locator: { name: 'demo.tree' }, path: ['Root', 'src'] }), comps([tree]))
  const help = screen.getByRole('list', { name: 'Rows of demo.tree' })
  expect(within(help).getAllByRole('listitem').map((i) => i.textContent)).toEqual(['src', 'Main.java'])
  expect(screen.getByText('The path starts with the root label, also when the tree hides the root.')).toBeInTheDocument()
})

test('aListShowsItsItemsWithoutTheTreeText', () => {
  const list = entry('demo.lang', 'JComboBox', { items: ['en', 'tr'] })
  show(stepOf({ type: 'SELECT', locator: { name: 'demo.lang' }, value: 'tr' }), comps([list]))
  expect(screen.getByRole('list', { name: 'Items of demo.lang' })).toBeInTheDocument()
  expect(screen.queryByText(/hides the root/)).not.toBeInTheDocument()
})

test('aSelectOfSeveralItemsShowsThemOneOnEachLineAndKeepsThem', async () => {
  const list = entry('demo.list', 'JList', { items: ['a', 'b', 'c'] })
  const { onDone } = show(stepOf({ type: 'SELECT', locator: { name: 'demo.list' }, values: ['0', '2', '1'] }), comps([list]))
  expect(screen.getByLabelText('Items')).toHaveValue('0\n2\n1')
  expect(screen.getByText('Two or more items of a list or rows of a table, one on each line. The last one is the item that was clicked last.')).toBeInTheDocument()
  await apply()
  expect(applied(onDone).action).toEqual({ type: 'SELECT', locator: { name: 'demo.list' }, values: ['0', '2', '1'] })
  await userEvent.clear(screen.getByLabelText('Items'))
  await userEvent.type(screen.getByLabelText('Items'), 'a{Enter}c{Enter}')
  expect(screen.getByLabelText('Items')).toHaveValue('a\nc\n')
  await apply()
  expect(applied(onDone).action.values).toEqual(['a', 'c'])
  await userEvent.clear(screen.getByLabelText('Items'))
  await apply()
  expect(applied(onDone).action).not.toHaveProperty('values')
})

test('aSelectOfSeveralTreeNodesShowsThePathsAndKeepsThem', async () => {
  const tree = entry('demo.tree', 'JTree', { items: ['src', 'Main.java'] })
  const paths = [['Root', 'src', 'Main.java'], ['Root', 'src']]
  const { onDone } = show(stepOf({ type: 'SELECT', locator: { name: 'demo.tree' }, paths }), comps([tree]))
  expect(screen.getByLabelText('Paths')).toHaveValue('Root\nsrc\nMain.java\n\nRoot\nsrc')
  await apply()
  expect(applied(onDone).action).toEqual({ type: 'SELECT', locator: { name: 'demo.tree' }, paths })
  await userEvent.clear(screen.getByLabelText('Paths'))
  await userEvent.type(screen.getByLabelText('Paths'), 'Root{Enter}a{Enter}{Enter}{Enter}Root{Enter}b{Enter}')
  await apply()
  expect(applied(onDone).action.paths).toEqual([['Root', 'a'], ['Root', 'b']])
  await userEvent.clear(screen.getByLabelText('Paths'))
  await apply()
  expect(applied(onDone).action).not.toHaveProperty('paths')
})

test('waitForShowsThePresentValueAndProposesARegex', async () => {
  const label = entry('demo.total', 'JLabel', { text: 'total (10)', values: { text: 'total (10)', enabled: 'true' } })
  const { onDone } = show(stepOf({ type: 'WAIT_FOR', locator: { name: 'demo.total' }, attribute: 'text', matches: '' }), comps([label]))
  expect(screen.getByText('Present value')).toBeInTheDocument()
  expect(screen.getByText('total (10)', { selector: 'code' })).toBeInTheDocument()
  // the regex differs from the value: it shows with its label
  expect(screen.getByText('Regex')).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Use this regex' }))
  expect(screen.getByLabelText('Matches')).toHaveValue('total \\(10\\)')
  await userEvent.selectOptions(screen.getByLabelText('Attribute'), 'enabled')
  expect(screen.getByText('true', { selector: 'code' })).toBeInTheDocument()
  // the regex is the same text as the value: the value shows one time (WP-16 browser pass D-8)
  expect(screen.queryByText('Regex')).toBeNull()
  expect(screen.getAllByText('true')).toHaveLength(1)
  await apply()
  expect(applied(onDone).action).toMatchObject({ attribute: 'enabled', matches: 'total \\(10\\)' })
})

test('aPasswordFieldShowsTheWarningAndAPlainValueField', () => {
  const pw = entry('demo.pw', 'JPasswordField', { text: '***' })
  show(stepOf({ type: 'SET_TEXT', locator: { name: 'demo.pw' }, value: '' }), comps([pw]))
  expect(screen.getByText('Do not put a real password in a scenario file.')).toBeInTheDocument()
  expect(screen.getByLabelText('Value')).toHaveAttribute('type', 'text')
})

test('noWarningForAnotherComponent', () => {
  show(stepOf({ type: 'SET_TEXT', locator: { name: 'demo.name' }, value: '' }), comps([entry('demo.name', 'JTextField')]))
  expect(screen.queryByText('Do not put a real password in a scenario file.')).not.toBeInTheDocument()
})

test('aLocatorWithoutANameShowsItsFieldsAsText', async () => {
  const { onDone } = show(stepOf({ type: 'CLICK', locator: { className: 'JButton', text: 'OK', index: 1, windowTitle: 'Demo' } }))
  expect(screen.getByLabelText('Window title')).toHaveValue('Demo')
  expect(screen.getByLabelText('Class name')).toHaveValue('JButton')
  expect(screen.getByLabelText('Text')).toHaveValue('OK')
  const index = screen.getByLabelText('Index')
  expect(index).toHaveValue('1')
  await userEvent.clear(index)
  await userEvent.type(index, '2')
  await apply()
  expect(applied(onDone).action.locator).toEqual({ className: 'JButton', text: 'OK', index: 2, windowTitle: 'Demo' })
})

test('aLocatorWithANameHasNoLocatorTextFields', () => {
  show(stepOf({ type: 'CLICK', locator: { name: 'demo.x' } }))
  expect(screen.queryByLabelText('Class name')).not.toBeInTheDocument()
})

test('aProblemShowsAtItsFieldAndTheFirstOneGetsTheFocus', () => {
  show(stepOf({ type: 'SET_CELL', locator: { name: 'demo.items' }, column: '', value: '' }), comps([]), [
    { step: 's001', field: 'value', message: 'SET_CELL needs "value"' },
    { step: 's001', field: 'row', message: 'SET_CELL needs "row": a whole number of 0 or more' },
  ])
  const row = screen.getByLabelText('Row')
  expect(row).toHaveAttribute('aria-invalid', 'true')
  expect(row).toHaveAccessibleDescription('SET_CELL needs "row": a whole number of 0 or more')
  expect(screen.getByLabelText('Value')).toHaveAccessibleDescription('SET_CELL needs "value"')
  expect(row).toHaveFocus()
})

test('aProblemInTheFoldOpensTheFold', () => {
  show(stepOf({ type: 'CLICK', locator: { name: 'demo.x' }, row: 'x' }), comps([]), [{ step: 's001', field: 'row', message: 'row must be a whole number of 0 or more' }])
  expect(screen.getByLabelText('Row').closest('details')).toHaveAttribute('open')
  expect(screen.getByLabelText('Row')).toHaveFocus()
})

test('aProblemOfAFieldThatIsNotShownListsAtTheEnd', () => {
  show(stepOf({ type: 'WAIT', value: '5' }), comps([]), [{ step: 's001', field: 'steps', message: 'the id "s001" is used twice' }])
  expect(screen.getByRole('alert')).toHaveTextContent('the id "s001" is used twice')
  // a failure mark with a shape, not colour only: the alert icon in each line
  expect(screen.getByRole('alert').querySelector('li svg')).not.toBeNull()
})

test('anActionFieldThatTheFormDoesNotShowStaysInTheStep', async () => {
  const { onDone } = show(stepOf({ type: 'SET_TEXT', locator: { name: 'demo.x', futureLocator: 1 }, value: 'a', delayMs: 40 }, { note: { a: 1 } }))
  await userEvent.type(screen.getByLabelText('Value'), 'b')
  await apply()
  expect(applied(onDone)).toEqual({ id: 's001', name: 'one', note: { a: 1 }, action: { type: 'SET_TEXT', locator: { name: 'demo.x', futureLocator: 1 }, value: 'ab', delayMs: 40 } })
})

test('loadingShowsGreyLinesAndTheFormStillWorks', () => {
  show(stepOf({ type: 'SET_TEXT', locator: { name: 'demo.x' }, value: 'a' }), null, [], true)
  expect(screen.getByRole('status', { name: 'Loading components' })).toBeInTheDocument()
  expect(screen.getByLabelText('Value')).toBeEnabled()
})

test('closeCallsOnCancel', async () => {
  const { onCancel, onDone } = show(stepOf({ type: 'WAIT', value: '5' }))
  await userEvent.click(screen.getByRole('button', { name: 'Close' }))
  expect(onCancel).toHaveBeenCalled()
  expect(onDone).not.toHaveBeenCalled()
})

test('aFormThatOpensTakesTheFocusOnTheActionType', () => {
  show(stepOf({ type: 'WAIT', value: '5' }))
  expect(screen.getByLabelText('Action')).toHaveFocus()
})

// WP-16 Windows check N-4: the name of a recorded step is the text of its action, so the user changed the name, not the value
test('theActionFieldsComeBeforeTheStepNameWithItsHint', () => {
  show(stepOf({ type: 'SET_TEXT', locator: { name: 'demo.name' }, value: 'wp16' }, { name: 'SET_TEXT #demo.name = "wp16"' }))
  const value = screen.getByLabelText('Value')
  const name = screen.getByLabelText('Step name')
  expect(name).toHaveValue('SET_TEXT #demo.name = "wp16"')
  expect(screen.getByLabelText('Action').compareDocumentPosition(value) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(value.compareDocumentPosition(name) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  expect(name).toHaveAccessibleDescription('Shown in reports. It does not change the action.')
  expect(screen.queryByLabelText('Name')).toBeNull()
})

test('aModifierCheckBoxKeepsTheOtherBitsOfTheMask', async () => {
  const { onDone } = show(stepOf({ type: 'KEY', value: 'S', modifiers: 8192 }))
  const group = screen.getByRole('group', { name: 'Modifiers' })
  await userEvent.click(within(group).getByLabelText('Ctrl'))
  await apply()
  expect(applied(onDone).action.modifiers).toBe(8192 + 128)
  await userEvent.click(within(group).getByLabelText('Ctrl'))
  await apply()
  expect(applied(onDone).action.modifiers).toBe(8192)
})

test('aProblemOfTheIndexShowsAtTheIndexField', () => {
  show(stepOf({ type: 'CLICK', locator: { className: 'JButton', index: '1a' } }), comps([]), [
    { step: 's001', field: 'locator.index', message: 'index must be a whole number of 0 or more' },
  ])
  const index = screen.getByLabelText('Index')
  expect(index).toHaveValue('1a')
  expect(index).toHaveAttribute('aria-invalid', 'true')
  expect(index).toHaveAccessibleDescription(/index must be a whole number of 0 or more/)
  // Shown at its field, so not again in the list of other problems.
  expect(screen.getAllByText('index must be a whole number of 0 or more')).toHaveLength(1)
})


// F-38: the check box `Skip this step` and the field `Reason`
test('skipThisStepSetsSkip', async () => {
  const { onDone } = show(stepOf({ type: 'CLICK', locator: { name: 'demo.x' } }))
  await userEvent.click(screen.getByLabelText('Skip this step'))
  await userEvent.type(screen.getByLabelText('Reason'), 'not ready')
  await apply()
  expect(applied(onDone)).toMatchObject({ skip: true, skipReason: 'not ready' })
})

test('aSkippedStepOpensCheckedAndUncheckingRemovesSkip', async () => {
  const { onDone } = show(stepOf({ type: 'CLICK', locator: { name: 'demo.x' } }, { skip: true, skipReason: 'old' }))
  expect(screen.getByLabelText('Skip this step')).toBeChecked()
  expect(screen.getByLabelText('Reason')).toHaveValue('old')
  await userEvent.click(screen.getByLabelText('Skip this step'))
  await apply()
  expect(applied(onDone)).not.toHaveProperty('skip')
  expect(applied(onDone)).toMatchObject({ skipReason: 'old' })
})

test('aStepWithoutSkipGetsNoSkipField', async () => {
  const { onDone } = show(stepOf({ type: 'CLICK', locator: { name: 'demo.x' } }))
  await apply()
  expect(applied(onDone)).not.toHaveProperty('skip')
  expect(applied(onDone)).not.toHaveProperty('skipReason')
})
