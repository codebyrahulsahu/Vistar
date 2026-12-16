/** Seek only within the provider's current DVR window, never beyond its start. */
export function rewindTarget(current: number, ranges: Pick<TimeRanges, 'length' | 'start' | 'end'>): number | null {
  if (!Number.isFinite(current)) return null
  for (let i = ranges.length - 1; i >= 0; i--) {
    const start = ranges.start(i), end = ranges.end(i)
    if (current > start && current <= end + 0.25) return Math.max(start, current - 10)
  }
  return null
}
