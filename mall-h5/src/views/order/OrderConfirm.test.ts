// @vitest-environment jsdom
import { createPinia } from 'pinia'
import Vant from 'vant'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import { clearToken, setToken } from '@/api/session'
import { useCheckoutStore } from '@/stores/useCheckoutStore'
import type { MallStore } from '@/types/mall'
import type { OrderCreateResult, OrderPreview, PreviewRequest } from '@/types/order-preview'
import type { PickupSlotItem } from '@/types/store'
import type { Checkout } from '@/utils/order'
import OrderConfirm from './OrderConfirm.vue'

vi.mock('@/router', () => ({ default: {} }))

const shopCode = 'tea-shop'
const storeAId = '9007199254740991'
const storeBId = '9007199254740992'
const skuA = '9007199254740993'
const skuB = '9007199254740994'
const cartIdA = '9007199254740995'
const cartIdB = '9007199254740996'
const addrAId = '9007199254740997'
const addrBId = '9007199254740998'
const couponId = '9007199254740999'

const allWeekHours = [1, 2, 3, 4, 5, 6, 7].map(weekday => ({ weekday, open: '09:00', close: '22:00' }))
const storesFixture: MallStore[] = [
  {
    id: storeAId, name: '静安旗舰店', code: 'SH-JA', address: '上海市静安区南京西路 100 号', phone: '021-55550001',
    provinceCode: '310000', cityCode: '310100', districtCode: '310106',
    lng: 121.45, lat: 31.23, distanceMeters: 350, amapUri: null,
    pickupEnabled: true, expressEnabled: true, businessHours: allWeekHours,
  },
  {
    id: storeBId, name: '徐汇分店', code: 'SH-XH', address: '上海市徐汇区漕溪北路 88 号', phone: '021-55550002',
    provinceCode: '310000', cityCode: '310100', districtCode: '310104',
    lng: 121.44, lat: 31.19, distanceMeters: 1200, amapUri: null,
    pickupEnabled: true, expressEnabled: true, businessHours: allWeekHours,
  },
]

const addressesFixture = [
  {
    id: addrAId, receiverName: '林清', receiverPhone: '138****0001', provinceCode: '310000',
    provinceName: '上海市', cityCode: '310100', cityName: '上海市', districtCode: '310106',
    districtName: '静安区', detail: '愚园路 88 号', isDefault: true,
  },
  {
    id: addrBId, receiverName: '周远', receiverPhone: '139****0002', provinceCode: '330000',
    provinceName: '浙江省', cityCode: '330100', cityName: '杭州市', districtCode: '330106',
    districtName: '西湖区', detail: '文三路 66 号', isDefault: false,
  },
]

const slotsFixture: PickupSlotItem[] = [
  { date: '2099-02-10', start: '10:00', end: '11:00', capacity: 5, remaining: 3 },
  { date: '2099-02-10', start: '14:00', end: '15:00', capacity: 5, remaining: 2 },
]

const createdOrder: OrderCreateResult = {
  payOrderId: '9007199254741001', shopOrderId: '9007199254741002',
  payOrderNo: '202612160000000001', shopOrderNo: '202612160000000002',
  payAmount: 1580, status: 'CREATED', expiredAt: '2099-02-10T10:30:00+08:00',
}

const paidOrder: OrderCreateResult = {
  payOrderId: '9007199254741003', shopOrderId: '9007199254741004',
  payOrderNo: '202612160000000003', shopOrderNo: '202612160000000004',
  payAmount: 0, status: 'PAID', expiredAt: null,
}

const cartCheckout: Checkout = {
  shop: { shopCode, name: '山茶小铺', expressEnabled: true, pickupEnabled: true },
  storeId: storeAId,
  source: {
    kind: 'cart', restriction: 'BOTH', ids: [cartIdA],
    lines: [{ title: '龙井礼盒', mainImageUrl: null, specText: '250g', qty: 1 }],
  },
}

