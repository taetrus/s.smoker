import { Field } from '../components/Field.tsx'
import type { Draft } from '../lib/scenarioEdit.ts'

export type LimitName = keyof Draft['limits']
const LIMITS: { name: LimitName; label: string }[] = [
  { name: 'startupTimeoutMs', label: 'Startup time limit (ms)' },
  { name: 'quietMs', label: 'Quiet time (ms)' },
  { name: 'stepTimeoutMs', label: 'Step time limit (ms)' },
]
const IGNORE: { name: Exclude<keyof Draft['ignore'], 'fields'>; label: string }[] = [
  { name: 'paths', label: 'Ignored paths' },
  { name: 'attributes', label: 'Ignored attributes' },
  { name: 'valuePatterns', label: 'Ignored value patterns' },
]

/**
 * The tab `Scenario settings` of panel 3 in edit mode: the description, the skip, the limits and the ignore lists of the draft.
 * An edit of a limit clears the limit problems first (`clearLimitErrors`).
 */
export function SettingsTab({ draft, change, limitErrors, clearLimitErrors, fieldsError }: {
  draft: Draft
  change: (next: Draft) => void
  limitErrors: Partial<Record<LimitName, string>>
  clearLimitErrors: () => void
  fieldsError: string | undefined
}) {
  return (
    <div className="edset">
      <Field id="edit-description" label="Description">
        {(p) => <input {...p} type="text" value={draft.description} onChange={(e) => change({ ...draft, description: e.target.value })} />}
      </Field>
      <div className="checks">
        <label>
          <input type="checkbox" checked={draft.skip} onChange={(e) => change({ ...draft, skip: e.target.checked })} />
          Skip this scenario
        </label>
      </div>
      <Field id="edit-skipReason" label="Reason">
        {(p) => <input {...p} type="text" value={draft.skipReason} onChange={(e) => change({ ...draft, skipReason: e.target.value })} />}
      </Field>
      {LIMITS.map(({ name: limit, label }) => (
        <Field key={limit} id={`edit-${limit}`} label={label} error={limitErrors[limit]}>
          {(p) => (
            <input
              {...p}
              className="narrow"
              type="text"
              inputMode="numeric"
              value={draft.limits[limit]}
              data-problem={limitErrors[limit] ? true : undefined}
              onChange={(e) => {
                clearLimitErrors()
                change({ ...draft, limits: { ...draft.limits, [limit]: e.target.value } })
              }}
            />
          )}
        </Field>
      ))}
      {IGNORE.map(({ name: list, label }) => (
        <Field key={list} id={`edit-ignore-${list}`} label={label} hint="One entry on each line.">
          {(p) => (
            <textarea
              {...p}
              className="mono"
              rows={3}
              value={draft.ignore[list]}
              onChange={(e) => change({ ...draft, ignore: { ...draft.ignore, [list]: e.target.value } })}
            />
          )}
        </Field>
      ))}
      <Field
        id="edit-ignore-fields"
        label="Ignored attributes of a component"
        hint={'One rule on each line: the attributes, a space, the path regex. Example: text @SettingsDialog\\.modelField$'}
        error={fieldsError}
      >
        {(p) => (
          <textarea
            {...p}
            className="mono"
            rows={3}
            value={draft.ignore.fields}
            data-problem={fieldsError ? true : undefined}
            onChange={(e) => change({ ...draft, ignore: { ...draft.ignore, fields: e.target.value } })}
          />
        )}
      </Field>
    </div>
  )
}
