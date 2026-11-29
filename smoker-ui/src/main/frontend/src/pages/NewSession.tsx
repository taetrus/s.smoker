import { type FormEvent, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { ApiFailure, createSession } from '../api.ts'
import { Field, FormError } from '../components/Field.tsx'
import { Page } from '../components/Page.tsx'
import { logLines, SessionFields, type SessionErrors, type SessionValues } from '../components/SessionFields.tsx'
import { TabPanel, Tabs } from '../components/Tabs.tsx'
import { TopBar } from '../components/TopBar.tsx'
import { paths } from '../lib/paths.ts'

const FOLDER_HINT = 'Type or paste the full path of the folder. A browser cannot pick a folder.'
const empty: SessionValues = { name: '', app: '', workDir: '', log: '', failLevel: '' }

const messageOf = (failure: unknown) => (failure instanceof Error ? failure.message : 'Something went wrong.')

function CreateForm() {
  const navigate = useNavigate()
  const [values, setValues] = useState(empty)
  const [path, setPath] = useState('')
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
    if (Object.keys(found).length > 0) return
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
    <form className="form" onSubmit={submit} noValidate>
      <SessionFields
        prefix="create"
        values={values}
        errors={errors}
        onChange={setValues}
        create
        afterName={
          <Field id="create-path" label="Folder" hint={FOLDER_HINT} error={errors.path}>
            {(p) => <input {...p} type="text" className="mono" value={path} onChange={(e) => setPath(e.target.value)} />}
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

function AddForm() {
  const navigate = useNavigate()
  const [path, setPath] = useState('')
  const [name, setName] = useState('')
  const [needsName, setNeedsName] = useState(false)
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
    if (Object.keys(found).length > 0) return
    setBusy(true)
    try {
      const added = await createSession(
        needsName ? { mode: 'add', path: path.trim(), name: name.trim() } : { mode: 'add', path: path.trim() },
      )
      void navigate(paths.session(added.id))
    } catch (failure) {
      if (!needsName && failure instanceof ApiFailure && failure.message.includes("'name' is required")) {
        setNeedsName(true)
      } else {
        setError({ message: messageOf(failure) })
      }
      setBusy(false)
    }
  }

  return (
    <form className="form" onSubmit={submit} noValidate>
      <Field id="add-path" label="Folder" hint={FOLDER_HINT} error={errors.path}>
        {(p) => <input {...p} type="text" className="mono" value={path} onChange={(e) => setPath(e.target.value)} />}
      </Field>
      {needsName ? (
        <Field id="add-name" label="Name" hint="This folder has no session.json. Enter a name for the session." error={errors.name}>
          {(p) => <input {...p} type="text" ref={nameField} value={name} onChange={(e) => setName(e.target.value)} />}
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
  return (
    <>
      <TopBar crumbs={[{ label: 'Sessions', to: paths.home }, { label: 'New session' }]} />
      <Page title="New session">
        <Tabs items={tabs} active={active} onChange={setActive} label="How to make the session" />
        <TabPanel id={active}>{active === 'create' ? <CreateForm /> : <AddForm />}</TabPanel>
      </Page>
    </>
  )
}
