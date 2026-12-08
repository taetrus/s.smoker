import { useEffect, useId, type ReactNode } from 'react'
import { useBuildChoice } from '../lib/buildChoice.ts'
import type { Builds } from '../types.ts'

/** No build to run: the session uses the token, and neither a default nor a build in the list exists. */
export const noBuild = (builds: Builds) => builds.token && !builds.default && builds.list.length === 0

const newest = (builds: Builds) => builds.list.reduce<Builds['list'][number] | undefined>((a, b) => (a === undefined || b.modifiedAt > a.modifiedAt ? b : a), undefined)

/** The build of a run or a recording. Nothing when the session has no token or no build exists. The default is the first option. */
export function BuildSelect({ id, builds, label = 'Build' }: { id: string; builds: Builds; label?: string }): ReactNode {
  const [choice, setChoice] = useBuildChoice(id)
  const selectId = useId()
  const fallback = builds.default ? undefined : newest(builds)?.name
  // Without a default the select shows the newest build, so the choice must hold it.
  // A chosen name that left the list is dropped: the store stays the one source of what is sent.
  const gone = choice !== undefined && !builds.list.some((b) => b.name === choice)
  useEffect(() => {
    if (!builds.token) return
    if (gone) setChoice(undefined)
    else if (choice === undefined && fallback !== undefined) setChoice(fallback)
  }, [builds.token, choice, fallback, gone, setChoice])
  if (!builds.token || (!builds.default && builds.list.length === 0)) return null
  const value = choice !== undefined && !gone ? choice : builds.default ? '' : (fallback ?? '')
  return (
    <div className="buildselect">
      <label htmlFor={selectId}>{label}</label>
      <select id={selectId} className="buildselect__select" value={value} onChange={(e) => setChoice(e.target.value === '' ? undefined : e.target.value)}>
        {builds.default ? (
          <option value="">{`${builds.default.name} (default${builds.default.exists ? '' : ', not found'})`}</option>
        ) : null}
        {builds.list.map((b) => (
          <option key={b.name} value={b.name}>
            {b.name}
          </option>
        ))}
      </select>
    </div>
  )
}
