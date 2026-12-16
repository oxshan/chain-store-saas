// @vitest-environment jsdom
import { Button, Empty, Icon, Loading, showToast } from 'vant'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import { clearToken, setToken } from '@/api/session'
import type { OrderPaymentStatus } from '@/types/payment'
import OrderPayResultPage from './OrderPayResultPage.vue'

vi.mock('@/router', () => ({ default: {} }))
vi.mock('vant', async (importOriginal) => {
  const original = await importOriginal<typeof import('vant')>()
  return {
    ...original,
    showToast: vi.fn(),
  }
})

const shopCode = 'orange-cake'
const payOrderId = '9007199254741001'

function makeStatus(overrides?: Partial<OrderPaymentStatus>): OrderPaymentStatus {
  return {
    pollState: 'SUCCESS',
    payOrderId,
    payOrderNo: '202612151620008901',
    shopOrderId: '9007199254741002',
    shopOrderNo: '202612151620008902',
    orderStatus: 'PAID',
    payAmount: 18800,
    expiredAt: null,
    paidAt: '2026-12-16T20:01:00+08:00',
    fulfillmentType: 'PICKUP',
    pickupLocationName: '静安寺烘焙坊',
    pickupDate: '2026-12-16',
    pickupSlotStart: '14:00',
    pickupSlotEnd: '16:00',
    expectedShipDate: null,
    latestPaymentStatus: 'SUCCESS',
    latestPayNo: 'PAY202612151620008901',
    ...overrides,
  }
}

