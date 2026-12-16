// @vitest-environment jsdom
import { Button, Empty, Icon, Loading, showConfirmDialog, showToast } from 'vant'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import { clearToken, setToken } from '@/api/session'
import type { CreatePaymentResult, OrderPaymentStatus } from '@/types/payment'
import OrderPayPage from './OrderPayPage.vue'

vi.mock('@/router', () => ({ default: {} }))
vi.mock('vant', async (importOriginal) => {
  const original = await importOriginal<typeof import('vant')>()
  return {
    ...original,
    showConfirmDialog: vi.fn(),
    showToast: vi.fn(),
  }
})

const shopCode = 'orange-cake'
const payOrderId = '9007199254741001'

function makeStatus(overrides?: Partial<OrderPaymentStatus>): OrderPaymentStatus {
  return {
    pollState: 'PENDING',
    payOrderId,
    payOrderNo: '202612151620008901',
    shopOrderId: '9007199254741002',
    shopOrderNo: '202612151620008902',
    orderStatus: 'CREATED',
    payAmount: 18800,
    expiredAt: '2026-12-16T20:15:00+08:00',
    paidAt: null,
    fulfillmentType: 'PICKUP',
    pickupLocationName: '静安寺烘焙坊',
    pickupDate: '2026-12-16',
    pickupSlotStart: '14:00',
    pickupSlotEnd: '16:00',
    expectedShipDate: null,
    latestPaymentStatus: 'CREATED',
    latestPayNo: 'PAY202612151620008901',
    ...overrides,
  }
}

interface Mounted {
  app: App
  host: HTMLDivElement
  router: ReturnType<typeof createRouter>
  navigate: ReturnType<typeof vi.fn<(url: string) => void>>
  requests: { method: string; url: string; params?: Record<string, unknown>; body?: Record<string, unknown>; idempotencyKey?: string | null }[]
  buttonByText: (text: string) => HTMLButtonElement
  unmount: () => void
}

const mountedApps: Mounted[] = []

// Stub VanNavBar 避免 Vant usePlaceholder/useHeight 在 onMounted 中调度无法取消的真实 setTimeout，
// 防止 jsdom 销毁 window 后触发 ReferenceError: window is not defined。
const VanNavBarStub = defineComponent({
  name: 'VanNavBar',
  props: {
    title: { type: String, default: '' },
    leftArrow: { type: Boolean, default: false },
  },
  emits: ['click-left', 'click-right'],
  setup(props) {
    return () => h('header', { class: 'van-nav-bar-stub' }, props.title)
  },
})

