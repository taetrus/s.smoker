import { type FormEvent, useState } from 'react'
import { AlertMark } from '../components/StatusMark.tsx'
import { useNavigate, useRevalidator } from 'react-router'
import { changeSession } from '../api.ts'
import { Field, FormError, useFocusFirstInvalid } from '../components/Field.tsx'
import { Icon } from '../components/Icon.tsx'
import { FactRows } from '../components/FactRows.tsx'
import { Panel } from '../components/Panel.tsx'
import { RemoveFromList } from '../components/RemoveFromList.tsx'
import { logLines, SessionFields, type SessionErrors, type SessionValues } from '../components/SessionFields.tsx'
import { paths } from '../lib/paths.ts'
import { useTitle } from '../lib/useTitle.ts'
import type { SessionDetail } from '../types.ts'
import { useSession } from './SessionLayout.tsx'

type Values = SessionValues & { keepRuns: string; buildDefault: string; buildDir: string }

const valuesOf = (d: SessionDetail): Values => ({
  name: d.session?.name ?? d.summary.name,
  app: d.basic.app,
  workDir: d.basic.workDir,
  log: d.basic.log.join('\n'),
  failLevel: d.basic.failLevel,
  keepRuns: String(d.session?.keepRuns ?? 0),
  buildDefault: d.session?.buildDefault ?? '',
  buildDir: d.session?.buildDir ?? '',
})

const isRunCount = (text: string) => /^\d+$/.test(text.trim())

/** The fields that the user changed, in the form the server knows. */
function changes(now: Values, was: Values): Record<string, unknown> {
  const body: Record<string, unknown> = {}
  if (now.name !== was.name) body.name = now.name.trim()
  if (now.keepRuns !== was.keepRuns) body.keepRuns = isRunCount(now.keepRuns) ? Number(now.keepRuns.trim()) : now.keepRuns
  if (now.app !== was.app) body.app = now.app.trim()
  if (now.workDir !== was.workDir) body.workDir = now.workDir.trim()
  if (logLines(now.log).join('\n') !== logLines(was.log).join('\n')) body.log = logLines(now.log)
  if (now.failLevel !== was.failLevel) body.failLevel = now.failLevel
  // an empty text removes the field of session.json
  if (now.buildDefault !== was.buildDefault) body.buildDefault = now.buildDefault.trim()
  if (now.buildDir !== was.buildDir) body.buildDir = now.buildDir.trim()
  return body
}

/** The fields of the suite file that this form does not edit. */
function otherSuiteFields(suite: unknown): [string, unknown][] {
  if (typeof suite !== 'object' || suite === null) return []
  const root = suite as Record<string, unknown>
  const agent = typeof root.agentConfig === 'object' && root.agentConfig !== null ? (root.agentConfig as Record<string, unknown>) : {}
  const rest = (o: Record<string, unknown>, skip: string[]) => Object.entries(o).filter(([key]) => !skip.includes(key))
  return [...rest(root, ['app', 'workDir', 'agentConfig']), ...rest(agent, ['log', 'failLevel'])]
}

