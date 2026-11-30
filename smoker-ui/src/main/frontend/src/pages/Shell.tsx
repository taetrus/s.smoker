import { useEffect, useState } from 'react'
import { Outlet, useNavigation } from 'react-router'

/** After this time a navigation counts as slow. A fast one shows no sign of loading. */
const SLOW_MS = 200

/**
 * Around every page. During a slow navigation the present page stays, marked with aria-busy and dimmed,
 * and a thin line shows at the top of the window. No spinner, and no motion.
 */
export function Shell() {
  const loading = useNavigation().state === 'loading'
  const [slow, setSlow] = useState(false)
  useEffect(() => {
    if (!loading) return
    const timer = window.setTimeout(() => setSlow(true), SLOW_MS)
    return () => {
      window.clearTimeout(timer)
      setSlow(false)
    }
  }, [loading])
  return (
    <>
      {slow ? <div className="pending" role="status" aria-label="Loading" /> : null}
      <div className="shell" aria-busy={slow}>
        <Outlet />
      </div>
    </>
  )
}
