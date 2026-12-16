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

test('fast forwards without jumping into a gap or past the live edge', async () => {
  const { forwardTarget } = await import('../src/rewind')
  expect(forwardTarget(130, ranges([120, 150]))).toBe(140)
  expect(forwardTarget(145, ranges([120, 150], [160, 200]))).toBe(149.75)
  expect(forwardTarget(150, ranges([120, 150]))).toBeNull()
})
