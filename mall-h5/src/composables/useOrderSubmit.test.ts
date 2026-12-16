import { effectScope, shallowRef, type EffectScope } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import { clearToken, setToken } from '@/api/session'
import type { OrderCreateResult, OrderPreview, PreviewRequest } from '@/types/order-preview'
import type { OrderContext } from './useOrderPreview'
import { useOrderSubmit } from './useOrderSubmit'

vi.mock('@/router', () => ({ default: {} }))

const sku = '9007199254740993'
const cartId = '9007199254740994'
const addressId = '9223372036854775807'
const couponId = '9007199254740996'
const lines = [{ title: '礼盒', mainImageUrl: null, specText: null, qty: 2 }]
const express: OrderContext = {
  mode: 'EXPRESS', storeId: '9007199254740997', shopCode: 'shop',
  address: { id: addressId, provinceCode: '310000' },
  source: { kind: 'cart', restriction: 'BOTH', lines, ids: [cartId] },
}
const items = [{ hqSkuId: sku, qty: 2, options: [{ optionId: '9007199254740998', value: '原味' }] }]
const pickup: OrderContext = {
  mode: 'PICKUP', storeId: express.storeId, shopCode: 'shop',
  source: { kind: 'direct', restriction: 'BOTH', lines, items },
}
const slot = { date: '2099-02-10', start: '10:00', end: '11:00', capacity: 3, remaining: 1 }
const created: OrderCreateResult = {
  payOrderId: sku, shopOrderId: cartId, payOrderNo: '202612160000000001', shopOrderNo: '202612160000000002',
  payAmount: 1200, status: 'CREATED', expiredAt: '2099-02-10T10:00:00+08:00',
}
const paid = { ...created, status: 'PAID', payAmount: 0, expiredAt: null }

function preview(request: PreviewRequest): OrderPreview {
  const delivery = request.fulfillmentType === 'EXPRESS'
  const freightAmount = delivery ? 200 : 0
  const couponAmount = request.memberCouponId ? 500 : 0
  const points = request.requestedPoints ?? 0
  const amounts = {
    goodsAmount: 1000, fullReductionAmount: 0, couponAmount, promotionAmount: couponAmount,
    pointsUsed: points, pointsAmount: points, freightAmount: 0, payAmount: 1000 - couponAmount - points,
  }
  return {
    storeId: request.storeId, fulfillmentType: request.fulfillmentType, fulfillmentConflict: false, groups: [],
    items: [{ itemIndex: 0, cartItemId: 'cartItemIds' in request ? request.cartItemIds[0] : null, hqSkuId: sku, qty: 2, amounts }],
    totals: { ...amounts, freightAmount, payAmount: amounts.payAmount + freightAmount },
    usablePoints: 500, maxPointsAmount: 500, memberCouponId: request.memberCouponId ?? null, unavailableCoupons: [],
    availableCoupons: [{
      memberCouponId: couponId, templateId: '22', name: '礼券', type: 'AMOUNT_OFF', thresholdAmount: 1000,
      discountAmount: 500, discountRate: null, maxDiscountAmount: null, estimatedDiscountAmount: 500,
      validStart: '2020-01-01T00:00:00+08:00', validEnd: '2098-01-01T00:00:00+08:00', usable: true, unusableReason: null,
    }],
    earliestPickupTime: delivery ? null : '2099-02-10T09:00:00+08:00', expectedShipDate: null,
  }
}