function SettingsForm({ detail }: { detail: SessionDetail }) {
  const revalidator = useRevalidator()
  const [form, focusInvalid] = useFocusFirstInvalid()
  const [saved, setSaved] = useState(valuesOf(detail))
  const [values, setValues] = useState(saved)
  const [errors, setErrors] = useState<SessionErrors>({})
  const [error, setError] = useState<{ message: string } | null>(null)
  const [done, setDone] = useState(false)
  const [busy, setBusy] = useState(false)
  const body = changes(values, saved)
  const changed = Object.keys(body).length > 0

  function edit(next: Values) {
    setValues(next)
    setDone(false)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!changed) return
    const found: SessionErrors = {}
    if (values.name.trim() === '') found.name = 'Enter a name.'
    if (!isRunCount(values.keepRuns)) found.keepRuns = 'Enter a whole number, 0 or more.'
    setErrors(found)
    setError(null)
    setDone(false)
    if (Object.keys(found).length > 0) {
      focusInvalid()
      return
    }
    setBusy(true)
    try {
      const answer = await changeSession(detail.summary.id, body)
      const next = valuesOf(answer)
      setSaved(next)
      setValues(next)
      setDone(true)
      void revalidator.revalidate()
    } catch (failure) {
      setError({ message: failure instanceof Error ? failure.message : 'Something went wrong.' })
    }
    setBusy(false)
  }

  return (
    <form className="form" onSubmit={submit} noValidate ref={form}>
      <SessionFields
        prefix="settings"
        values={values}
        errors={errors}
        onChange={(next) => edit({ ...values, ...next })}
        create={false}
        atEnd={
          <>
          <Field
            id="settings-keepRuns"
            label="Keep runs"
            hint="0 keeps all runs. Older run folders are deleted."
            error={errors.keepRuns}
          >
            {(p) => (
              <input
                {...p}
                type="number"
                min={0}
                step={1}
                inputMode="numeric"
                className="narrow"
                value={values.keepRuns}
                onChange={(e) => edit({ ...values, keepRuns: e.target.value })}
              />
            )}
          </Field>
          <Field id="settings-buildDefault" label="Default build folder" hint="A run uses the folder at the token {build} of the suite file.">
            {(p) => <input {...p} type="text" className="mono" value={values.buildDefault} onChange={(e) => edit({ ...values, buildDefault: e.target.value })} />}
          </Field>
          <Field id="settings-buildDir" label="Folder of builds" hint="Each folder in it is a build that the pages offer.">
            {(p) => <input {...p} type="text" className="mono" value={values.buildDir} onChange={(e) => edit({ ...values, buildDir: e.target.value })} />}
          </Field>
          </>
        }
      />
      <FormError error={error} />
      <div className="form__buttons">
        <button type="submit" className="btn btn--primary" disabled={!changed || busy}>
          Save
        </button>
        <span className="saved" role="status" aria-live="polite">
          {done ? (
            <>
              <Icon name="check" />
              Saved
            </>
          ) : null}
        </span>
      </div>
    </form>
  )
}

/** The facts of the session files: the folder, the suite file, and the fields of the suite that the form does not edit. */
function SuiteFacts({ detail }: { detail: SessionDetail }) {
  const other = otherSuiteFields(detail.suite)
  const suiteFile = detail.session?.suite ?? 'suite.json'
  const rows = [
    { label: 'Folder', value: <span className="mono">{detail.summary.path}</span> },
    ...other.map(([key, value]) => ({ label: key, dataKey: true, value: <span className="mono">{JSON.stringify(value)}</span> })),
  ]
  return (
    <Panel label="Suite" count={other.length > 0 ? other.length : undefined} className="solo__side">
      <FactRows rows={rows} />
      <p className="hint pad">
        Other fields of the suite are read-only here. Edit {suiteFile} to change them.
      </p>
    </Panel>
  )
}

export function SettingsPage() {
  const detail = useSession()
  const navigate = useNavigate()
  const { summary } = detail
  const goHome = () => void navigate(paths.home)
  useTitle('Settings')
  return (
    <div className="solo solo--form">
      <Panel level={1} label="Settings">
        {detail.session ? (
          <SettingsForm detail={detail} />
        ) : (
          <div className="arow arow--warn" role="alert">
            <AlertMark kind="warn" />
            <span className="arow__text">{summary.error ?? 'The files of this session are not readable.'}</span>
          </div>
        )}
      </Panel>
      {detail.session ? <SuiteFacts detail={detail} /> : null}
      <Panel label="Remove">
        <div className="pad remove">
          <p className="hint">The session leaves the list. The folder and its files stay on the disk.</p>
          <RemoveFromList id={summary.id} name={summary.name} onRemoved={goHome} />
        </div>
      </Panel>
    </div>
  )
}
