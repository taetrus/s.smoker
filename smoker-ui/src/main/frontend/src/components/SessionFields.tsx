import type { ReactNode } from 'react'
import { Field } from './Field.tsx'

export type SessionValues = { name: string; app: string; workDir: string; log: string; failLevel: string }
export type SessionErrors = Partial<Record<keyof SessionValues | 'path' | 'keepRuns', string>>

const levels = ['TRACE', 'DEBUG', 'INFO', 'WARN', 'ERROR']

/** One file for each line, no empty line. */
export const logLines = (text: string) =>
  text
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line !== '')

/**
 * The fields of a session that both forms have. `afterName` and `atEnd` take the fields of one form only.
 * `create` has a work folder that can stay empty.
 */
export function SessionFields({
  prefix,
  values,
  errors,
  onChange,
  create,
  afterName,
  atEnd,
}: {
  prefix: string
  values: SessionValues
  errors: SessionErrors
  onChange: (next: SessionValues) => void
  create: boolean
  afterName?: ReactNode
  atEnd?: ReactNode
}) {
  const set = (key: keyof SessionValues) => (value: string) => onChange({ ...values, [key]: value })
  const id = (key: string) => `${prefix}-${key}`
  return (
    <>
      <Field id={id('name')} label="Name" error={errors.name}>
        {(p) => <input {...p} type="text" value={values.name} onChange={(e) => set('name')(e.target.value)} />}
      </Field>
      {afterName}
      <Field id={id('app')} label="Application command" hint="The command that starts the application." error={errors.app}>
        {(p) => <input {...p} type="text" className="mono" value={values.app} onChange={(e) => set('app')(e.target.value)} />}
      </Field>
      <Field
        id={id('workDir')}
        label="Work folder"
        hint={create ? 'An absolute path. Empty means the session folder.' : 'An absolute path.'}
        error={errors.workDir}
      >
        {(p) => <input {...p} type="text" className="mono" value={values.workDir} onChange={(e) => set('workDir')(e.target.value)} />}
      </Field>
      <Field id={id('log')} label="Log files" hint="One file for each line." error={errors.log}>
        {(p) => <textarea {...p} className="mono" rows={3} value={values.log} onChange={(e) => set('log')(e.target.value)} />}
      </Field>
      <Field id={id('failLevel')} label="Fail level" hint="A log event at this level or higher fails the step." error={errors.failLevel}>
        {(p) => (
          <select {...p} value={values.failLevel} onChange={(e) => set('failLevel')(e.target.value)}>
            <option value="">Default (ERROR)</option>
            {levels.map((level) => (
              <option key={level} value={level}>
                {level}
              </option>
            ))}
          </select>
        )}
      </Field>
      {atEnd}
    </>
  )
}
