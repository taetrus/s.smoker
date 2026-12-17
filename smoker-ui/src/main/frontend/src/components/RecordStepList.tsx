import { type KeyboardEvent, type Ref, useEffect, useId } from 'react'
import type { RecStep } from '../types.ts'
import { scrollRowIntoView } from '../lib/scroll.ts'

/** The golden mark of a step as text (spec section 7.2). A step with a golden has none. */
const MARKS: Record<RecStep['golden'], string | null> = {
  ok: null,
  pending: 'snapshot pending…',
  beforeWait: 'no snapshot: WAIT_FOR follows',
  none: 'no golden: run and approve',
}

/** Blocks of steps: a step with a group starts a block, as on the scenario workbench and in the editor. */
function blocks(steps: RecStep[]): { group?: string; steps: RecStep[] }[] {
  const result: { group?: string; steps: RecStep[] }[] = []
  for (const step of steps) {
    const last = result.at(-1)
    if (step.group || !last) result.push({ group: step.group || undefined, steps: [step] })
    else last.steps.push(step)
  }
  return result
}

/**
 * The steps of a recording as one list box: one tab stop, the arrow keys, Home and End move the selection.
 * A group shows as a header line. The page holds the selection by step id. The rows have the look of `Row` (32 px, the id in
 * mono, the golden mark at the right); they are options of the list box, not links, so they do not use `Row` itself.
 */
export function RecordStepList({
  steps,
  selected,
  onSelect,
  ref,
}: {
  steps: RecStep[]
  selected: string | null
  onSelect: (id: string) => void
  ref?: Ref<HTMLDivElement>
}) {
  const base = useId()
  const optionId = (id: string) => `${base}-${id}`
  const index = steps.findIndex((s) => s.id === selected)

  useEffect(() => {
    if (selected !== null) scrollRowIntoView(document.getElementById(optionId(selected)))
  })

  function onKeyDown(event: KeyboardEvent) {
    const last = steps.length - 1
    let next: number
    if (event.key === 'ArrowDown') next = index < 0 ? 0 : Math.min(index + 1, last)
    else if (event.key === 'ArrowUp') next = index < 0 ? 0 : Math.max(index - 1, 0)
    else if (event.key === 'Home') next = 0
    else if (event.key === 'End') next = last
    else return
    event.preventDefault()
    if (next !== index && steps[next]) onSelect(steps[next].id)
  }

  return (
    <div
      ref={ref}
      className="reclist"
      role="listbox"
      tabIndex={0}
      aria-label="Steps"
      aria-activedescendant={selected !== null && index >= 0 ? optionId(selected) : undefined}
      onKeyDown={onKeyDown}
    >
      {blocks(steps).map((block, n) => {
        const headId = `${base}-g${n}`
        return (
          // biome-ignore lint/suspicious/noArrayIndexKey: the place of a block; a key of a step id changes which rows React keeps after a delete
          <ul key={n} className="rl" role={block.group ? 'group' : 'none'} aria-labelledby={block.group ? headId : undefined}>
            {block.group ? (
              <li role="presentation" id={headId} className="grp">
                {block.group}
              </li>
            ) : null}
            {block.steps.map((step) => {
              const mark = MARKS[step.golden]
              const isSelected = step.id === selected
              return (
                <li
                  key={step.id}
                  id={optionId(step.id)}
                  role="option"
                  aria-selected={isSelected}
                  className={isSelected ? 'r r--sel reclist__step' : 'r reclist__step'}
                  onClick={() => onSelect(step.id)}
                >
                  <span className="r__main">
                    <span className="r__id">{step.id}</span>
                    {/* an unnamed step shows its action: data, so in mono (spec section 5.2) */}
                    {step.action === step.name ? (
                      <span className="r__name mono">{step.action}</span>
                    ) : (
                      <span className="r__name">
                        {step.name}
                        <small className="mono">{step.action}</small>
                      </span>
                    )}
                    {mark ? <span className={step.golden === 'none' ? 'r__value tag tag--warn' : 'r__value tag'}>{mark}</span> : null}
                  </span>
                </li>
              )
            })}
          </ul>
        )
      })}
    </div>
  )
}
