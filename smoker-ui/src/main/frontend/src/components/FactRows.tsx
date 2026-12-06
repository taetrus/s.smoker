import type { ReactNode } from 'react'

/**
 * Fact rows: a fixed label in capitals and its value. `dataKey`: the label is data (a key of a JSON file): it shows exactly as
 * written, in mono, without the capitals.
 */
export function FactRows({ rows }: { rows: { label: string; value: ReactNode; dataKey?: boolean }[] }) {
  return (
    <dl className="kvs">
      {rows.map((row) => (
        <div className="kv" key={row.label}>
          <dt className={row.dataKey ? 'kv__key mono' : undefined}>{row.label}</dt>
          <dd>{row.value}</dd>
        </div>
      ))}
    </dl>
  )
}
