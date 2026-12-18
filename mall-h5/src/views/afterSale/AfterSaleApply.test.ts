// @vitest-environment jsdom
import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { Button, Checkbox, Empty, Icon, Loading, showSuccessToast } from 'vant'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import type {
  AfterSaleCreateReq,
  AfterSaleCreateRsp,
  AfterSalePreviewReq,
  AfterSalePreviewRsp,
} from '@/api/afterSale'
import { clearToken, setToken } from '@/api/session'
import type { MallOrderDetail } from '@/types/order'
import AfterSaleApply from './AfterSaleApply.vue'

vi.mock('@/router', () => ({ default: {} }))
vi.mock('vant', async (importOriginal) => {
  const original = await importOriginal<typeof import('vant')>()
  return {
    ...original,
    showSuccessToast: vi.fn(),
    showToast: vi.fn(),
  }
})

const shopCode = 'orange-cake'
const shopOrderId = '9007199254742001'

function makeOrder(overrides?: Partial<MallOrderDetail>): MallOrderDetail {
  return {
    shopOrderId,
    payOrderId: '9007199254741001',
    orderNo: '202612161400001001',
    status: 'PAID',
    statusEx: null,
    reverseStatus: 'NONE',
    fulfillmentType: 'EXPRESS',
    locationId: '101',
    locationName: '线上发货仓',
    pickupLocationId: null,
    pickupLocationName: null,
    pickupLocationAddress: null,
    pickupLocationPhone: null,
    quantity: 3,
    goodsAmount: 26400,
    promotionAmount: 2000,
    pointsUsed: 200,
    pointsAmount: 200,
    freightAmount: 1200,
    payAmount: 25400,
    promotionSummary: null,
    pickupDate: null,
    pickupSlotStart: null,
    pickupSlotEnd: null,
    expectedShipDate: '2026-12-17',
    buyerRemark: null,
    receiveType: null,
    cancelReason: null,
    createdAt: '2026-12-16T10:00:00+08:00',
    payTime: '2026-12-16T10:01:00+08:00',
    shipTime: null,
    receiveTime: null,
    completeTime: null,
    cancelTime: null,
    expiredAt: null,
    shippingAddress: null,
    pickupCode: null,
    items: [
      {
        itemOrderId: '9001',
        productId: '501',
        skuId: '601',
        title: '手工发酵黄油可颂礼盒装',
        imageKey: null,
        imageUrl: null,
        specText: '6 枚礼盒装',
        quantity: 2,
        shippedQty: 0,
        remainingShipQty: 2,
        unitPrice: 10800,
        originalPrice: null,
        goodsAmount: 21600,
        promotionAmount: 1600,
        pointsAmount: 200,
        payAmount: 19800,
        status: 'PAID',
        statusEx: null,
      },
      {
        itemOrderId: '9002',
        productId: '502',
        skuId: '602',
        title: '原味玛德琳礼袋',
        imageKey: null,
        imageUrl: null,
        specText: '8 枚装',
        quantity: 1,
        shippedQty: 0,
        remainingShipQty: 1,
        unitPrice: 4800,
        originalPrice: null,
        goodsAmount: 4800,
        promotionAmount: 400,
        pointsAmount: 0,
        payAmount: 4400,
        status: 'PAID',
        statusEx: null,
      },
    ],
    shipments: [],
    ...overrides,
  }
}

const VanNavBarStub = defineComponent({
  name: 'VanNavBar',
  props: { title: { type: String, default: '' }, leftArrow: { type: Boolean, default: false } },
  emits: ['click-left'],
  setup(props, { emit }) {
    return () =>
      h('header', { class: 'van-nav-bar-stub' }, [
        h('button', { type: 'button', onClick: () => emit('click-left') }, '返回'),
        h('span', props.title),
      ])
  },
})

interface Envelope<T = unknown> {
  code: number
  msg: string
  data: T
  traceId: string | null
}

function ok<T>(data: T): Envelope<T> {
  return { code: 0, msg: 'ok', data, traceId: null }
}

function fail(code: number, msg: string): Envelope<null> {
  return { code, msg, data: null, traceId: null }
}

interface Deferred<T> {
  promise: Promise<T>
  resolve: (value: T) => void
  reject: (err: unknown) => void
}

