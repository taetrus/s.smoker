import { useLoaderData } from 'react-router'
import { namesPatchUrl } from '../api.ts'
import { Icon } from '../components/Icon.tsx'
import { Page } from '../components/Page.tsx'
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
    <ul className="facts">
      <li>{counts.unnamed > 0 ? `${counts.unnamed} without a name` : 'Each component has a name'}</li>
      <li>{counts.proposed > 0 ? `${counts.proposed} with a proposal` : 'No proposal'}</li>
      <li>
        {!baseline.present
          ? 'No baseline file yet'
          : baseline.newCount > 0
            ? `${baseline.newCount} new since the baseline`
            : 'Nothing new since the baseline'}
      </li>
    </ul>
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
  return (
    <Page title="Names">
      {names.entries.length === 0 ? (
        <PageState.Empty title="No component to show">
          The names come from the scenarios. Record a scenario and save it, and its components show here.
        </PageState.Empty>
      ) : (
        <>
          <Facts names={names} />
          <ul className="nrows">
            {names.entries.map((entry, index) => (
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
    </Page>
  )
}