let scope: EffectScope
beforeEach(() => {
  scope = effectScope()
  vi.stubGlobal('localStorage', { setItem: vi.fn(), removeItem: vi.fn() })
  setToken('buyer')
})
afterEach(() => {
  scope.stop()
  clearToken()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

function setup(
  initial = express,
  submit: () => unknown = () => created,
  quote: (request: PreviewRequest) => unknown = preview,
) {
  const context = shallowRef(structuredClone(initial))
  const details: ReturnType<Parameters<typeof useOrderSubmit>[1]> = {
    buyerRemark: '请轻放', slot: initial.mode === 'PICKUP' ? { ...slot } : null,
  }
  const posts: { key: string; body: string; url: string; token: string }[] = []
  for (const shop of ['shop', 'other']) {
    mallHttp(shop).axios.defaults.adapter = async config => {
      const pricing = config.url === '/orders/preview'
      if (!pricing) posts.push({
        key: String(config.headers.get('Idempotency-Key')), body: config.data,
        url: `${config.method} ${config.baseURL}${config.url}`, token: String(config.headers.get('Authorization')),
      })
      const data = pricing ? await quote(JSON.parse(config.data)) : await submit()
      return {
        config, headers: {}, status: 200, statusText: 'OK',
        data: typeof data === 'number' ? { code: data, msg: '库存不足' } : { code: 0, msg: '', data },
      }
    }
  }
  const state = scope.run(() => useOrderSubmit(() => context.value, () => details))!
  const ready = () => vi.waitFor(() => expect(state.loading.value).toBe(false), { interval: 5 })
  return { ...state, context, details, posts, ready }
}

describe('正式建单', () => {
  it('快递只带勾选子集和地址 ID，连续点击及成功后再次点击只建一单', async () => {
    const state = setup()
    await state.ready()
    await Promise.all([state.submit(), state.submit()])
    await state.submit()
    expect(state.posts).toEqual([{
      key: expect.stringMatching(/^[\da-f-]{36}$/), token: 'Bearer buyer', url: 'post /api/mall/v1/shop/orders',
      body: expect.any(String),
    }])
    expect(JSON.parse(state.posts[0].body)).toEqual({
      storeId: express.storeId, fulfillmentType: 'EXPRESS', addressId, cartItemIds: [cartId],
      buyerRemark: '请轻放', clientExpectedPayAmount: 1200,
    })
    expect(state.result.value).toEqual(created)
  })

  it('立即购买按最后一次试算带券、积分、加购项和自提时段，零元直接 PAID', async () => {
    const state = setup(pickup, () => paid)
    state.couponId.value = couponId
    state.points.value = true
    await state.ready()
    await state.submit()
    expect(JSON.parse(state.posts[0].body)).toEqual({
      storeId: pickup.storeId, fulfillmentType: 'PICKUP', items, memberCouponId: couponId, requestedPoints: 500,
      pickupDate: slot.date, pickupSlotStart: slot.start, pickupSlotEnd: slot.end,
      buyerRemark: '请轻放', clientExpectedPayAmount: 0,
    })
    expect(state.result.value).toEqual(paid)
  })

  it.each([162002, 162003, 163001])('预览失败 %i 后迟到的旧报价不生效', async code => {
    let finish!: (data: OrderPreview) => void
    const stale = new Promise<OrderPreview>(resolve => { finish = resolve })
    const quote = vi.fn().mockReturnValueOnce(stale).mockReturnValue(code)
    const state = setup(express, undefined, quote)
    await vi.waitFor(() => expect(quote).toHaveBeenCalledOnce())
    state.context.value = { ...express, storeId: '22' }
    await state.submit()
    await state.ready()
    finish(preview(quote.mock.calls[0][0]))
    await stale
    await state.submit()
    expect(state.error.value).toBe('库存不足')
    expect(state.posts).toEqual([])
  })

  it.each([
    { fulfillmentConflict: true, totals: null }, { totals: null }, { storeId: '22' },
    { memberCouponId: couponId }, { items: [] },
  ])('冲突、失效或不完整报价不可提交 %j', async patch => {
    const state = setup(express, undefined, request => ({ ...preview(request), ...patch }))
    await state.ready()
    await state.submit()
    expect(state.posts).toEqual([])
  })

  it.each([{ remaining: 0 }, { start: '08:00' }, { end: '10:00' }, { date: '2099-02-30' }])(
    '拦截不可用时段 %j', async patch => {
      const state = setup(pickup)
      state.details.slot = { ...slot, ...patch }
      await state.ready()
      await state.submit()
      expect(state.posts).toEqual([])
    },
  )

  it('拒绝混用履约字段、超长留言和原地修改的地址', async () => {
    const state = setup()
    await state.ready()
    state.details.slot = slot
    await state.submit()
    state.details.slot = null
    state.details.buyerRemark = '字'.repeat(256)
    await state.submit()
    state.details.buyerRemark = ''
    state.context.value.address!.id = '42'
    await state.submit()
    expect(state.posts).toEqual([])
  })

  it('超时冻结原请求，跨店或修改参数均不可重发，显式重试沿用原键', async () => {
    const answer = vi.fn().mockRejectedValueOnce(new Error('timeout')).mockReturnValueOnce(103002).mockReturnValue(created)
    const state = setup(pickup, answer)
    await state.ready()
    const first = state.submit()
    state.details.buyerRemark = '修改'
    await first
    expect(state.phase.value).toBe('unknown')
    await state.submit()
    await state.retrySubmit()
    state.details.buyerRemark = '请轻放'
    state.context.value = { ...pickup, shopCode: 'other' }
    await state.ready()
    await state.retrySubmit()
    expect(state.posts).toHaveLength(1)
    state.context.value = pickup
    await state.ready()
    await state.retrySubmit()
    expect(state.phase.value).toBe('unknown')
    await Promise.all([state.retrySubmit(), state.retrySubmit()])
    expect(state.posts).toEqual(Array(3).fill(state.posts[0]))
    expect(JSON.parse(state.posts[0].body).buyerRemark).toBe('请轻放')
    expect(state.result.value).toEqual(created)
  })

  it('明确拒单后需重新报价才可重新下单', async () => {
    const state = setup(express, vi.fn().mockReturnValueOnce(162002).mockReturnValue(created))
    await state.ready()
    await state.submit()
    expect(state.submitError.value).toBe('库存不足')
    await state.submit()
    expect(state.posts).toHaveLength(1)
    state.retry()
    await state.ready()
    await state.submit()
    expect(state.posts[1].key).not.toBe(state.posts[0].key)
    expect(state.result.value).toEqual(created)
  })

  it.each([
    { ...created, payOrderId: 9007199254740992 }, { ...created, shopOrderId: '9223372036854775808' },
    { ...created, payOrderNo: 123 }, { ...created, shopOrderNo: '123' }, { ...created, payAmount: 0 },
    { ...created, payAmount: 1.5 }, { ...created, expiredAt: null }, { ...created, status: 'CANCELED' },
    { ...paid, payAmount: 50 }, { ...paid, expiredAt: created.expiredAt }, null,
  ])('异常成功响应按结果未知处理 %j', async response => {
    const state = setup(express, () => response)
    await state.ready()
    await state.submit()
    await state.submit()
    expect(state.result.value).toBeNull()
    expect(state.phase.value).toBe('unknown')
    expect(state.posts).toHaveLength(1)
  })

  it('幂等期满后不能换键或重发', async () => {
    const state = setup(express, () => 103002)
    await state.ready()
    await state.submit()
    vi.spyOn(Date, 'now').mockReturnValue(Date.now() + 86400000)
    await state.retrySubmit()
    await state.submit()
    expect(state.posts).toHaveLength(1)
  })

  it('请求发出前切换账号不会以另一身份建单', async () => {
    const state = setup()
    await state.ready()
    const pending = state.submit()
    setToken('another')
    await pending
    expect(state.posts).toEqual([])
    expect(state.result.value).toBeNull()
  })

  it.each([{ shopCode: 'other' }, { storeId: '9007199254740998' }])('切换 %j 后迟到成功仅原店可见，禁止再次提交', async change => {
    let finish!: (data: OrderCreateResult) => void
    const response = new Promise<OrderCreateResult>(resolve => { finish = resolve })
    const state = setup(express, () => response)
    await state.ready()
    const pending = state.submit()
    state.context.value = { ...express, ...change }
    finish(created)
    await pending
    await state.ready()
    await state.submit()
    expect(state.result.value).toBeNull()
    expect(state.phase.value).toBe('created')
    state.context.value = express
    await state.ready()
    expect(state.result.value).toEqual(created)
    await state.submit()
    expect(state.posts).toHaveLength(1)
  })

  it('结果未知时同商户其他门店不可发单，返回原店仅可显式同键同参重试', async () => {
    const state = setup(express, vi.fn().mockRejectedValueOnce(new Error('timeout')).mockReturnValue(created))
    await state.ready()
    await state.submit()
    state.context.value = { ...express, storeId: '9007199254740998' }
    await state.ready()
    await state.submit()
    await state.retrySubmit()
    expect(state.phase.value).toBe('unknown')
    expect(state.result.value).toBeNull()
    expect(state.posts).toHaveLength(1)
    state.context.value = express
    await state.ready()
    await state.submit()
    expect(state.posts).toHaveLength(1)
    await state.retrySubmit()
    expect(state.posts).toEqual([state.posts[0], state.posts[0]])
    expect(state.result.value).toEqual(created)
  })

  it('同一门店的错误购物车行或分摊不可提交', async () => {
    const state = setup(express, undefined, request => {
      const data = preview(request)
      data.items[0].cartItemId = sku
      return data
    })
    await state.ready()
    await state.submit()
    expect(state.posts).toEqual([])
  })

  it('券过期时即使定时器尚未执行也不能提交', async () => {
    const state = setup()
    state.couponId.value = couponId
    await state.ready()
    vi.spyOn(Date, 'now').mockReturnValue(Date.parse('2098-01-01T00:00:00+08:00'))
    await state.submit()
    expect(state.posts).toEqual([])
  })
})
