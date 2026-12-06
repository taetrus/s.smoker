import { useEffect, useId, type ReactNode } from 'react'
import { useBuildChoice } from '../lib/buildChoice.ts'
import type { Builds } from '../types.ts'

/** No build to run: the session uses the token, and neither a default nor a build in the list exists. */
export const noBuild = (builds: Builds) => builds.token && !builds.default && builds.list.length === 0

const newest = (builds: Builds) => builds.list.reduce<Builds['list'][number] | undefined>((a, b) => (a === undefined || b.modifiedAt > a.modifiedAt ? b : a), undefined)

/** The build of a run or a recording. Nothing when the session has no token or no build exists. The default is the first option. */
export function BuildSelect({ id, builds }: { id: string; builds: Builds }): ReactNode {
  const [choice, setChoice] = useBuildChoice(id)
  const selectId = useId()
  const fallback = builds.default ? undefined : newest(builds)?.name
  // Without a default the select shows the newest build, so the choice must hold it.
  useEffect(() => {
    if (builds.token && choice === undefined && fallback !== undefined) setChoice(fallback)
  }, [builds.token, choice, fallback, setChoice])
  if (!builds.token || (!builds.default && builds.list.length === 0)) return null
  const known = choice === undefined || builds.list.some((b) => b.name === choice)
  const value = choice !== undefined && known ? choice : builds.default ? '' : (fallback ?? '')
  return (
    <div className="buildselect">
      <label htmlFor={selectId}>Build</label>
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
