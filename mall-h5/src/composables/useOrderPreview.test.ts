import { createPinia, setActivePinia } from 'pinia'
import { effectScope, shallowRef, type EffectScope } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import { clearToken, setToken } from '@/api/session'
import { useCheckoutStore } from '@/stores/useCheckoutStore'
import type { OrderPreview, PreviewAmounts, PreviewCoupon, PreviewRequest } from '@/types/order-preview'
import type { OrderSource } from '@/utils/order'
import { useOrderPreview } from './useOrderPreview'

vi.mock('@/router', () => ({ default: {} }))

const id = '9007199254740993'
const lines = ['蛋糕', '礼盒'].map(title => ({ title, qty: 2, specText: null, mainImageUrl: null }))
const cart: OrderSource = { kind: 'cart', ids: [id, '12'], lines, restriction: 'BOTH' }
const direct: OrderSource = {
  kind: 'direct', restriction: 'BOTH', lines,
  items: [id, '99'].map(hqSkuId => ({ hqSkuId, qty: 2, options: [{ optionId: '123', value: '生日' }] })),
}
const address = { id: '55', provinceCode: '310000', receiverPhone: '保密' }
const initial = { shopCode: 'shop', source: cart, mode: 'EXPRESS' as const, storeId: '11', address }
const amounts: PreviewAmounts = {
  goodsAmount: 13500, fullReductionAmount: 1000, couponAmount: 0, pointsUsed: 0, pointsAmount: 0,
  promotionAmount: 1000, freightAmount: 1300, payAmount: 13800,
}
const coupon: PreviewCoupon = {
  memberCouponId: id, templateId: '42', name: '烘焙优惠券', type: 'AMOUNT_OFF', thresholdAmount: 10000,
  discountAmount: 500, discountRate: null, maxDiscountAmount: null, estimatedDiscountAmount: 500,
  validStart: '2020-01-01T00:00:00+08:00', validEnd: '2099-01-01T00:00:00+08:00', usable: true, unusableReason: null,
}
const baseline: OrderPreview = {
  storeId: '11', fulfillmentType: 'EXPRESS', fulfillmentConflict: false,
  items: [
    { itemIndex: 1, amounts: { ...amounts, goodsAmount: 3500, fullReductionAmount: 0, promotionAmount: 0, freightAmount: 0, payAmount: 3500 } },
    { itemIndex: 0, amounts: { ...amounts, goodsAmount: 10000, freightAmount: 0, payAmount: 9000 } },
  ],
  totals: amounts, groups: [], availableCoupons: [coupon], unavailableCoupons: [], usablePoints: 600, maxPointsAmount: 600,
  memberCouponId: null, earliestPickupTime: null, expectedShipDate: '2026-12-19',
}
const conflict: OrderPreview = {
  ...baseline, fulfillmentConflict: true, totals: null, items: baseline.items.map(item => ({ ...item, amounts: null })),
  availableCoupons: [], usablePoints: 0, maxPointsAmount: 0, expectedShipDate: null,
  groups: [
    { fulfillmentType: 'PICKUP_ONLY', itemIndexes: [1], itemIds: ['12'], selectedQty: 2, selectedAmount: 3500 },
    { fulfillmentType: 'EXPRESS_ONLY', itemIndexes: [0], itemIds: [id], selectedQty: 2, selectedAmount: 10000 },
  ],
}

let scope: EffectScope
beforeEach(() => {
  scope = effectScope()
  vi.stubGlobal('localStorage', { setItem: vi.fn(), removeItem: vi.fn() })
  setToken('customer')
})
afterEach(() => {
  scope.stop()
  vi.useRealTimers()
  clearToken()
  vi.unstubAllGlobals()
})

function setup(answer: (request: PreviewRequest, count: number) => Promise<Partial<OrderPreview> | number>) {
  const context = shallowRef<ReturnType<Parameters<typeof useOrderPreview>[0]>>(initial)
  const seen: PreviewRequest[] = []
  for (const code of ['shop', 'next']) {
    mallHttp(code).axios.defaults.adapter = async config => {
      expect(config.headers.get('Authorization')).toBe('Bearer customer')
      expect(config).toMatchObject({ url: '/orders/preview', method: 'post', baseURL: `/api/mall/v1/${code}` })
      const request = JSON.parse(config.data)
      seen.push(request)
      const result = await answer(request, seen.length)
      return {
        status: 200, statusText: 'OK', config, headers: {},
        data: typeof result === 'number' ? { code: result, msg: '该地区不配送', data: null } : { code: 0, msg: '', data: result },
      }
    }
  }
  const state = scope.run(() => useOrderPreview(() => context.value))!
  const ready = () => vi.waitFor(() => expect(state.loading.value).toBe(false))
  return { ...state, context, seen, ready }
}

