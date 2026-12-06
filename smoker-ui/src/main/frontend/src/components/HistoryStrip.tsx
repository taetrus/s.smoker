import { Link } from 'react-router'
import type { Status } from '../types.ts'
import { formatTime } from '../lib/time.ts'
import { statusWords } from './StatusMark.tsx'

type Item = { runId: string; startedAt: number; status: Status | 'NONE' }

const cellOf = (status: Item['status']) =>
  status === 'PASS' ? 'pass' : status === 'FAIL' || status === 'ERROR' || status === 'HANG' ? 'fail' : 'none'

/** The runs of a step or scenario, the newest at the right. `items` come newest first. */
export function HistoryStrip({ items, to, now }: { items: Item[]; to: (runId: string) => string; now?: number }) {
  if (items.length === 0) return null
  const at = now ?? Date.now()
  return (
    <div className="strip">
      {[...items].reverse().map((item) => (
        <Link
          key={item.runId}
          to={to(item.runId)}
          data-cell={cellOf(item.status)}
          aria-label={`Run ${formatTime(item.startedAt, at)}: ${statusWords[item.status]}`}
        />
      ))}
    </div>
  )
}
