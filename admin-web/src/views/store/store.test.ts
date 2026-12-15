import { describe, expect, it } from 'vitest'
import {
  buildUniformBusinessHours,
  formatBusinessHoursSummary,
  formatFullAddress,
  shortTime,
  validatePickupRules,
} from './store'

describe('store helpers', () => {
  it('formats short times and business hours summary', () => {
    expect(shortTime('09:00:00')).toBe('09:00')
    expect(formatBusinessHoursSummary([])).toBe('未设置')
    expect(formatBusinessHoursSummary(buildUniformBusinessHours('09:00', '21:30'))).toBe('每天 09:00 - 21:30')
    expect(formatBusinessHoursSummary([{ weekday: 1, open: '10:00:00', close: '20:00:00' }])).toBe('10:00 - 20:00')
  })

  it('formats full address', () => {
    expect(
      formatFullAddress({
        provinceName: '上海市',
        cityName: '市辖区',
        districtName: '静安区',
        address: '愚园路 188 号',
      }),
    ).toBe('上海市 市辖区 静安区 愚园路 188 号')
    expect(formatFullAddress({ provinceName: null, cityName: null, districtName: null, address: null })).toBe('未填写地址')
  })

  it('validates pickup slot rules', () => {
    expect(
      validatePickupRules([
        { weekdays: [1, 2, 3], startTime: '09:00', endTime: '21:00', slotMinutes: 60, capacityPerSlot: 10 },
      ]),
    ).toBeNull()
    expect(
      validatePickupRules([
        { weekdays: [], startTime: '09:00', endTime: '21:00', slotMinutes: 60, capacityPerSlot: 10 },
      ]),
    ).toContain('适用星期')
    expect(
      validatePickupRules([
        { weekdays: [1], startTime: '18:00', endTime: '10:00', slotMinutes: 60, capacityPerSlot: 10 },
      ]),
    ).toContain('结束时间')
  })
})
