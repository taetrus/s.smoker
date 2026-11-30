import type { ReactNode } from 'react'
import { Rows } from './Rows.tsx'

/**
 * Blocks of steps in the sequence of the scenario. A step with a group starts a block (a repeated name starts a new
 * one); the steps after it belong to it until the next step with a group (README, "Step"; `Step.group`).
 * Steps before the first group form a block with no heading.
 */
function blocks<T extends { group?: string }>(steps: T[]): { group?: string; steps: T[] }[] {
  const result: { group?: string; steps: T[] }[] = []
  for (const step of steps) {
    const last = result.at(-1)
    if (step.group || !last) result.push({ group: step.group || undefined, steps: [step] })
    else last.steps.push(step)
  }
  return result
}

/** The steps of a scenario as blocks. A block that a group starts has the group name as heading. `row` makes one `RowLink` for a step. */
export function StepGroups<T extends { id: string; group?: string }>({
  steps,
  row,
}: {
  steps: T[]
  row: (step: T) => ReactNode
}) {
  return (
    <>
      {blocks(steps).map((block, index) => (
        <section key={index} className="steps-block">
          {block.group ? <h2 className="group">{block.group}</h2> : null}
          <Rows>{block.steps.map(row)}</Rows>
        </section>
      ))}
    </>
  )
}
