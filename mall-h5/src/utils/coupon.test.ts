import { describe, expect, it } from 'vitest'
import {
  expiringDaysLeft,
  formatCouponValue,
  formatMemberCouponDateLine,
  formatScopeSummary,
  formatTemplateValidity,
  formatThreshold,
  remainingPercent,
} from './coupon'

describe('mall-h5 coupon utils', () => {
  it('formats coupon face value, threshold, scope and validity', () => {
    expect(formatCouponValue('AMOUNT_OFF', 3000, null)).toEqual({ prefix: '¥', main: '30', suffix: '' })
    expect(formatCouponValue('DISCOUNT', null, 88)).toEqual({ prefix: '', main: '8.8', suffix: '折' })
    expect(formatThreshold(20000)).toBe('满200可用')
    expect(formatThreshold(0)).toBe('无门槛')
    expect(formatScopeSummary('ALL', 'ALL')).toBe('全部门店 · 全场商品通用')
    expect(formatScopeSummary('SPECIFIED', 'SPECIFIED')).toBe('指定门店 · 指定商品可用')
    expect(
      formatTemplateValidity({ validType: 'RELATIVE', validDays: 15, validStart: null, validEnd: null }),
    ).toBe('领取后 15 天内有效')
    expect(
      formatTemplateValidity({
        validType: 'FIXED',
        validDays: null,
        validStart: '2026-12-15T00:00:00+08:00',
        validEnd: '2026-12-31T23:59:59+08:00',
      }),
    ).toBe('2026.12.15–2026.12.31')
  })

  it('computes remaining percent, expiring soon days, and member coupon date line', () => {
    expect(remainingPercent(100, 32)).toBe(68)
    expect(remainingPercent(100, 100)).toBe(0)

    const now = Date.parse('2026-12-15T10:00:00+08:00')
    expect(expiringDaysLeft('2026-12-17T10:00:00+08:00', now)).toBe(2)
    expect(expiringDaysLeft('2026-12-25T10:00:00+08:00', now)).toBeNull()
    expect(expiringDaysLeft('2026-12-14T10:00:00+08:00', now)).toBeNull()

    expect(
      formatMemberCouponDateLine({ status: 'UNUSED', validEnd: '2026-12-30T23:59:59+08:00', usedAt: null }),
    ).toBe('有效期至 2026.12.30')
    expect(
      formatMemberCouponDateLine({ status: 'EXPIRED', validEnd: '2026-11-30T23:59:59+08:00', usedAt: null }),
    ).toBe('已于 2026.11.30 过期')
  })
})
