import type { ReactNode } from 'react'
import { Rows } from './Rows.tsx'

/** Blocks of steps in the sequence of the scenario. A new block starts when the group changes. */
function blocks<T extends { group?: string }>(steps: T[]): { group?: string; steps: T[] }[] {
  const result: { group?: string; steps: T[] }[] = []
  for (const step of steps) {
    const last = result.at(-1)
    if (last && last.group === step.group) last.steps.push(step)
    else result.push({ group: step.group, steps: [step] })
  }
  return result
}

/**
 * The steps of a scenario as blocks with a heading for the group. A block without a group has the heading
 * `Without a group`, but only when at least one step has a group. `row` makes one `RowLink` for a step.
 */
export function StepGroups<T extends { id: string; group?: string }>({
  steps,
  row,
}: {
  steps: T[]
  row: (step: T) => ReactNode
}) {
  const grouped = steps.some((s) => s.group)
  return (
    <>
      {blocks(steps).map((block, index) => (
        <section key={index} className="steps-block">
          {block.group || grouped ? <h2 className="group">{block.group ?? 'Without a group'}</h2> : null}
          <Rows>{block.steps.map(row)}</Rows>
        </section>
      ))}
    </>
  )
}