function deferred<T>(): Deferred<T> {
  let resolve!: (value: T) => void
  let reject!: (err: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

interface AdapterHandlers {
  order?: MallOrderDetail
  onPreview?: (
    body: AfterSalePreviewReq,
    config: InternalAxiosRequestConfig,
  ) => Promise<Envelope<AfterSalePreviewRsp | null>> | Envelope<AfterSalePreviewRsp | null>
  onCreate?: (
    body: AfterSaleCreateReq,
    config: InternalAxiosRequestConfig,
  ) => Promise<Envelope<AfterSaleCreateRsp | null>> | Envelope<AfterSaleCreateRsp | null>
}

interface Mounted {
  host: HTMLDivElement
  router: ReturnType<typeof createRouter>
  unmount: () => void
}

const mountedApps: Mounted[] = []

async function mountApply(handlers: AdapterHandlers): Promise<Mounted> {
  const orderPayload = handlers.order ?? makeOrder()
  mallHttp(shopCode).axios.defaults.adapter = async (config): Promise<AxiosResponse> => {
    const method = (config.method ?? 'get').toUpperCase()
    const url = config.url ?? ''
    if (method === 'GET' && url === `/orders/${shopOrderId}`) {
      return {
        config,
        headers: {},
        status: 200,
        statusText: 'OK',
        data: ok(orderPayload),
      }
    }
    if (method === 'POST' && url === '/after-sales/preview' && handlers.onPreview) {
      const body = JSON.parse(String(config.data)) as AfterSalePreviewReq
      const data = await handlers.onPreview(body, config)
      return { config, headers: {}, status: 200, statusText: 'OK', data }
    }
    if (method === 'POST' && url === '/after-sales' && handlers.onCreate) {
      const body = JSON.parse(String(config.data)) as AfterSaleCreateReq
      const data = await handlers.onCreate(body, config)
      return { config, headers: {}, status: 200, statusText: 'OK', data }
    }
    throw new Error(`Unexpected ${method} ${url}`)
  }

  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/s/:shopCode/orders', name: 'order-list', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:shopOrderId', name: 'order-detail', component: { template: '<div />' } },
      { path: '/s/:shopCode/after-sales/apply', name: 'after-sale-apply', component: { template: '<div />' } },
      { path: '/s/:shopCode/after-sales/:id(\\d+)', name: 'after-sale-detail', component: { template: '<div />' } },
    ],
  })
  await router.push({
    name: 'after-sale-apply',
    params: { shopCode },
    query: { shopOrderId },
  })
  await router.isReady()

  const host = document.createElement('div')
  document.body.appendChild(host)
  const app: App = createApp(AfterSaleApply, { shopCode, shopOrderId })
  app.use(router)
  app.use(Button).use(Checkbox).use(Empty).use(Icon).use(Loading)
  app.component('VanNavBar', VanNavBarStub)
  app.mount(host)

  let unmounted = false
  const instance: Mounted = {
    host,
    router,
    unmount() {
      if (unmounted) return
      unmounted = true
      app.unmount()
      host.remove()
    },
  }
  mountedApps.push(instance)
  await nextTick()
  return instance
}

function setInputValue(el: HTMLInputElement | HTMLTextAreaElement, value: string) {
  el.value = value
  el.dispatchEvent(new Event('input', { bubbles: true }))
}

beforeEach(() => {
  vi.stubGlobal('localStorage', { setItem: vi.fn(), removeItem: vi.fn(), getItem: vi.fn(() => null) })
  setToken('buyer-token')
  vi.mocked(showSuccessToast).mockReset()
})

