import { describe, expect, it } from 'vitest'
import {
  createEmptyCouponForm,
  formatCouponBenefit,
  formatCouponValidity,
  formatStoreScope,
  validateAndBuildCouponPayload,
} from './coupon'

describe('coupon helpers', () => {
  it('formats amount-off and discount coupon benefits', () => {
    expect(
      formatCouponBenefit({
        type: 'AMOUNT_OFF',
        thresholdAmount: 20000,
        discountAmount: 3000,
        discountRate: null,
        maxDiscountAmount: null,
      }),
    ).toBe('满 ¥200 减 ¥30')

    expect(
      formatCouponBenefit({
        type: 'AMOUNT_OFF',
        thresholdAmount: 0,
        discountAmount: 550,
        discountRate: null,
        maxDiscountAmount: null,
      }),
    ).toBe('无门槛减 ¥5.50')

    expect(
      formatCouponBenefit({
        type: 'DISCOUNT',
        thresholdAmount: 0,
        discountAmount: null,
        discountRate: 88,
        maxDiscountAmount: null,
      }),
    ).toBe('8.8 折（无门槛）')

    expect(
      formatCouponBenefit({
        type: 'DISCOUNT',
        thresholdAmount: 10000,
        discountAmount: null,
        discountRate: 85,
        maxDiscountAmount: 2000,
      }),
    ).toBe('8.5 折（满 ¥100，封顶 ¥20）')
  })

  it('formats validity and store scope', () => {
    expect(
      formatCouponValidity({ validType: 'RELATIVE', validDays: 15, validStart: null, validEnd: null }),
    ).toBe('领取后 15 天内有效')
    expect(
      formatCouponValidity({
        validType: 'FIXED',
        validDays: null,
        validStart: '2026-12-01T00:00:00+08:00',
        validEnd: '2026-12-31T23:59:59+08:00',
      }),
    ).toBe('2026-12-01 ~ 2026-12-31')

    const storeNames = new Map([
      ['1', '静安寺'],
      ['2', '新天地'],
    ])
    expect(formatStoreScope({ storeScope: 'ALL', storeIds: [] }, storeNames, 3)).toBe('全部 3 家门店')
    expect(formatStoreScope({ storeScope: 'SPECIFIED', storeIds: ['1', '2'] }, storeNames, 3)).toBe('静安寺 / 新天地')
  })

  it('validates and builds save payload in fen', () => {
    const form = createEmptyCouponForm()
    form.name = '冬日满200减30'
    form.thresholdYuan = 200
    form.discountYuan = 30
    form.totalQty = 500
    form.perCustomerLimit = 2

    const { payload, error } = validateAndBuildCouponPayload(form)
    expect(error).toBeUndefined()
    expect(payload).toMatchObject({
      name: '冬日满200减30',
      type: 'AMOUNT_OFF',
      thresholdAmount: 20000,
      discountAmount: 3000,
      validType: 'RELATIVE',
      validDays: 15,
      totalQty: 500,
      perCustomerLimit: 2,
    })

    // 已发放 50 张时 totalQty 不能小于 50
    form.totalQty = 40
    expect(validateAndBuildCouponPayload(form, 50).error).toContain('50')
  })
})