const directCheckout: Checkout = {
  shop: { shopCode, name: '山茶小铺', expressEnabled: true, pickupEnabled: true },
  storeId: storeAId,
  source: {
    kind: 'direct', restriction: 'BOTH',
    items: [{ hqSkuId: skuA, qty: 1, options: [{ optionId: '9007199254741010', value: '少冰' }] }],
    lines: [{ title: '手打柠檬茶', mainImageUrl: null, specText: '大杯', extras: '少冰', qty: 1 }],
  },
}

function makePreview(request: PreviewRequest, options?: { couponValidEnd?: string; goodsAmount?: number }): OrderPreview {
  const delivery = request.fulfillmentType === 'EXPRESS'
  const goodsAmount = options?.goodsAmount ?? (request.storeId === storeBId ? 1200 : 1000)
  const freightAmount = delivery ? (request.provinceCode === '330000' ? 800 : 500) : 0
  const couponAmount = request.memberCouponId ? 500 : 0
  const points = request.requestedPoints ?? 0
  const amounts = {
    goodsAmount, fullReductionAmount: 0, couponAmount, promotionAmount: couponAmount,
    pointsUsed: points, pointsAmount: points, freightAmount: 0, payAmount: goodsAmount - couponAmount - points,
  }
  const cartItemId = 'cartItemIds' in request ? request.cartItemIds[0] : null
  return {
    storeId: request.storeId, fulfillmentType: request.fulfillmentType, fulfillmentConflict: false, groups: [],
    items: [{ itemIndex: 0, cartItemId, hqSkuId: skuA, qty: 1, amounts }],
    totals: { ...amounts, freightAmount, payAmount: amounts.payAmount + freightAmount },
    usablePoints: 500, maxPointsAmount: 500, memberCouponId: request.memberCouponId ?? null, unavailableCoupons: [],
    availableCoupons: [{
      memberCouponId: couponId, templateId: '22', name: '满10减5券', type: 'AMOUNT_OFF', thresholdAmount: 1000,
      discountAmount: 500, discountRate: null, maxDiscountAmount: null, estimatedDiscountAmount: 500,
      validStart: '2020-01-01T00:00:00+08:00', validEnd: options?.couponValidEnd ?? '2098-01-01T00:00:00+08:00',
      usable: true, unusableReason: null,
    }],
    earliestPickupTime: delivery ? null : '2099-02-10T09:00:00+08:00',
    expectedShipDate: delivery ? '2099-02-11' : null,
  }
}

interface Mounted {
  app: App
  host: HTMLDivElement
  router: ReturnType<typeof createRouter>
  posts: { key: string; body: Record<string, unknown>; token: string; url: string }[]
  previews: PreviewRequest[]
  checkoutStore: ReturnType<typeof useCheckoutStore>
  buttonByText: (text: string) => HTMLButtonElement
  unmount: () => void
}

const mountedApps: Mounted[] = []

