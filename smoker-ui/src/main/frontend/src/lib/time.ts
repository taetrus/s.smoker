const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

const two = (n: number) => String(n).padStart(2, '0')

const dayNumber = (d: Date) => Math.round(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 86_400_000)

/** Local time, English month names, 24 h: `today 20:41`, `yesterday 17:02`, `27 Nov 09:30`, `27 Nov 2025 09:30`. */
export function formatTime(ms: number, now: number): string {
  const date = new Date(ms)
  const today = new Date(now)
  const clock = `${two(date.getHours())}:${two(date.getMinutes())}`
  const days = dayNumber(today) - dayNumber(date)
  if (days === 0) return `today ${clock}`
  if (days === 1) return `yesterday ${clock}`
  const year = date.getFullYear() === today.getFullYear() ? '' : ` ${date.getFullYear()}`
  return `${date.getDate()} ${months[date.getMonth()]}${year} ${clock}`
}

/** The times of a list. Times of the same minute get seconds, so that the rows differ: `today 20:07:15`. */
export function formatTimes(list: number[], now: number): string[] {
  const texts = list.map((ms) => formatTime(ms, now))
  return texts.map((text, i) =>
    texts.indexOf(text) === texts.lastIndexOf(text) ? text : `${text}:${two(new Date(list[i]).getSeconds())}`,
  )
}

/** `<1 s`, `41 s`, `3 min`, `1 h 5 min`. */
export function formatDuration(ms: number): string {
  if (!(ms >= 500)) return '<1 s'
  const seconds = Math.round(ms / 1000)
  if (seconds < 60) return `${seconds} s`
  const minutes = Math.round(seconds / 60)
  if (minutes < 60) return `${minutes} min`
  const rest = minutes % 60
  return rest === 0 ? `${Math.floor(minutes / 60)} h` : `${Math.floor(minutes / 60)} h ${rest} min`
}

/** A time limit with its unit: `300 ms`, `30 s`, `1.5 s`. */
export function formatLimit(ms: number): string {
  if (ms < 1000) return `${ms} ms`
  const seconds = ms / 1000
  return `${Number.isInteger(seconds) ? seconds : seconds.toFixed(1)} s`
}
