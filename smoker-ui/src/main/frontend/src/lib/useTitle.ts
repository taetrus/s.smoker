import { useEffect } from 'react'

/** The title of the browser tab: `<title> - s.smoker`. */
export function useTitle(title: string) {
  useEffect(() => {
    document.title = `${title} - s.smoker`
  }, [title])
}
