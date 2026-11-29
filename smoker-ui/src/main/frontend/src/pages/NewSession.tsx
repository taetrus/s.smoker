import { type FormEvent, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { ApiFailure, createSession } from '../api.ts'
import { Field, FormError, useFocusFirstInvalid } from '../components/Field.tsx'
import { Page } from '../components/Page.tsx'
import { logLines, SessionFields, type SessionErrors, type SessionValues } from '../components/SessionFields.tsx'
import { TabPanel, Tabs } from '../components/Tabs.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'

const FOLDER_HINT = 'Type or paste the full path of the folder. A browser cannot pick a folder.'

/**
 * The answer of the server to an add without a name, for a folder that has no session.json. The form compares the
 * whole text. The Java test addWithoutANameOfAFolderWithOnlySuiteJsonGivesTheNameRequiredError (UiApiTest) pins it.
 */
const NAME_REQUIRED = "session: 'name' is required"

/** The input of both forms. The folder is one text for both tabs. A tab switch keeps all of it. */
type Draft = { path: string; create: SessionValues; addName: string; needsName: boolean }
const emptyDraft: Draft = {
  path: '',
  create: { name: '', app: '', workDir: '', log: '', failLevel: '' },
  addName: '',
  needsName: false,
}
type Change = (next: Partial<Draft>) => void

const messageOf = (failure: unknown) => (failure instanceof Error ? failure.message : 'Something went wrong.')

function CreateForm({ draft, change }: { draft: Draft; change: Change }) {
  const navigate = useNavigate()
  const values = draft.create
  const path = draft.path
  const [form, focusInvalid] = useFocusFirstInvalid()
  const [errors, setErrors] = useState<SessionErrors>({})
  const [error, setError] = useState<{ message: string } | null>(null)
  const [busy, setBusy] = useState(false)

  async function submit(event: FormEvent) {
    event.preventDefault()
    const found: SessionErrors = {}
    if (values.name.trim() === '') found.name = 'Enter a name.'
    if (path.trim() === '') found.path = 'Enter the path of the folder.'
    if (values.app.trim() === '') found.app = 'Enter the command that starts the application.'
    setErrors(found)
    setError(null)
    if (Object.keys(found).length > 0) {
      focusInvalid()
      return
    }
    setBusy(true)
    try {
      const created = await createSession({
        mode: 'create',
        path: path.trim(),
        name: values.name.trim(),
        app: values.app.trim(),
        workDir: values.workDir.trim(),
        log: logLines(values.log),
        failLevel: values.failLevel,
      })
      void navigate(paths.session(created.id))
    } catch (failure) {
      setError({ message: messageOf(failure) })
      setBusy(false)
    }
  }

  return (
    <form className="form" onSubmit={submit} noValidate ref={form}>
      <SessionFields
        prefix="create"
        values={values}
        errors={errors}
        onChange={(create) => change({ create })}
        create
        afterName={
          <Field id="create-path" label="Folder" hint={FOLDER_HINT} error={errors.path}>
            {(p) => <input {...p} type="text" className="mono" value={path} onChange={(e) => change({ path: e.target.value })} />}
          </Field>
        }
      />
      <FormError error={error} />
      <div className="form__buttons">
        <button type="submit" className="btn btn--primary" disabled={busy}>
          Create session
        </button>
      </div>
    </form>
  )
}

function AddForm({ draft, change }: { draft: Draft; change: Change }) {
  const navigate = useNavigate()
  const { path, needsName } = draft
  const name = draft.addName
  const [form, focusInvalid] = useFocusFirstInvalid()
  const [errors, setErrors] = useState<SessionErrors>({})
  const [error, setError] = useState<{ message: string } | null>(null)
  const [busy, setBusy] = useState(false)
  const nameField = useRef<HTMLInputElement>(null)

  useEffect(() => {
    if (needsName) nameField.current?.focus()
  }, [needsName])

  async function submit(event: FormEvent) {
    event.preventDefault()
    setError(null)
    const found: SessionErrors = {}
    if (path.trim() === '') found.path = 'Enter the path of the folder.'
    if (needsName && name.trim() === '') found.name = 'Enter a name.'
    setErrors(found)
    if (Object.keys(found).length > 0) {
      focusInvalid()
      return
    }
    setBusy(true)
    try {
      const added = await createSession(
        needsName ? { mode: 'add', path: path.trim(), name: name.trim() } : { mode: 'add', path: path.trim() },
      )
      void navigate(paths.session(added.id))
    } catch (failure) {
      if (!needsName && failure instanceof ApiFailure && failure.message === NAME_REQUIRED) {
        change({ needsName: true })
      } else {
        setError({ message: messageOf(failure) })
      }
      setBusy(false)
    }
  }

  return (
    <form className="form" onSubmit={submit} noValidate ref={form}>
      <Field id="add-path" label="Folder" hint={FOLDER_HINT} error={errors.path}>
        {(p) => <input {...p} type="text" className="mono" value={path} onChange={(e) => change({ path: e.target.value })} />}
      </Field>
      {needsName ? (
        <Field id="add-name" label="Name" hint="This folder has no session.json. Enter a name for the session." error={errors.name}>
          {(p) => <input {...p} type="text" ref={nameField} value={name} onChange={(e) => change({ addName: e.target.value })} />}
        </Field>
      ) : null}
      <FormError error={error} />
      <div className="form__buttons">
        <button type="submit" className="btn btn--primary" disabled={busy}>
          Add session
        </button>
      </div>
    </form>
  )
}

const tabs = [
  { id: 'create', label: 'Create' },
  { id: 'add', label: 'Add a present folder' },
]

export function NewSessionPage() {
  const [active, setActive] = useState('create')
  const [draft, setDraft] = useState(emptyDraft)
  const change: Change = (next) => setDraft((d) => ({ ...d, ...next }))
  return (
    <>
      <TopBar crumbs={[{ label: 'Sessions', to: paths.home }, { label: 'New session' }]} />
      <Page title="New session">
        <Tabs items={tabs} active={active} onChange={setActive} label="How to make the session" />
        <TabPanel id={active}>{active === 'create' ? <CreateForm draft={draft} change={change} /> : <AddForm draft={draft} change={change} />}</TabPanel>
      </Page>
    </>
  )
}
