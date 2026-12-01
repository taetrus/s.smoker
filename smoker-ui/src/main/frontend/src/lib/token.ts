const KEY = 'smoker.token'

// The token also stays in memory: a browser without storage still operates for this tab.
let current: string | null = null

function stored(): string | null {
  try {
    return localStorage.getItem(KEY)
  } catch {
    return null
  }
}

/** Reads `token` from the address, keeps it, and removes it from the address. The other parameters stay. */
export function takeTokenFromAddress(): void {
  const url = new URL(location.href)
  const found = url.searchParams.get('token')
  if (found === null || found === '') return
  current = found
  try {
    localStorage.setItem(KEY, found)
  } catch {
    // no storage: the token stays in memory
  }
  url.searchParams.delete('token')
  history.replaceState(history.state, '', url.pathname + url.search + url.hash)
}

/** The token of this page, or null. */
export function token(): string | null {
  return current ?? stored()
}

/** For an address that the browser loads itself (a link, an image). A `fetch` request uses the header. */
export function withToken(url: string): string {
  const t = token()
  if (t === null) return url
  return url + (url.includes('?') ? '&' : '?') + 'token=' + encodeURIComponent(t)
}
