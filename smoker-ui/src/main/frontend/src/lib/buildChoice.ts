import { useCallback, useSyncExternalStore } from 'react'

/** The build that the user chose, one for each session id. It stays in memory: a reload forgets it. `undefined` is the default. */
const choices = new Map<string, string>()
const listeners = new Set<() => void>()

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => void listeners.delete(listener)
}

/** For tests: forgets all choices. */
export const forgetBuildChoices = () => choices.clear()

export function useBuildChoice(id: string): [string | undefined, (name: string | undefined) => void] {
  const choice = useSyncExternalStore(
    subscribe,
    () => choices.get(id),
    () => undefined,
  )
  const set = useCallback(
    (name: string | undefined) => {
      if (name === undefined) choices.delete(id)
      else choices.set(id, name)
      listeners.forEach((listener) => listener())
    },
    [id],
  )
  return [choice, set]
}