afterEach(() => {
  while (mountedApps.length) mountedApps.pop()!.unmount()
  clearToken()
  vi.clearAllTimers()
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('AfterSaleApply 09a 申请售后页', () => {
  it('切换售后类型与调整数量自动试算，并丢弃后发先至的旧试算响应，同时受 availableQuantity 上限约束', async () => {
    const previewReqs: AfterSalePreviewReq[] = []
    const slowSecond = deferred<Envelope<AfterSalePreviewRsp>>()
    let secondEntered = false

    const view = await mountApply({
      order: makeOrder({ status: 'PAID' }),
      onPreview: (body) => {
        previewReqs.push(body)
        if (body.type === 'REFUND_ONLY' && body.items[0]?.quantity === 2) {
          // 初始默认 REFUND_ONLY 试算（item 9001 可退上限为 2）
          return ok<AfterSalePreviewRsp>({
            items: [
              { itemOrderId: '9001', availableQuantity: 2, quantity: 2, refundAmount: 19800, refundPoints: 200 },
              { itemOrderId: '9002', availableQuantity: 1, quantity: 1, refundAmount: 4400, refundPoints: 0 },
            ],
            freightAmount: 1200,
            refundAmount: 25400,
            refundPoints: 200,
          })
        }
        if (body.type === 'REFUND_ONLY' && body.items[0]?.quantity === 1) {
          // 第一次变更（减数量为 1）：模拟慢响应，晚于第三次返回
          secondEntered = true
          return slowSecond.promise
        }
        // 第三次变更（切换为 RETURN_REFUND）：快速返回，且 item 9001 availableQuantity 为 1
        return ok<AfterSalePreviewRsp>({
          items: [
            { itemOrderId: '9001', availableQuantity: 1, quantity: 1, refundAmount: 9900, refundPoints: 100 },
            { itemOrderId: '9002', availableQuantity: 1, quantity: 1, refundAmount: 4400, refundPoints: 0 },
          ],
          freightAmount: 0,
          refundAmount: 14300,
          refundPoints: 100,
        })
      },
    })

    await vi.waitFor(() => {
      expect(view.host.querySelector('[data-testid="preview-refund-amount"]')?.textContent).toContain('¥254.00')
    }, { interval: 5 })
    expect(view.host.querySelector('[data-testid="preview-freight-amount"]')?.textContent).toContain('¥12.00')
    expect(view.host.querySelector('[data-testid="preview-refund-points"]')?.textContent).toContain('200 积分')
    expect(previewReqs[0].type).toBe('REFUND_ONLY')

    // 减少 9001 数量到 1（发出第 2 次慢试算，等请求真正进入网络层后再发下一次请求模拟竞态）
    const decBtn = view.host.querySelector('[data-testid="qty-dec-9001"]') as HTMLButtonElement
    decBtn.click()
    await vi.waitFor(() => expect(secondEntered).toBe(true), { interval: 5 })
    expect(view.host.querySelector('[data-testid="qty-val-9001"]')?.textContent?.trim()).toBe('1')

    // 立刻切换售后类型为 RETURN_REFUND（发出第 3 次快试算）
    const returnBtn = view.host.querySelector('[data-testid="type-RETURN_REFUND"]') as HTMLButtonElement
    returnBtn.click()
    await vi.waitFor(() => {
      expect(view.host.querySelector('[data-testid="preview-refund-amount"]')?.textContent).toContain('¥143.00')
    }, { interval: 5 })
    expect(view.host.querySelector('[data-testid="preview-freight-amount"]')?.textContent).toContain('¥0.00')
    expect(view.host.querySelector('[data-testid="preview-refund-points"]')?.textContent).toContain('100 积分')

    // 慢响应迟到返回（旧数据 ¥999.99），不得覆盖新试算结果
    slowSecond.resolve(
      ok<AfterSalePreviewRsp>({
        items: [
          { itemOrderId: '9001', availableQuantity: 2, quantity: 1, refundAmount: 99999, refundPoints: 999 },
          { itemOrderId: '9002', availableQuantity: 1, quantity: 1, refundAmount: 0, refundPoints: 0 },
        ],
        freightAmount: 0,
        refundAmount: 99999,
        refundPoints: 999,
      }),
    )
    await nextTick()
    await Promise.resolve()
    await nextTick()

    expect(view.host.querySelector('[data-testid="preview-refund-amount"]')?.textContent).toContain('¥143.00')
    expect(view.host.querySelector('[data-testid="preview-refund-points"]')?.textContent).toContain('100 积分')

    // item 9001 的 availableQuantity=1（小于订单数量 2），加号按钮应禁用
    const incBtn = view.host.querySelector('[data-testid="qty-inc-9001"]') as HTMLButtonElement
    expect(incBtn.disabled).toBe(true)
  })

  it('后端试算拒绝时展示明确错误提示并禁用提交（含已核销自提 ORDER_STATUS_CONFLICT）', async () => {
    const view = await mountApply({
      order: makeOrder({
        status: 'RECEIVED',
        fulfillmentType: 'PICKUP',
        pickupLocationName: '静安寺烘焙坊',
        pickupCode: {
          code: '849261053318',
          qrPayload: 'PICKUP:849261053318',
          status: 'VERIFIED',
          verifiedAt: '2026-12-16T10:35:00+08:00',
        },
      }),
      onPreview: () => fail(163003, '订单状态已变更，请刷新后重试'),
    })

    await vi.waitFor(() => {
      expect(view.host.querySelector('[data-testid="preview-error"]')).not.toBeNull()
    }, { interval: 5 })
    const errText = view.host.querySelector('[data-testid="preview-error"]')?.textContent ?? ''
    expect(errText).toContain('订单状态已变更，请刷新后重试')
    expect(errText).toContain('已核销')

    const submitBtn = view.host.querySelector('[data-testid="submit-btn"]') as HTMLButtonElement
    expect(submitBtn.disabled).toBe(true)
  })

  it('校验申请原因必填/64字上限与补充说明500字上限，不通过时不发起提交', async () => {
    const createSpy = vi.fn()
    const view = await mountApply({
      order: makeOrder({ status: 'PAID' }),
      onPreview: () =>
        ok<AfterSalePreviewRsp>({
          items: [
            { itemOrderId: '9001', availableQuantity: 2, quantity: 2, refundAmount: 19800, refundPoints: 200 },
            { itemOrderId: '9002', availableQuantity: 1, quantity: 1, refundAmount: 4400, refundPoints: 0 },
          ],
          freightAmount: 1200,
          refundAmount: 25400,
          refundPoints: 200,
        }),
      onCreate: (body) => {
        createSpy(body)
        return ok<AfterSaleCreateRsp>({
          id: '9007199254749999',
          afterSaleNo: 'AS99',
          type: body.type,
          status: 'REFUNDED',
          refundAmount: 25400,
          refundPoints: 200,
        })
      },
    })

    await vi.waitFor(() => {
      expect(view.host.querySelector('[data-testid="preview-refund-amount"]')?.textContent).toContain('¥254.00')
    }, { interval: 5 })

    const submitBtn = view.host.querySelector('[data-testid="submit-btn"]') as HTMLButtonElement
    const reasonInput = view.host.querySelector('[data-testid="reason-input"]') as HTMLInputElement
    const descInput = view.host.querySelector('[data-testid="description-input"]') as HTMLTextAreaElement

    // 1. 空白原因
    setInputValue(reasonInput, '   ')
    submitBtn.click()
    await nextTick()
    expect(view.host.querySelector('[data-testid="submit-error"]')?.textContent).toContain('请填写申请原因')

    // 2. 原因超过 64 字符
    setInputValue(reasonInput, '原'.repeat(65))
    submitBtn.click()
    await nextTick()
    expect(view.host.querySelector('[data-testid="submit-error"]')?.textContent).toContain('64')

    // 3. 补充说明超过 500 字符
    setInputValue(reasonInput, '包装破损')
    setInputValue(descInput, '说'.repeat(501))
    submitBtn.click()
    await nextTick()
    expect(view.host.querySelector('[data-testid="submit-error"]')?.textContent).toContain('500')

    expect(createSpy).not.toHaveBeenCalled()
  })

  it('提交中禁用重复点击，失败重试复用原幂等键，改参后换新幂等键，成功后提示并跳转售后详情（退货退款）', async () => {
    const createCalls: { body: AfterSaleCreateReq; key: string }[] = []
    const firstPending = deferred<Envelope<AfterSaleCreateRsp | null>>()
    let attemptIndex = 0

    const view = await mountApply({
      order: makeOrder({
        status: 'SHIPPED',
        items: makeOrder().items.map((item) => ({
          ...item,
          shippedQty: item.quantity,
          remainingShipQty: 0,
          status: 'SHIPPED',
        })),
      }),
      onPreview: (body) =>
        ok<AfterSalePreviewRsp>({
          items: body.items.map((item) => ({
            itemOrderId: item.itemOrderId,
            availableQuantity: item.itemOrderId === '9001' ? 2 : 1,
            quantity: item.quantity,
            refundAmount: item.itemOrderId === '9001' ? 9900 * item.quantity : 4400,
            refundPoints: item.itemOrderId === '9001' ? 100 * item.quantity : 0,
          })),
          freightAmount: 0,
          refundAmount: 24200,
          refundPoints: 200,
        }),
      onCreate: (body, config) => {
        attemptIndex += 1
        createCalls.push({
          body,
          key: String(config.headers.get('Idempotency-Key') ?? ''),
        })
        if (attemptIndex === 1) {
          return firstPending.promise
        }
        if (attemptIndex === 2) {
          return fail(500001, '服务繁忙，请稍后重试')
        }
        return ok<AfterSaleCreateRsp>({
          id: '9007199254749101',
          afterSaleNo: 'AS202612160101',
          type: 'RETURN_REFUND',
          status: 'PENDING_REVIEW',
          refundAmount: 24200,
          refundPoints: 200,
        })
      },
    })

    await vi.waitFor(() => {
      expect(view.host.querySelector('[data-testid="preview-refund-amount"]')?.textContent).toContain('¥242.00')
    }, { interval: 5 })

    // 点击快捷原因
    const chip = view.host.querySelector('[data-testid="reason-chip-商品包装破损"]') as HTMLButtonElement
    chip.click()
    await nextTick()

    const submitBtn = view.host.querySelector('[data-testid="submit-btn"]') as HTMLButtonElement

    // 连续点击两次，提交中拦截第二次
    submitBtn.click()
    submitBtn.click()
    await vi.waitFor(() => expect(createCalls).toHaveLength(1), { interval: 5 })
    expect(submitBtn.disabled).toBe(true)

    // 第一次失败
    firstPending.resolve(fail(500001, '服务繁忙，请稍后重试'))
    await vi.waitFor(() => {
      expect(view.host.querySelector('[data-testid="submit-error"]')?.textContent).toContain('服务繁忙')
    }, { interval: 5 })

    // 同参数重试：必须复用同一个 Idempotency-Key
    submitBtn.click()
    await vi.waitFor(() => expect(createCalls).toHaveLength(2), { interval: 5 })
    expect(createCalls[0].key).toBeTruthy()
    expect(createCalls[1].key).toBe(createCalls[0].key)

    // 修改任意提交参数（补充说明）：必须生成新的 Idempotency-Key 并提交成功跳转详情
    const descInput = view.host.querySelector('[data-testid="description-input"]') as HTMLTextAreaElement
    setInputValue(descInput, '外箱破损，希望退货退款')
    await nextTick()
    submitBtn.click()

    await vi.waitFor(() => {
      expect(view.router.currentRoute.value.fullPath).toBe(`/s/${shopCode}/after-sales/9007199254749101`)
    }, { interval: 5 })
    expect(createCalls).toHaveLength(3)
    expect(createCalls[2].key).not.toBe(createCalls[1].key)
    expect(createCalls[2].body.type).toBe('RETURN_REFUND')
    expect(createCalls[2].body.reason).toBe('商品包装破损')
    expect(createCalls[2].body.description).toBe('外箱破损，希望退货退款')
    expect(showSuccessToast).toHaveBeenCalledWith('退货退款申请已提交，待商家审核')
  })

  it('免审仅退款提交成功时直接提示退款状态并跳转至售后详情页', async () => {
    const view = await mountApply({
      order: makeOrder({ status: 'PAID' }),
      onPreview: () =>
        ok<AfterSalePreviewRsp>({
          items: [
            { itemOrderId: '9001', availableQuantity: 2, quantity: 2, refundAmount: 19800, refundPoints: 200 },
            { itemOrderId: '9002', availableQuantity: 1, quantity: 1, refundAmount: 4400, refundPoints: 0 },
          ],
          freightAmount: 1200,
          refundAmount: 25400,
          refundPoints: 200,
        }),
      onCreate: () =>
        ok<AfterSaleCreateRsp>({
          id: '9007199254749202',
          afterSaleNo: 'AS202612160202',
          type: 'REFUND_ONLY',
          status: 'REFUNDED',
          refundAmount: 25400,
          refundPoints: 200,
        }),
    })

    await vi.waitFor(() => {
      expect(view.host.querySelector('[data-testid="preview-refund-amount"]')?.textContent).toContain('¥254.00')
    }, { interval: 5 })

    const chip = view.host.querySelector('[data-testid="reason-chip-拍错/多拍/不想要"]') as HTMLButtonElement
    chip.click()
    await nextTick()

    const submitBtn = view.host.querySelector('[data-testid="submit-btn"]') as HTMLButtonElement
    submitBtn.click()

    await vi.waitFor(() => {
      expect(view.router.currentRoute.value.fullPath).toBe(`/s/${shopCode}/after-sales/9007199254749202`)
    }, { interval: 5 })
    expect(showSuccessToast).toHaveBeenCalledWith('仅退款已提交，退款已完成')
  })
})
