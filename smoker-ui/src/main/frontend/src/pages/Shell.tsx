import { useEffect, useState } from 'react'
import { Outlet, useNavigation } from 'react-router'
import { AppBar } from '../components/AppBar.tsx'
import { LiveRunProvider } from '../lib/liveRun.tsx'

/** After this time a navigation counts as slow. A fast one shows no sign of loading. */
const SLOW_MS = 200

/**
 * The frame of every page: a skip link, the top bar and `main`, which fills the rest of the window. During a slow navigation the present page stays, marked with aria-busy and dimmed,
 * and a thin line shows at the top of the window. No spinner, and no motion. The frame holds the one run stream of the session (`LiveRunProvider`).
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
    <LiveRunProvider>
      <a className="skip" href="#main">
        Skip to the content
      </a>
      {slow ? <div className="pending" role="status" aria-label="Loading" /> : null}
      <AppBar />
      <main id="main" className="frame" tabIndex={-1} aria-busy={slow}>
        <Outlet />
      </main>
    </LiveRunProvider>
  )
}