async function mountConfirm(
  order: Checkout = cartCheckout,
  handlers?: {
    preview?: (request: PreviewRequest) => unknown
    submit?: (request: Record<string, unknown>, key: string) => unknown
    slots?: (storeId: string) => PickupSlotItem[]
  },
): Promise<Mounted> {
  const posts: Mounted['posts'] = []
  const previews: PreviewRequest[] = []
  mallHttp(shopCode).axios.defaults.adapter = async config => {
    const url = config.url ?? ''
    let payload: unknown
    if (url === '/stores') {
      payload = storesFixture
    } else if (url === '/addresses') {
      payload = addressesFixture
    } else if (/^\/locations\/\d+\/pickup-slots$/.test(url)) {
      const id = url.split('/')[2]
      payload = handlers?.slots ? handlers.slots(id) : slotsFixture
    } else if (url === '/orders/preview') {
      const req = JSON.parse(config.data) as PreviewRequest
      previews.push(req)
      payload = handlers?.preview ? await handlers.preview(req) : makePreview(req)
    } else if (url === '/orders') {
      const req = JSON.parse(config.data) as Record<string, unknown>
      const key = String(config.headers.get('Idempotency-Key'))
      posts.push({
        key, body: req, token: String(config.headers.get('Authorization')),
        url: `${config.method} ${config.baseURL}${url}`,
      })
      payload = handlers?.submit ? await handlers.submit(req, key) : createdOrder
    } else {
      throw new Error(`Unexpected request: ${url}`)
    }
    return {
      config, headers: {}, status: 200, statusText: 'OK',
      data: typeof payload === 'number'
        ? { code: payload, msg: payload === 162002 ? '库存不足' : '请求处理中' }
        : { code: 0, msg: '', data: payload },
    }
  }

  const pinia = createPinia()
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/s/:shopCode/orders/confirm', name: 'order-confirm', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:payOrderId/pay', name: 'order-pay', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:payOrderId/pay-result', name: 'order-pay-result', component: { template: '<div />' } },
      { path: '/s/:shopCode/addresses/new', name: 'address-new', component: { template: '<div />' } },
    ],
  })
  await router.push({ name: 'order-confirm', params: { shopCode }, query: { checkout: 'k1' } })
  await router.isReady()

  const host = document.createElement('div')
  document.body.appendChild(host)
  const app = createApp(OrderConfirm, { order })
  app.use(pinia)
  app.use(router)
  app.use(Vant)
  const checkoutStore = useCheckoutStore(pinia)
  checkoutStore.current = { key: 'k1', checkout: order }
  app.mount(host)

  let unmounted = false
  const instance: Mounted = {
    app, host, router, posts, previews, checkoutStore,
    buttonByText(text: string) {
      const found = Array.from(host.querySelectorAll('button')).find(btn => btn.textContent?.includes(text))
      if (!found) throw new Error(`Button not found: ${text}\nHTML: ${host.innerHTML}`)
      return found
    },
    unmount() {
      if (unmounted) return
      unmounted = true
      app.unmount()
      host.remove()
    },
  }
  mountedApps.push(instance)
  await vi.waitFor(() => {
    expect(previews.length).toBeGreaterThan(0)
    expect(host.textContent).not.toContain('正在计算订单金额')
  }, { interval: 5 })
  await nextTick()
  return instance
}

beforeEach(() => {
  vi.stubGlobal('localStorage', { setItem: vi.fn(), removeItem: vi.fn() })
  setToken('buyer-token')
})

