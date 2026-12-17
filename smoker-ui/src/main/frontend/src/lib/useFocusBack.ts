import { type RefObject, useEffect, useRef } from 'react'

/** True when no element has the focus: the body has it, or the element that had it left the page. */
export const focusLost = () => {
  const active = document.activeElement
  return active === null || active === document.body || !active.isConnected
}

/**
 * The focus after a control or a form went (spec section 11): back to the control that opened it, or to the selected step
 * row (the list box) or the heading of the steps when that control is gone. It waits while the control is not available
 * (`Saving…`) and while the end question is open (`afterAsk`). It gives up when the user put the focus on another element, and
 * when the focus never left the opener and the target is available again (so a later loss does not pull the focus to it).
 * Gives the function that sets the target; the effect runs after each render of the page.
 */
export function useFocusBack(
  asking: boolean,
  listRef: RefObject<HTMLElement | null>,
  stepsHead: RefObject<HTMLElement | null>,
): (target: () => HTMLElement | null, afterAsk?: boolean) => void {
  const focusBack = useRef<{ target: () => HTMLElement | null; from: Element | null; afterAsk: boolean } | null>(null)
  function giveFocusBack(target: () => HTMLElement | null, afterAsk = false) {
    focusBack.current = { target, from: document.activeElement, afterAsk }
  }
  useEffect(() => {
    const back = focusBack.current
    if (back === null || (back.afterAsk && asking)) return
    if (!focusLost()) {
      const target = back.target()
      if (document.activeElement !== back.from || (target !== null && (target as HTMLButtonElement).disabled !== true)) focusBack.current = null
      return
    }
    const element = back.target() ?? listRef.current ?? stepsHead.current
    if (element === null || (element as HTMLButtonElement).disabled === true) return
    focusBack.current = null
    element.focus()
  })
  return giveFocusBack
}
