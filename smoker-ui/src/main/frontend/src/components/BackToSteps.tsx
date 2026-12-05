/**
 * The link of panel 3 to panel 2; it shows below 760 px only (panel 3 comes first there). A click moves the focus to the
 * heading of panel 2, and the browser scrolls it into view. The click adds no history entry, so Back leaves the page at
 * once (final review M-10). Without a script the link is a plain link to the section.
 */
export function BackToSteps({ target }: { target: string }) {
  return (
    <a
      className="link backsteps"
      href={`#${target}`}
      onClick={(event) => {
        const heading = document.getElementById(target)?.querySelector<HTMLElement>('h1, h2')
        if (!heading) return
        event.preventDefault()
        if (!heading.hasAttribute('tabindex')) heading.tabIndex = -1
        heading.focus()
      }}
    >
      Back to the steps
    </a>
  )
}