afterEach(() => {
  while (mountedApps.length) mountedApps.pop()!.unmount()
  clearToken()
  vi.clearAllTimers()
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('OrderConfirm 确认页接入建单防重', () => {
  it('购物车结算：切换配送地址、填留言、提交后清理会话并 replace 跳转收银台', async () => {
    const view = await mountConfirm(cartCheckout, {
      submit: () => ({ ...createdOrder, payAmount: 1899 }),
    })
    expect(view.host.textContent).toContain('¥15.00')

    // 切换收货地址（浙江省运费 8 元 -> 实付 18.00）
    view.buttonByText('林清').click()
    await nextTick()
    view.buttonByText('周远').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('¥18.00'), { interval: 5 })

    // 填写买家留言
    const textarea = view.host.querySelector('textarea')!
    textarea.value = '放前台即可'
    textarea.dispatchEvent(new Event('input'))
    await nextTick()

    const replaceSpy = vi.spyOn(view.router, 'replace')

    // 提交订单
    view.buttonByText('提交订单').click()
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('order-pay'), { interval: 5 })

    expect(view.posts).toHaveLength(1)
    expect(view.posts[0]).toMatchObject({
      key: expect.stringMatching(/^[\da-f-]{36}$/),
      token: 'Bearer buyer-token',
      url: `post /api/mall/v1/${shopCode}/orders`,
      body: {
        storeId: storeAId,
        fulfillmentType: 'EXPRESS',
        addressId: addrBId,
        cartItemIds: [cartIdA],
        buyerRemark: '放前台即可',
        clientExpectedPayAmount: 1800,
      },
    })
    expect(replaceSpy).toHaveBeenCalledWith({
      name: 'order-pay',
      params: { shopCode, payOrderId: createdOrder.payOrderId },
    })
    expect(view.router.currentRoute.value.fullPath).toBe(`/s/${shopCode}/orders/${createdOrder.payOrderId}/pay`)
    expect(view.checkoutStore.current).toBeNull()
  })

  it('立即购买：到店自提 + 选券 + 积分抵扣 + 零元 PAID 清理会话并 replace 跳转支付结果页', async () => {
    const view = await mountConfirm(directCheckout, { submit: () => paidOrder })

    // 切换到店自提，未选时段时提交禁用
    view.buttonByText('到店自提').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('最早可取时间'), { interval: 5 })
    expect(view.buttonByText('提交订单').disabled).toBe(true)

    // 选券
    view.buttonByText('优惠券').click()
    await nextTick()
    view.buttonByText('满10减5券').click()
    await nextTick()
    view.buttonByText('确认使用').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('-¥5.00'), { interval: 5 })

    // 开启积分抵扣
    const switchEl = view.host.querySelector<HTMLElement>('[role="switch"]')!
    switchEl.click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('已用 500 积分'), { interval: 5 })
    expect(view.host.textContent).toContain('¥0.00')

    // 选择自提时段
    view.buttonByText('取货时间').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('10:00 – 11:00'), { interval: 5 })
    view.buttonByText('10:00 – 11:00').click()
    await nextTick()
    view.buttonByText('确认选择').click()
    await vi.waitFor(() => expect(view.buttonByText('提交订单').disabled).toBe(false), { interval: 5 })

    const replaceSpy = vi.spyOn(view.router, 'replace')

    // 提交零元单
    view.buttonByText('提交订单').click()
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('order-pay-result'), { interval: 5 })

    expect(view.posts).toHaveLength(1)
    expect(view.posts[0].body).toEqual({
      storeId: storeAId,
      fulfillmentType: 'PICKUP',
      items: directCheckout.source.kind === 'direct' ? directCheckout.source.items : [],
      memberCouponId: couponId,
      requestedPoints: 500,
      pickupDate: '2099-02-10',
      pickupSlotStart: '10:00',
      pickupSlotEnd: '11:00',
      clientExpectedPayAmount: 0,
    })
    expect(replaceSpy).toHaveBeenCalledWith({
      name: 'order-pay-result',
      params: { shopCode, payOrderId: paidOrder.payOrderId },
      query: { zero: '1' },
    })
    expect(view.router.currentRoute.value.fullPath).toBe(`/s/${shopCode}/orders/${paidOrder.payOrderId}/pay-result?zero=1`)
    expect(view.checkoutStore.current).toBeNull()
  })

  it('报价冲突时展示分组选择并禁用提交，选定一组后可正常建单', async () => {
    const conflictCheckout: Checkout = {
      shop: cartCheckout.shop,
      storeId: storeAId,
      source: {
        kind: 'cart', restriction: 'BOTH', ids: [cartIdA, cartIdB],
        lines: [
          { title: '快递商品', mainImageUrl: null, specText: 'A', qty: 1 },
          { title: '自提商品', mainImageUrl: null, specText: 'B', qty: 1 },
        ],
      },
    }
    const view = await mountConfirm(conflictCheckout, {
      preview: req => {
        if ('cartItemIds' in req && req.cartItemIds.length === 2) {
          return {
            storeId: req.storeId, fulfillmentType: req.fulfillmentType, fulfillmentConflict: true,
            items: [
              { itemIndex: 0, cartItemId: cartIdA, hqSkuId: skuA, qty: 1, amounts: null },
              { itemIndex: 1, cartItemId: cartIdB, hqSkuId: skuB, qty: 1, amounts: null },
            ],
            totals: null,
            groups: [
              { fulfillmentType: 'EXPRESS_ONLY', itemIds: [cartIdA], itemIndexes: [0], selectedQty: 1, selectedAmount: 1000 },
              { fulfillmentType: 'PICKUP_ONLY', itemIds: [cartIdB], itemIndexes: [1], selectedQty: 1, selectedAmount: 1000 },
            ],
            availableCoupons: [], unavailableCoupons: [], memberCouponId: null,
            usablePoints: 0, maxPointsAmount: 0, earliestPickupTime: null, expectedShipDate: null,
          }
        }
        return makePreview(req)
      },
    })

    expect(view.host.textContent).toContain('请选择一组先结算')
    expect(view.buttonByText('提交订单').disabled).toBe(true)

    view.buttonByText('仅快递').click()
    await vi.waitFor(() => expect(view.buttonByText('提交订单').disabled).toBe(false), { interval: 5 })
    view.buttonByText('提交订单').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('订单已创建，待支付'), { interval: 5 })
    expect(view.posts[0].body.cartItemIds).toEqual([cartIdA])
  })

  it('已选优惠券过期后自动清空报价并禁用提交，不用券重算后恢复可提交', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-16T20:00:00+08:00'))
    const view = await mountConfirm(cartCheckout, {
      preview: req => makePreview(req, { couponValidEnd: '2026-12-16T20:00:05+08:00' }),
    })

    view.buttonByText('优惠券').click()
    await nextTick()
    view.buttonByText('满10减5券').click()
    await nextTick()
    view.buttonByText('确认使用').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('-¥5.00'), { interval: 5 })

    // 推进 6 秒让优惠券到期
    await vi.advanceTimersByTimeAsync(6000)
    await nextTick()
    expect(view.host.textContent).toContain('所选优惠券已过期，请不用券重算')
    expect(view.buttonByText('提交订单').disabled).toBe(true)

    view.buttonByText('不用券重算').click()
    await vi.waitFor(() => expect(view.buttonByText('提交订单').disabled).toBe(false), { interval: 5 })
    expect(view.host.textContent).toContain('¥15.00')
  })

  it('连续点击防重：提交中锁定表单，多次点击仅发出一次建单请求', async () => {
    let finish!: (value: OrderCreateResult) => void
    const pending = new Promise<OrderCreateResult>(resolve => { finish = resolve })
    const view = await mountConfirm(cartCheckout, { submit: () => pending })

    const submitBtn = view.buttonByText('提交订单')
    submitBtn.click()
    submitBtn.click()
    submitBtn.click()
    await nextTick()

    const fieldset = view.host.querySelector('fieldset')!
    expect(fieldset.disabled).toBe(true)
    expect(fieldset.hasAttribute('inert')).toBe(true)
    await vi.waitFor(() => expect(view.posts).toHaveLength(1), { interval: 5 })

    finish(createdOrder)
    await vi.waitFor(() => expect(view.host.textContent).toContain('订单已创建，待支付'), { interval: 5 })
    expect(view.posts).toHaveLength(1)
  })

  it('同商户切换门店：自提切店清空时段、按新门店重报价并以新门店建单', async () => {
    const view = await mountConfirm(directCheckout)
    view.buttonByText('到店自提').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('最早可取时间'), { interval: 5 })

    // 先在门店 A 选时段
    view.buttonByText('取货时间').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('10:00 – 11:00'), { interval: 5 })
    view.buttonByText('10:00 – 11:00').click()
    await nextTick()
    view.buttonByText('确认选择').click()
    await vi.waitFor(() => expect(view.buttonByText('提交订单').disabled).toBe(false), { interval: 5 })

    // 切换到门店 B（徐汇分店，报价 ¥12.00）
    view.buttonByText('静安旗舰店').click()
    await nextTick()
    view.buttonByText('徐汇分店').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('¥12.00'), { interval: 5 })
    // 切店后时段已清空，提交按钮禁用
    expect(view.host.textContent).toContain('请选择日期与时段')
    expect(view.buttonByText('提交订单').disabled).toBe(true)

    // 选门店 B 时段后提交
    view.buttonByText('取货时间').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('14:00 – 15:00'), { interval: 5 })
    view.buttonByText('14:00 – 15:00').click()
    await nextTick()
    view.buttonByText('确认选择').click()
    await vi.waitFor(() => expect(view.buttonByText('提交订单').disabled).toBe(false), { interval: 5 })

    view.buttonByText('提交订单').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('订单已创建，待支付'), { interval: 5 })
    expect(view.posts).toHaveLength(1)
    expect(view.posts[0].body.storeId).toBe(storeBId)
    expect(view.posts[0].body.pickupSlotStart).toBe('14:00')
    expect(view.posts[0].body.clientExpectedPayAmount).toBe(1200)
  })

  it('超时及 103002 结果未确认时锁定表单，显式按原信息重试沿用原幂等键与原参数', async () => {
    const submit = vi.fn()
      .mockRejectedValueOnce(new Error('timeout'))
      .mockReturnValueOnce(103002)
      .mockReturnValueOnce(createdOrder)
    const view = await mountConfirm(cartCheckout, { submit })

    view.buttonByText('提交订单').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('按原信息重试'), { interval: 5 })

    // 表单已锁定
    const fieldset = view.host.querySelector('fieldset')!
    expect(fieldset.disabled).toBe(true)
    expect(fieldset.hasAttribute('inert')).toBe(true)
    expect(view.host.textContent).toContain('下单结果未确认，请核对订单或按原信息重试')

    // 第一次重试命中 103002，保持锁定与原键
    view.buttonByText('按原信息重试').click()
    await vi.waitFor(() => expect(view.posts).toHaveLength(2), { interval: 5 })
    await nextTick()
    expect(fieldset.disabled).toBe(true)
    expect(view.host.textContent).toContain('按原信息重试')
    expect(view.posts[1].key).toBe(view.posts[0].key)
    expect(view.posts[1].body).toEqual(view.posts[0].body)

    // 第二次重试成功，仍沿用原键与原参数
    view.buttonByText('按原信息重试').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('订单已创建，待支付'), { interval: 5 })
    expect(view.posts).toHaveLength(3)
    expect(view.posts[2].key).toBe(view.posts[0].key)
    expect(view.posts[2].body).toEqual(view.posts[0].body)
  })

  it('明确业务拒绝后解锁表单并触发重报价，新报价使用新幂等键重新建单', async () => {
    let goodsAmount = 1000
    const submit = vi.fn()
      .mockReturnValueOnce(162002)
      .mockReturnValueOnce({ ...createdOrder, payAmount: 1700 })
    const view = await mountConfirm(cartCheckout, {
      preview: req => makePreview(req, { goodsAmount }),
      submit,
    })

    // 首次提交被明确拒绝
    view.buttonByText('提交订单').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('重新报价'), { interval: 5 })
    expect(view.host.textContent).toContain('库存不足')
    expect(view.host.querySelector('fieldset')!.disabled).toBe(false)

    // 服务端价格变更为 12.00 + 运费 5.00 = 17.00，点击重新报价
    goodsAmount = 1200
    view.buttonByText('重新报价').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('¥17.00'), { interval: 5 })
    expect(view.host.textContent).not.toContain('库存不足')

    // 使用新幂等键与新金额再次提交
    view.buttonByText('提交订单').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('订单已创建，待支付'), { interval: 5 })
    expect(view.posts).toHaveLength(2)
    expect(view.posts[1].key).not.toBe(view.posts[0].key)
    expect(view.posts[1].body.clientExpectedPayAmount).toBe(1700)
    expect(view.host.textContent).toContain('¥17.00')
  })

  it('明确拒绝后重报价也失败时清空旧提交报错，避免双份冲突提示', async () => {
    let failPreview = false
    const view = await mountConfirm(cartCheckout, {
      preview: req => (failPreview ? 162002 : makePreview(req)),
      submit: () => 162002,
    })

    view.buttonByText('提交订单').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('重新报价'), { interval: 5 })

    failPreview = true
    view.buttonByText('重新报价').click()
    await vi.waitFor(() => expect(view.host.querySelectorAll('[role="alert"]')).toHaveLength(1), { interval: 5 })
    expect(view.host.querySelector('footer [role="alert"]')).toBeNull()
  })
})