describe('顾客订单预览', () => {
  it('登录回跳只接受本店本次清单，换账号和旧清单失效', () => {
    clearToken()
    setActivePinia(createPinia())
    const checkout = useCheckoutStore()
    const shop = { shopCode: 'shop', name: '商城', expressEnabled: true, pickupEnabled: true }
    const order = { shop, storeId: '11', source: direct }
    const key = checkout.start(order).query.checkout
    expect(checkout.find('shop', key)).toBeNull()
    setToken('customer')
    expect(checkout.find('shop', key)).toEqual(order)
    expect(checkout.find('next', key)).toBeNull()
    const next = checkout.start({ ...order, source: cart }).query.checkout
    expect(checkout.find('shop', key)).toBeNull()
    setToken('other')
    expect(checkout.find('shop', next)).toBeNull()
  })

  it('只发选中行与省码，同省换地址和切换来源也刷新，行金额按 itemIndex 归位', async () => {
    const state = setup(async request => ({
      ...baseline, storeId: request.storeId, fulfillmentType: request.fulfillmentType,
      expectedShipDate: request.fulfillmentType === 'PICKUP' ? null : baseline.expectedShipDate,
    }))
    await state.ready()
    expect(state.preview.value).toMatchObject({ availableCoupons: [coupon], unavailableCoupons: [], totals: { promotionAmount: 1000 } })
    expect(state.preview.value?.lines.map(item => [item.title, item.amounts?.payAmount])).toEqual([['蛋糕', 9000], ['礼盒', 3500]])
    expect(state.seen[0]).toEqual({ storeId: '11', fulfillmentType: 'EXPRESS', provinceCode: '310000', cartItemIds: [id, '12'] })
    state.context.value = { ...initial, address: { ...address, id: '56' } }
    await state.ready()
    expect(state.seen[1]).toEqual(state.seen[0])
    state.context.value = { ...initial, source: direct, mode: 'PICKUP', storeId: '12' }
    await state.ready()
    expect(state.seen[2]).toEqual({ storeId: '12', fulfillmentType: 'PICKUP', items: direct.items })
    expect(state.preview.value).toMatchObject({ storeId: '12', fulfillmentType: 'PICKUP' })
    state.context.value = { ...initial, address: undefined }
    expect(state.preview.value).toBeNull()
    state.context.value = { ...initial, source: { ...cart, restriction: 'PICKUP_ONLY' } }
    expect(state.preview.value).toBeNull()
    expect(state.seen).toHaveLength(3)
  })

  it('已选券转为不可用，提示服务端原因并清空报价', async () => {
    const state = setup(async request => request.memberCouponId ? {
      ...baseline, availableCoupons: [], unavailableCoupons: [{ ...coupon, usable: false, unusableReason: '券已过期' }],
    } : baseline)
    await state.ready()
    state.couponId.value = id
    await state.ready()
    expect(state.error.value).toBe('券已过期')
    expect(state.preview.value).toBeNull()
    expect(state.couponId.value).toBe(id)
    expect(state.seen).toHaveLength(2)
  })

  it('已选券到期即清空旧报价，保留选择直到顾客明确不用券重算', async () => {
    vi.useFakeTimers()
    const expires = Date.now() + 5000
    const state = setup(async request => request.memberCouponId ? {
      ...baseline, memberCouponId: id, availableCoupons: [{ ...coupon, validEnd: new Date(expires).toISOString() }],
      totals: { ...amounts, couponAmount: 500, promotionAmount: 1500, payAmount: 13300 },
    } : baseline)
    await state.ready()
    state.couponId.value = id
    await state.ready()
    vi.advanceTimersByTime(expires - Date.now() - 1)
    expect(state.preview.value?.totals?.payAmount).toBe(13300)
    vi.advanceTimersByTime(1)
    expect(state.preview.value).toBeNull()
    expect(state.error.value).toContain('已过期')
    expect(state.couponId.value).toBe(id)
    expect(state.seen).toHaveLength(2)
    state.couponId.value = undefined
    await state.ready()
    expect(state.preview.value?.totals?.payAmount).toBe(13800)
    expect(state.error.value).toBe('')
  })

  it('切换门店后原券到期不影响新报价', async () => {
    vi.useFakeTimers()
    const validEnd = new Date(Date.now() + 5000).toISOString()
    const state = setup(async request => ({
      ...baseline, storeId: request.storeId, memberCouponId: request.memberCouponId ?? null,
      availableCoupons: [{ ...coupon, validEnd }],
    }))
    await state.ready()
    state.couponId.value = id
    await state.ready()
    state.couponId.value = undefined
    state.context.value = { ...initial, storeId: '12' }
    await state.ready()
    vi.advanceTimersByTime(5000)
    expect(state.preview.value?.storeId).toBe('12')
    expect(state.error.value).toBe('')
  })

  it('选券后按新上限请求积分，显示实际值，券失效不替换', async () => {
    const state = setup(async request => ({
      ...baseline, memberCouponId: request.memberCouponId === 'expired' ? 'other' : request.memberCouponId ?? null,
      usablePoints: request.memberCouponId ? 300 : 600, maxPointsAmount: request.memberCouponId ? 300 : 600,
      totals: request.requestedPoints ? { ...amounts, pointsUsed: 207, pointsAmount: 203, payAmount: 13597 } : amounts,
    }))
    await state.ready()
    state.points.value = true
    await state.ready()
    state.couponId.value = id
    await state.ready()
    expect(state.seen.map(request => request.requestedPoints)).toEqual([undefined, 600, undefined, 300])
    expect(state.seen.at(-1)?.memberCouponId).toBe(id)
    expect(state.preview.value?.totals).toMatchObject({ pointsUsed: 207, pointsAmount: 203, payAmount: 13597 })
    state.couponId.value = 'expired'
    await state.ready()
    expect(state.preview.value).toBeNull()
    expect(state.error.value).toContain('失效')
    expect(state.couponId.value).toBe('expired')
    state.couponId.value = undefined
    await state.ready()
    expect(state.seen.at(-1)).not.toHaveProperty('memberCouponId')
    expect(state.seen.at(-1)?.requestedPoints).toBe(600)
  })

  it('混合时无报价，选组仅试算对应的购物车行，索引从零重新开始', async () => {
    const state = setup(async (_, count) => count === 1 ? conflict : {
      ...baseline, fulfillmentType: 'PICKUP', expectedShipDate: null, items: [{ itemIndex: 0, amounts }],
    })
    await state.ready()
    expect(state.preview.value?.totals).toBeNull()
    expect(state.preview.value?.groups[0]).toMatchObject({ selectedQty: 2, selectedAmount: 3500 })
    const source = state.preview.value!.choices[0]
    state.context.value = { ...initial, mode: 'PICKUP', source }
    await state.ready()
    expect(state.seen[1]).toEqual({ storeId: '11', fulfillmentType: 'PICKUP', cartItemIds: ['12'] })
    expect(state.preview.value?.lines[0].title).toBe('礼盒')
  })

  it.each([
    ['门店错误', { ...baseline, storeId: '12' }],
    ['门店缺失', { ...baseline, storeId: undefined }],
    ['履约方式错误', { ...baseline, fulfillmentType: 'PICKUP' }],
    ['履约方式缺失', { ...baseline, fulfillmentType: undefined }],
    ['冲突标志缺失', { ...baseline, fulfillmentConflict: undefined }],
    ['无报价缺冲突标志', { ...conflict, fulfillmentConflict: undefined }],
    ['冲突门店错误', { ...conflict, storeId: '12' }],
    ['非冲突无报价', { ...conflict, fulfillmentConflict: false }],
    ['非冲突缺报价', { ...baseline, totals: null }],
    ['冲突却有报价', { ...conflict, totals: amounts }],
    ['冲突却有行金额', { ...conflict, items: baseline.items }],
    ['冲突却有券', { ...conflict, availableCoupons: [coupon] }],
    ['冲突却有积分', { ...conflict, usablePoints: 1 }],
    ['冲突却有发货日期', { ...conflict, expectedShipDate: '2026-12-19' }],
    ['缺可用券数组', { ...baseline, availableCoupons: undefined }],
    ['缺不可用券数组', { ...baseline, unavailableCoupons: undefined }],
    ['促销金额矛盾', { ...baseline, totals: { ...amounts, promotionAmount: 999 } }],
  ] satisfies [string, Partial<OrderPreview>][])('%s，重试后无旧报价或错误分组', async (_, invalid) => {
    const state = setup(async (_, count) => count === 1 ? baseline : invalid)
    await state.ready()
    expect(state.preview.value?.totals?.payAmount).toBe(13800)
    state.retry()
    expect(state.preview.value).toBeNull()
    await state.ready()
    expect(state.error.value).toBeTruthy()
    expect(state.preview.value).toBeNull()
  })

  it.each([162012, 100002])('错误 %i 和异常行不能保留旧报价，重试可返回零元', async code => {
    const state = setup(async (_, count) => {
      if (count === 1) return code
      if (count === 2) return { ...baseline, items: [baseline.items[0], baseline.items[0]] }
      return { ...baseline, totals: { ...amounts, payAmount: 0 } }
    })
    await state.ready()
    expect(state.error.value).toBe('该地区不配送')
    state.retry()
    await state.ready()
    expect(state.preview.value).toBeNull()
    expect(state.error.value).toContain('清单')
    state.retry()
    await state.ready()
    expect(state.preview.value?.totals?.payAmount).toBe(0)
    expect(state.seen).toHaveLength(3)
  })

  it('商户、门店来回切换丢弃旧成功和旧失败，登出清空预览', async () => {
    let delayed!: (value: OrderPreview) => void
    let failure!: (code: number) => void
    const state = setup(async (_, count) => {
      if (count === 1) return new Promise<OrderPreview>(resolve => { delayed = resolve })
      if (count === 2) return new Promise<number>(resolve => { failure = resolve })
      return baseline
    })
    await vi.waitFor(() => expect(state.seen).toHaveLength(1))
    state.context.value = { ...initial, storeId: '92', shopCode: 'next' }
    await vi.waitFor(() => expect(state.seen).toHaveLength(2))
    state.context.value = initial
    await state.ready()
    delayed({ ...baseline, totals: { ...amounts, payAmount: 999999 } })
    failure(162012)
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(state.preview.value?.totals?.payAmount).toBe(13800)
    expect(state.error.value).toBe('')
    clearToken()
    expect(state.preview.value).toBeNull()
  })
})
