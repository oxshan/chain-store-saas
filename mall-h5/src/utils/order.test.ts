import { describe, expect, it } from 'vitest'
import type { OrderPreview } from '@/types/order-preview'
import { cartSource, couponAvailable, groupSources, previewRequest, supports, type OrderSource } from './order'

const ids = ['9007199254740993', '2', '3']
const selection = { shopCode: 'shop', storeId: '11', itemIds: ids, fulfillmentType: null }
const lines = ids.map(id => ({
  id, title: id, qty: 2, mainImageUrl: null, specText: null, fulfillmentType: 'BOTH' as const, selected: true, options: [],
}))
const cart = cartSource(selection, [...lines].reverse())!
const direct: OrderSource = {
  kind: 'direct', restriction: 'BOTH', lines: cart.lines,
  items: ids.map(hqSkuId => ({ hqSkuId, qty: 2, options: [{ optionId: '8', value: '花朵' }] })),
}
const conflict: OrderPreview = {
  storeId: '11', fulfillmentType: 'EXPRESS', fulfillmentConflict: true,
  items: [2, 0, 1].map(itemIndex => ({ itemIndex, amounts: null })),
  totals: null, memberCouponId: null, usablePoints: 0, maxPointsAmount: 0, earliestPickupTime: null,
  expectedShipDate: null, availableCoupons: [], unavailableCoupons: [],
  groups: [
    { fulfillmentType: 'PICKUP_ONLY', itemIndexes: [2, 0], itemIds: [ids[2], ids[0]], selectedQty: 4, selectedAmount: 4500 },
    { fulfillmentType: 'EXPRESS_ONLY', itemIndexes: [1], itemIds: [ids[1]], selectedQty: 2, selectedAmount: 3500 },
  ],
}

describe('结算来源和履约范围', () => {
  it('券过期、未生效、失效时均不能确认', () => {
    const coupon = {
      name: '蛋糕券', memberCouponId: ids[0], templateId: '11', type: 'AMOUNT_OFF' as const,
      thresholdAmount: 100, discountAmount: 30, discountRate: null, maxDiscountAmount: null,
      validStart: '2026-12-16T00:00:00+08:00', validEnd: '2026-12-17T00:00:00+08:00',
      usable: true, estimatedDiscountAmount: 30, unusableReason: null,
    }
    const start = Date.parse(coupon.validStart)
    expect(couponAvailable(coupon, start)).toBe(true)
    expect(couponAvailable(coupon, start - 1)).toBe(false)
    expect(couponAvailable(coupon, Date.parse(coupon.validEnd))).toBe(false)
    expect(couponAvailable({ ...coupon, usable: false }, start)).toBe(false)
  })

  it('只取选择的有效行，无分组时合并商品限制', () => {
    const subset = { ...selection, itemIds: [ids[1], ids[0]] }
    const source = cartSource(subset, [{ ...lines[0], fulfillmentType: 'PICKUP_ONLY' }, ...lines.slice(1)])!
    expect(source.restriction).toBe('PICKUP_ONLY')
    expect(supports(source.restriction, 'EXPRESS')).toBe(false)
    expect(supports('EXPRESS_ONLY', 'PICKUP')).toBe(false)
    expect(supports('BOTH', 'PICKUP')).toBe(true)
    expect(supports('BOTH', 'EXPRESS')).toBe(true)
    expect(previewRequest(source, '12', 'PICKUP', '310000')).toEqual({
      cartItemIds: subset.itemIds, storeId: '12', fulfillmentType: 'PICKUP',
    })
    expect(cartSource(selection, lines.slice(1))).toBeNull()
    expect(cartSource({ ...selection, itemIds: ['2', '2'] }, lines)).toBeNull()
    expect(cartSource(selection, lines.map(line => ({ ...line, selected: false })))).toBeNull()
  })

  it.each([cart, direct])('无报价按本次 $kind 顺序缩小来源，原范围不变', source => {
    const groups = conflict.groups.map(group => ({ ...group, itemIds: source.kind === 'cart' ? group.itemIds : [] }))
    const [pickup, express] = groupSources(source, groups)
    expect(pickup.lines.map(line => line.title)).toEqual([ids[2], ids[0]])
    expect(pickup.restriction).toBe('PICKUP_ONLY')
    expect(express.restriction).toBe('EXPRESS_ONLY')
    expect(previewRequest(pickup, '11', 'PICKUP')).toEqual({
      storeId: '11', fulfillmentType: 'PICKUP',
      ...source.kind === 'cart' ? { cartItemIds: [ids[2], ids[0]] } : { items: [direct.items[2], direct.items[0]] },
    })
    expect(source.lines).toHaveLength(3)
  })

  it('拒绝重复、越界、漏行和 ID 不匹配的分组', () => {
    for (const itemIndexes of [[2, 2], [-1, 2], [2, 1], [2], [0, 3], [0, 1]]) {
      expect(groupSources(cart, [{ ...conflict.groups[0], itemIndexes }, conflict.groups[1]])).toEqual([])
    }
    expect(groupSources(direct, conflict.groups)).toEqual([])
  })
})
