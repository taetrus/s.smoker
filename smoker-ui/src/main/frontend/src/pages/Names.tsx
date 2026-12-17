import { useRef, useState } from 'react'
import { withoutPrefix } from '../lib/text.ts'
import { useLoaderData, useRevalidator } from 'react-router'
import { ApiFailure, namesPatchUrl, undoBaseline, writeBaseline } from '../api.ts'
import { Ask } from '../components/Ask.tsx'
import { UndoLine } from '../components/UndoLine.tsx'
import { plural } from '../lib/text.ts'
import { useTitle } from '../lib/useTitle.ts'
import { Icon } from '../components/Icon.tsx'
import { FactRows } from '../components/FactRows.tsx'
import { Panel } from '../components/Panel.tsx'
import { PageState } from '../components/PageState.tsx'
import type { LintRow, Names } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

/** The component: the field, else the text, else the label. */
const componentOf = (e: LintRow) => e.field || e.text || e.label || e.type || e.runtimeClass || 'No field, text or label'

const isPassword = (e: LintRow) => /password/i.test(`${e.type ?? ''} ${e.runtimeClass ?? ''}`)

/**
 * The text of a password field shows nowhere (F-19), not even from a file that holds it. A proposed name or a
 * generated name that comes from the text (source `text`) is the text again, so it does not show either.
 * All parts of a row read this entry, not the one from the server.
 */
function safe(e: LintRow): LintRow {
  if (!isPassword(e)) return e
  const fromText = e.source === 'text'
  return { ...e, text: undefined, proposedName: fromText ? undefined : e.proposedName, autoName: fromText ? undefined : e.autoName }
}

const fieldsOf = (e: LintRow): [string, string | undefined][] => [
  ['Window', e.window],
  ['Runtime class', e.runtimeClass],
  ['Declaring class', e.declaringClass],
  ['Field', e.field],
  ['Type', e.type],
  ['Text', e.text],
  ['Label', e.label],
  ['Generated name', e.autoName],
  ['Proposed name', e.proposedName],
  ['Source', e.source],
]

function Facts({ names }: { names: Names }) {
  const { counts, baseline } = names
  return (
    <FactRows
      rows={[
        { label: 'Names', value: counts.unnamed > 0 ? `${counts.unnamed} without a name` : 'Each component has a name' },
        { label: 'Proposals', value: counts.proposed > 0 ? `${counts.proposed} with a proposal` : 'No proposal' },
        {
          label: 'Baseline',
          value: !baseline.present
            ? 'No baseline file yet'
            : baseline.newCount > 0
              ? `${baseline.newCount} new since the baseline`
              : 'Nothing new since the baseline',
        },
      ]}
    />
  )
}

/** The question of `Write baseline`: what the write changes in the file. */
function baselineQuestion({ baseline }: Names): string {
  if (!baseline.present) return `Write the baseline? It gets ${plural(baseline.results, 'result')}.`
  const parts = [
    baseline.newCount > 0 ? `${plural(baseline.newCount, 'new result')} ${baseline.newCount === 1 ? 'joins' : 'join'} it.` : '',
    baseline.notFound > 0
      ? `${baseline.notFound === 1 ? '1 entry that was' : `${baseline.notFound} entries that were`} not found ${baseline.notFound === 1 ? 'leaves' : 'leave'} it.`
      : '',
  ].filter(Boolean)
  return ['Write the baseline?', ...(parts.length > 0 ? parts : ['Nothing in it changes.'])].join(' ')
}

function Baseline({ names, sessionId }: { names: Names; sessionId: string }) {
  const { revalidate } = useRevalidator()
  const [asking, setAsking] = useState(false)
  const writeButton = useRef<HTMLButtonElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function write() {
    setBusy(true)
    setError(null)
    try {
      await writeBaseline(sessionId)
      setAsking(false)
      await revalidate()
    } catch (failure) {
      setError(failure instanceof ApiFailure || failure instanceof Error ? withoutPrefix(failure.message) : 'The baseline was not written.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="baseline">
      {asking ? (
        <Ask
          question={baselineQuestion(names)}
          label="Write the baseline"
          confirm="Write"
          cancel="Cancel"
          busy={busy}
          error={error}
          onConfirm={() => void write()}
          onCancel={() => setAsking(false)}
          opener={writeButton}
        />
      ) : (
        <>
          <button
            type="button"
            className="btn btn--plain"
            disabled={!names.canWrite}
            aria-describedby={names.canWrite ? 'baseline-writes' : undefined}
            ref={writeButton}
            onClick={() => {
              setError(null)
              setAsking(true)
            }}
          >
            Write baseline
          </button>
          {names.canWrite ? (
            <p className="writes" id="baseline-writes">
              Writes the baseline file. You can take it back.
            </p>
          ) : (
            <p className="hint">No lint data yet. Record a scenario or run the session.</p>
          )}
        </>
      )}
      {names.undo ? (
        <UndoLine
          key={names.undo.at}
          undo={names.undo}
          onUndo={async () => {
            await undoBaseline(sessionId)
            await revalidate()
          }}
        />
      ) : null}
    </div>
  )
}

function Entry({ item, baseline }: { item: LintRow; baseline: boolean }) {
  const entry = safe(item)
  const fields = fieldsOf(entry).filter((f): f is [string, string] => f[1] !== undefined && f[1] !== '')
  return (
    <li>
      <details className="nrow">
        <summary>
          <span className="nrow__window">{entry.window}</span>
          <span className="nrow__component">{componentOf(entry)}</span>
          <span className="nrow__proposal">
            {entry.proposedName ? <span className="mono">{entry.proposedName}</span> : <span className="muted">No proposal</span>}
          </span>
          <span className="nrow__mark">{baseline && entry.state === 'new' ? <span className="mark">new</span> : null}</span>
          <Icon name="right" className="chev" />
        </summary>
        <dl className="readonly nrow__fields">
          {fields.map(([label, value]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd className="mono">{value}</dd>
            </div>
          ))}
        </dl>
      </details>
    </li>
  )
}

export function NamesPage() {
  const names = useLoaderData() as Names
  const { summary } = useSession()
  useTitle('Names')
  return (
    <div className="solo">
      <Panel level={1} label="Names" count={names.entries.length > 0 ? names.entries.length : undefined}>
        {names.entries.length > 0 ? <Facts names={names} /> : null}
        <div className="write">
          <Baseline names={names} sessionId={summary.id} />
        </div>
        {names.entries.length === 0 ? (
          <div className="pad">
            <PageState.Empty title="No component to show">
              The names come from the scenarios. Record a scenario and save it, and its components show here.
            </PageState.Empty>
          </div>
        ) : (
          <>
            <ul className="nrows">
              {names.entries.map((entry, index) => (
                // biome-ignore lint/suspicious/noArrayIndexKey: the server gives the results no id, and two results can be equal; the list does not change order
                <Entry key={index} item={entry} baseline={names.baseline.present} />
              ))}
            </ul>
            <p className="names-download">
              <a className="btn btn--plain" href={namesPatchUrl(summary.id)} download>
                Download names.patch
              </a>
            </p>
          </>
        )}
      </Panel>
    </div>
  )
}
