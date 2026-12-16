import { expect, it } from 'vitest'
import { shanghaiText, shanghaiTime, slotProblem } from './pickup'

it('上海时区跨日，精确到秒过滤过早、已过、满额、非营业和异常时段', () => {
  expect(shanghaiText(shanghaiTime('2026-12-15T17:00:00Z'))).toBe('2026-12-16 01:00')
  const slot = { date: '2026-12-16', start: '14:00:00', end: '16:00:00', capacity: 5, remaining: 1 }
  const hours = [{ weekday: 3, open: '10:00', close: '16:00' }]
  const earliest = '2026-12-16T14:00:00'
  const now = shanghaiTime('2026-12-16T09:00:00+08:00')
  expect(slotProblem(slot, earliest, hours, now)).toBe('')
  expect(slotProblem(slot, `${earliest}.001`, hours, now)).toBe('不可选')
  expect(slotProblem(slot, earliest, hours, shanghaiTime(earliest) + 1)).toBe('不可选')
  expect(slotProblem({ ...slot, remaining: 0 }, earliest, hours, now)).toBe('已满额')
  expect(slotProblem({ ...slot, end: '16:01' }, earliest, hours, now)).toBe('非营业时间')
  expect(slotProblem({ ...slot, start: slot.end }, earliest, hours, now)).toBe('不可选')
  expect(slotProblem(slot, 'invalid', hours, now)).toBe('不可选')
})
