import { useCallback, useSyncExternalStore } from 'react'
import type { Builds } from '../types.ts'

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
      listeners.forEach((listener) => {
        listener()
      })
    },
    [id],
  )
  return [choice, set]
}

/**
 * The build name that a start request sends: the choice only when the session has the token and the name is in the list.
 * Else `undefined` (the default). A failed read of the builds or a token that left the suite shows no select, so an old
 * choice must not go to the server (WP-14 final review M-1).
 */
export function buildToSend(choice: string | undefined, builds: Builds): string | undefined {
  return builds.token && choice !== undefined && builds.list.some((b) => b.name === choice) ? choice : undefined
}

/** {@link buildToSend} of the stored choice of the session. */
export function useBuildToSend(id: string, builds: Builds): string | undefined {
  const [choice] = useBuildChoice(id)
  return buildToSend(choice, builds)
}