interface Mounted {
  app: App
  host: HTMLDivElement
  router: ReturnType<typeof createRouter>
  statusCalls: number
  getStatusCalls: () => number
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

async function mountResult(options?: {
  shopCode?: string
  payOrderId?: string
  onStatus?: (callIndex: number) => OrderPaymentStatus | Promise<OrderPaymentStatus>
}): Promise<Mounted> {
  const code = options?.shopCode ?? shopCode
  const orderId = options?.payOrderId ?? payOrderId
  let statusCalls = 0

  if (code && !code.includes('/')) {
    mallHttp(code).axios.defaults.adapter = async (config) => {
      const url = config.url ?? ''
      if (url === `/orders/${encodeURIComponent(orderId)}/payment-status`) {
        statusCalls += 1
        const payload = options?.onStatus ? await options.onStatus(statusCalls) : makeStatus({ payOrderId: orderId })
        return {
          config,
          headers: {},
          status: 200,
          statusText: 'OK',
          data: { code: 0, msg: '', data: payload, traceId: null },
        }
      }
      throw new Error(`Unexpected request: ${url}`)
    }
  }

  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', name: 'landing', component: { template: '<div />' } },
      { path: '/s/:shopCode', name: 'shop-home', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders', name: 'order-list', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:shopOrderId', name: 'order-detail', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:payOrderId/pay', name: 'order-pay', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:payOrderId/pay-result', name: 'order-pay-result', component: { template: '<div />' } },
    ],
  })
  await router.push(`/s/${encodeURIComponent(code)}/orders/${encodeURIComponent(orderId)}/pay-result`)
  await router.isReady()

  const host = document.createElement('div')
  document.body.appendChild(host)
  const app = createApp(OrderPayResultPage, { shopCode: code, payOrderId: orderId })
  app.use(router)
  app.use(Button).use(Empty).use(Icon).use(Loading)
  app.component('VanNavBar', VanNavBarStub)
  app.mount(host)

  let unmounted = false
  const instance: Mounted = {
    app,
    host,
    router,
    statusCalls,
    getStatusCalls: () => statusCalls,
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

describe('OrderPayResultPage 05c 支付结果页', () => {
  it('支付成功（到店自提）：展示支付成功、自提门店与时段、核销码 F14 提示及按钮动作', async () => {
    const view = await mountResult({
      onStatus: () => makeStatus({ fulfillmentType: 'PICKUP', payAmount: 18800 }),
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('支付成功'), { interval: 5 })
    expect(view.host.textContent).toContain('188.00')
    expect(view.host.textContent).toContain('202612151620008902')
    expect(view.host.textContent).toContain('到店自提')
    expect(view.host.textContent).toContain('静安寺烘焙坊')
    expect(view.host.textContent).toContain('2026-12-16 14:00–16:00')
    expect(view.host.textContent).toContain('核销码将在订单详情查看')

    // 点击查看订单详情跳转到真实订单详情页
    view.buttonByText('查看订单详情').click()
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('order-detail'), { interval: 5 })
    expect(view.router.currentRoute.value.params.shopOrderId).toBe('9007199254741002')

    // 点击返回店铺首页
    view.buttonByText('返回店铺首页').click()
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('shop-home'), { interval: 5 })
  })

  it('支付成功（快递配送 + 0 元单）：展示「零元订单已支付」与预计发货日期', async () => {
    const view = await mountResult({
      onStatus: () =>
        makeStatus({
          fulfillmentType: 'EXPRESS',
          payAmount: 0,
          pickupLocationName: null,
          pickupDate: null,
          pickupSlotStart: null,
          pickupSlotEnd: null,
          expectedShipDate: '2026-12-17',
        }),
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('零元订单已支付'), { interval: 5 })
    expect(view.host.textContent).toContain('0.00')
    expect(view.host.textContent).toContain('快递配送')
    expect(view.host.textContent).toContain('预计 2026-12-17 起陆续发货')
  })

  it('待确认态：自动短轮询每 2 秒一次，收敛为 SUCCESS 后停止轮询', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-16T20:00:00+08:00'))

    const view = await mountResult({
      onStatus: (callIndex) =>
        callIndex < 3
          ? makeStatus({
              pollState: 'PENDING',
              orderStatus: 'CREATED',
              paidAt: null,
              expiredAt: '2026-12-16T20:14:32+08:00',
              latestPaymentStatus: 'CREATED',
            })
          : makeStatus({ pollState: 'SUCCESS', orderStatus: 'PAID' }),
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('支付待确认 / 未支付'), { interval: 5 })
    expect(view.host.textContent).toContain('剩余 14:32')
    expect(view.getStatusCalls()).toBe(1)

    // 第 1 次轮询（仍 PENDING）
    await vi.advanceTimersByTimeAsync(2000)
    expect(view.getStatusCalls()).toBe(2)

    // 第 2 次轮询（收敛为 SUCCESS）
    await vi.advanceTimersByTimeAsync(2000)
    await vi.waitFor(() => expect(view.host.textContent).toContain('支付成功'), { interval: 5 })
    expect(view.getStatusCalls()).toBe(3)

    // 收敛后不再继续轮询
    await vi.advanceTimersByTimeAsync(10000)
    expect(view.getStatusCalls()).toBe(3)
  })

  it('待确认态：最多轮询 5 次停止，组件卸载自动清理定时器，支持手动刷新与重新支付', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-16T20:00:00+08:00'))

    const pendingStatus = () =>
      makeStatus({
        pollState: 'PENDING',
        orderStatus: 'CREATED',
        paidAt: null,
        expiredAt: '2026-12-16T20:10:00+08:00',
        latestPaymentStatus: 'CREATED',
      })

    const view = await mountResult({ onStatus: pendingStatus })
    await vi.waitFor(() => expect(view.host.textContent).toContain('支付待确认 / 未支付'), { interval: 5 })
    expect(view.getStatusCalls()).toBe(1)

    // 推进 20 秒：初始 1 次 + 最多 5 次自动轮询 = 6 次
    await vi.advanceTimersByTimeAsync(20000)
    expect(view.getStatusCalls()).toBe(6)

    // 手动刷新
    view.buttonByText('刷新状态').click()
    await vi.waitFor(() => expect(view.getStatusCalls()).toBe(7), { interval: 5 })
    expect(showToast).toHaveBeenCalledWith('暂未收到支付成功通知，请稍后再试')

    // 点击重新支付跳转收银台
    view.buttonByText('重新支付').click()
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('order-pay'), { interval: 5 })

    // 再挂载一个 PENDING 实例验证卸载清理定时器
    const view2 = await mountResult({ onStatus: pendingStatus })
    await vi.waitFor(() => expect(view2.getStatusCalls()).toBe(1), { interval: 5 })
    view2.unmount()
    await vi.advanceTimersByTimeAsync(10000)
    expect(view2.getStatusCalls()).toBe(1)
  })

  it('已取消态：展示订单已取消与库存优惠券退回说明，点击返回店铺首页', async () => {
    const view = await mountResult({
      onStatus: () =>
        makeStatus({
          pollState: 'CLOSED',
          orderStatus: 'CANCELED',
          paidAt: null,
          latestPaymentStatus: 'CLOSED',
        }),
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('订单已取消'), { interval: 5 })
    expect(view.host.textContent).toContain('库存与优惠券已自动退回')

    view.buttonByText('返回店铺首页').click()
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('shop-home'), { interval: 5 })
  })

  it('非法参数保护：无效 shopCode 或 payOrderId 不发请求', async () => {
    const view = await mountResult({ shopCode: 'bad/shop', payOrderId: 'abc' })
    await vi.waitFor(() => expect(view.host.textContent).toContain('订单参数无效'), { interval: 5 })
    expect(view.getStatusCalls()).toBe(0)
  })
})
