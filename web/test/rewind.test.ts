import { expect, test } from 'vitest'
import { rewindTarget } from '../src/rewind'
const ranges = (...r: [number, number][]) => ({ length: r.length, start: (i: number) => r[i][0], end: (i: number) => r[i][1] })
test('rewinds ten seconds per press', () => {
  const live = ranges([100, 200])
  expect(rewindTarget(200, live)).toBe(190)
  expect(rewindTarget(190, live)).toBe(180)
})
test('clamps within the current seekable range', () => {
  expect(rewindTarget(123, ranges([0, 50], [120, 150]))).toBe(120)
})
test('does not seek without DVR or at the start of the range', () => {
  expect(rewindTarget(100, ranges())).toBeNull()
  expect(rewindTarget(100, ranges([100, 110]))).toBeNull()
})