async function mountCashier(options?: {
  shopCode?: string
  payOrderId?: string
  onStatus?: (callIndex: number) => OrderPaymentStatus | Promise<OrderPaymentStatus>
  onPay?: (body: Record<string, unknown>, key: string) => CreatePaymentResult | Promise<CreatePaymentResult>
  onCancel?: (key: string) => void | Promise<void>
}): Promise<Mounted> {
  const code = options?.shopCode ?? shopCode
  const orderId = options?.payOrderId ?? payOrderId
  const requests: Mounted['requests'] = []
  let statusCalls = 0

  if (code && !code.includes('/')) {
    mallHttp(code).axios.defaults.adapter = async (config) => {
      const url = config.url ?? ''
      const method = (config.method ?? 'get').toUpperCase()
      const body = config.data ? (JSON.parse(config.data) as Record<string, unknown>) : undefined
      const idempotencyKey = config.headers.get('Idempotency-Key') ? String(config.headers.get('Idempotency-Key')) : null
      requests.push({ method, url, params: config.params as Record<string, unknown> | undefined, body, idempotencyKey })

      let payload: unknown
      if (url === '/shop') {
        payload = { shopCode: code, name: '橘子蛋糕', businessMode: 'CHAIN', expressEnabled: true, pickupEnabled: true, setupCompleted: true, logoUrl: null, contactPhone: null, contactAddress: null }
      } else if (url === `/orders/${encodeURIComponent(orderId)}/payment-status`) {
        statusCalls += 1
        payload = options?.onStatus ? await options.onStatus(statusCalls) : makeStatus({ payOrderId: orderId })
      } else if (url === '/payments') {
        payload = options?.onPay
          ? await options.onPay(body ?? {}, idempotencyKey ?? '')
          : {
              paymentId: '9007199254742001',
              payNo: 'PAY202612151620008901',
              payOrderId: orderId,
              payOrderNo: '202612151620008901',
              amount: 18800,
              status: 'CREATED',
              payUrl: 'https://wxpay.mock.local/cashier?payNo=PAY202612151620008901',
              expireAt: '2026-12-16T20:15:00+08:00',
            }
      } else if (url === `/orders/${encodeURIComponent(orderId)}/cancel`) {
        if (options?.onCancel) await options.onCancel(idempotencyKey ?? '')
        payload = null
      } else {
        throw new Error(`Unexpected request: ${method} ${url}`)
      }
      return {
        config,
        headers: {},
        status: 200,
        statusText: 'OK',
        data: { code: 0, msg: '', data: payload, traceId: null },
      }
    }
  }

  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', name: 'landing', component: { template: '<div />' } },
      { path: '/s/:shopCode', name: 'shop-home', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:payOrderId/pay', name: 'order-pay', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:payOrderId/pay-result', name: 'order-pay-result', component: { template: '<div />' } },
    ],
  })
  await router.push(`/s/${encodeURIComponent(code)}/orders/${encodeURIComponent(orderId)}/pay`)
  await router.isReady()

  const navigate = vi.fn<(url: string) => void>()
  const host = document.createElement('div')
  document.body.appendChild(host)
  const app = createApp(OrderPayPage, { shopCode: code, payOrderId: orderId, navigate })
  app.use(router)
  app.use(Button).use(Empty).use(Icon).use(Loading)
  app.component('VanNavBar', VanNavBarStub)
  app.mount(host)

  let unmounted = false
  const instance: Mounted = {
    app,
    host,
    router,
    navigate,
    requests,
    buttonByText(text: string) {
      const found = Array.from(host.querySelectorAll('button')).find((btn) => btn.textContent?.includes(text))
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
  await nextTick()
  return instance
}

beforeEach(() => {
  vi.stubGlobal('localStorage', { setItem: vi.fn(), removeItem: vi.fn(), getItem: vi.fn(() => null) })
  setToken('buyer-token')
  vi.mocked(showConfirmDialog).mockReset()
  vi.mocked(showToast).mockReset()
})

afterEach(() => {
  while (mountedApps.length) mountedApps.pop()!.unmount()
  clearToken()
  vi.clearAllTimers()
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('OrderPayPage 05d 收银台', () => {
  it('展示倒计时与订单信息，倒计时归零后触发一次 sync=true 刷新并收敛跳转结果页', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-16T20:14:58+08:00'))

    const view = await mountCashier({
      onStatus: (callIndex) =>
        callIndex === 1
          ? makeStatus({ expiredAt: '2026-12-16T20:15:00+08:00' })
          : makeStatus({ pollState: 'CLOSED', orderStatus: 'CLOSED', expiredAt: '2026-12-16T20:15:00+08:00' }),
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('00:02'), { interval: 5 })
    expect(view.host.textContent).toContain('188.00')
    expect(view.host.textContent).toContain('橘子蛋糕 · 静安寺烘焙坊')
    expect(view.host.textContent).toContain('202612151620008902')
    expect(view.host.textContent).toContain('PAY202612151620008901')
    expect(view.host.textContent).toContain('微信支付')

    // 推进 3 秒让倒计时归零，自动触发一次 sync=true 刷新并跳转 order-pay-result
    await vi.advanceTimersByTimeAsync(3000)
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('order-pay-result'), { interval: 5 })

    const statusCalls = view.requests.filter((r) => r.url.endsWith('/payment-status'))
    expect(statusCalls).toHaveLength(2)
    expect(statusCalls[0].params).toEqual({ sync: true })
    expect(statusCalls[1].params).toEqual({ sync: true })
  })

  it('防连点发起支付：携带 Idempotency-Key、scene=H5 与本店铺 returnUrl，并调用安全跳转钩子', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-16T20:00:00+08:00'))

    let resolvePay!: (value: CreatePaymentResult) => void
    const pendingPay = new Promise<CreatePaymentResult>((resolve) => {
      resolvePay = resolve
    })

    const view = await mountCashier({
      onPay: () => pendingPay,
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('立即支付'), { interval: 5 })

    const payBtn = view.buttonByText('立即支付')
    payBtn.click()
    payBtn.click()
    payBtn.click()

    await vi.waitFor(() => expect(view.requests.filter((r) => r.url === '/payments')).toHaveLength(1), { interval: 5 })
    const payCalls = view.requests.filter((r) => r.url === '/payments')
    expect(payCalls).toHaveLength(1)
    expect(payCalls[0].idempotencyKey).toMatch(/^[\da-f-]{36}$/)
    expect(payCalls[0].body).toEqual({
      payOrderId,
      scene: 'H5',
      returnUrl: `/s/${shopCode}/orders/${payOrderId}/pay-result`,
    })

    resolvePay({
      paymentId: '9007199254742001',
      payNo: 'PAY202612151620008901',
      payOrderId,
      payOrderNo: '202612151620008901',
      amount: 18800,
      status: 'CREATED',
      payUrl: 'https://wxpay.mock.local/cashier?payNo=PAY202612151620008901',
      expireAt: '2026-12-16T20:15:00+08:00',
    })

    await vi.waitFor(() => expect(view.navigate).toHaveBeenCalledTimes(1), { interval: 5 })
    expect(view.navigate).toHaveBeenCalledWith('https://wxpay.mock.local/cashier?payNo=PAY202612151620008901')
  })

  it('拦截非法 payUrl 协议（javascript:/data:），不触发跳转并给出提示', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-16T20:00:00+08:00'))

    const view = await mountCashier({
      onPay: () => ({
        paymentId: '9007199254742001',
        payNo: 'PAY202612151620008901',
        payOrderId,
        payOrderNo: '202612151620008901',
        amount: 18800,
        status: 'CREATED',
        payUrl: 'javascript:alert(1)',
        expireAt: '2026-12-16T20:15:00+08:00',
      }),
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('立即支付'), { interval: 5 })
    view.buttonByText('立即支付').click()

    await vi.waitFor(() => expect(showToast).toHaveBeenCalledWith('支付跳转地址异常，请稍后重试'), { interval: 5 })
    expect(view.navigate).not.toHaveBeenCalled()
  })

  it('拦截 data: 协议 payUrl，不触发跳转并给出提示', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-16T20:00:00+08:00'))

    const view = await mountCashier({
      onPay: () => ({
        paymentId: '9007199254742002',
        payNo: 'PAY202612151620008902',
        payOrderId,
        payOrderNo: '202612151620008901',
        amount: 18800,
        status: 'CREATED',
        payUrl: 'data:text/html,<script>alert(1)</script>',
        expireAt: '2026-12-16T20:15:00+08:00',
      }),
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('立即支付'), { interval: 5 })
    view.buttonByText('立即支付').click()

    await vi.waitFor(() => expect(showToast).toHaveBeenCalledWith('支付跳转地址异常，请稍后重试'), { interval: 5 })
    expect(view.navigate).not.toHaveBeenCalled()
  })

  it('取消订单：二次确认取消时不发请求，确认后带 Idempotency-Key 取消并跳转结果页', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-16T20:00:00+08:00'))

    const view = await mountCashier()
    await vi.waitFor(() => expect(view.host.textContent).toContain('取消订单'), { interval: 5 })

    // 第一次点击取消弹窗 -> 不发请求
    vi.mocked(showConfirmDialog).mockRejectedValueOnce(new Error('cancel'))
    view.buttonByText('取消订单').click()
    await nextTick()
    expect(view.requests.filter((r) => r.url.endsWith('/cancel'))).toHaveLength(0)

    // 第二次确认取消 -> 带 Idempotency-Key 发请求并跳转结果页
    vi.mocked(showConfirmDialog).mockResolvedValueOnce('confirm')
    view.buttonByText('取消订单').click()
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('order-pay-result'), { interval: 5 })

    const cancelCalls = view.requests.filter((r) => r.url.endsWith('/cancel'))
    expect(cancelCalls).toHaveLength(1)
    expect(cancelCalls[0].idempotencyKey).toMatch(/^[\da-f-]{36}$/)
  })

  it('进入收银台时若订单已终态（SUCCESS / CLOSED），自动 router.replace 跳转结果页', async () => {
    const view = await mountCashier({
      onStatus: () => makeStatus({ pollState: 'SUCCESS', orderStatus: 'PAID', paidAt: '2026-12-16T20:01:00+08:00' }),
    })

    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('order-pay-result'), { interval: 5 })
    expect(view.router.currentRoute.value.fullPath).toBe(`/s/${shopCode}/orders/${payOrderId}/pay-result`)
  })

  it('跨店或非法参数校验：无效 shopCode / payOrderId 不发请求并展示错误态', async () => {
    const view = await mountCashier({ shopCode: '../other-shop', payOrderId: 'bad-id' })
    await vi.waitFor(() => expect(view.host.textContent).toContain('订单参数无效'), { interval: 5 })
    expect(view.requests).toHaveLength(0)
  })
})
