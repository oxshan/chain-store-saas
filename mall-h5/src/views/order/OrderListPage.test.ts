// @vitest-environment jsdom
import { Button, Empty, Icon, Loading, showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import { clearToken, setToken } from '@/api/session'
import type { MallOrderListItem } from '@/types/order'
import OrderListPage from './OrderListPage.vue'

vi.mock('@/router', () => ({ default: {} }))
vi.mock('vant', async (importOriginal) => {
  const original = await importOriginal<typeof import('vant')>()
  return {
    ...original,
    showConfirmDialog: vi.fn().mockResolvedValue('confirm'),
    showSuccessToast: vi.fn(),
    showToast: vi.fn(),
  }
})

const shopCode = 'orange-cake'

function makeOrder(overrides?: Partial<MallOrderListItem>): MallOrderListItem {
  return {
    shopOrderId: '9007199254742001',
    payOrderId: '9007199254741001',
    orderNo: '202612161400001001',
    status: 'SHIPPED',
    statusEx: null,
    fulfillmentType: 'EXPRESS',
    locationId: '101',
    locationName: '橘子蛋糕 · 线上发货仓',
    pickupLocationId: null,
    pickupLocationName: null,
    quantity: 1,
    goodsAmount: 12800,
    promotionAmount: 1000,
    pointsAmount: 0,
    freightAmount: 0,
    payAmount: 11800,
    pickupDate: null,
    pickupSlotStart: null,
    pickupSlotEnd: null,
    createdAt: '2026-12-16T10:00:00+08:00',
    expiredAt: null,
    items: [
      {
        itemOrderId: '9007199254743001',
        productId: '501',
        skuId: '601',
        title: '手工发酵黄油可颂礼盒装',
        imageKey: null,
        imageUrl: null,
        specText: '6 枚礼盒装',
        quantity: 1,
        shippedQty: 1,
        remainingShipQty: 0,
        unitPrice: 12800,
        originalPrice: null,
        goodsAmount: 12800,
        promotionAmount: 1000,
        pointsAmount: 0,
        payAmount: 11800,
        status: 'SHIPPED',
        statusEx: null,
      },
    ],
    ...overrides,
  }
}

const VanNavBarStub = defineComponent({
  name: 'VanNavBar',
  props: { title: { type: String, default: '' }, leftArrow: { type: Boolean, default: false } },
  emits: ['click-left'],
  setup(props) {
    return () => h('header', { class: 'van-nav-bar-stub' }, props.title)
  },
})

const VanTabsStub = defineComponent({
  name: 'VanTabs',
  props: { active: { type: [String, Number], default: 'ALL' } },
  emits: ['change'],
  setup(props, { slots, emit }) {
    return () => {
      const raw = slots.default?.() ?? []
      const tabVnodes = raw.flatMap((node) => (Array.isArray(node.children) ? node.children : [node]))
      return h(
        'div',
        { class: 'van-tabs-stub', 'data-active': String(props.active) },
        tabVnodes.map((vnode) => {
          const v = vnode as { props?: { name?: string; title?: string } }
          const tabName = v.props?.name ?? ''
          const tabTitle = v.props?.title ?? ''
          return h(
            'button',
            {
              type: 'button',
              class: 'tab-btn',
              'data-tab': tabName,
              onClick: () => emit('change', tabName),
            },
            tabTitle,
          )
        }),
      )
    }
  },
})

const VanTabStub = defineComponent({
  name: 'VanTab',
  props: { name: { type: String, default: '' }, title: { type: String, default: '' } },
  setup() {
    return () => null
  },
})

interface Mounted {
  host: HTMLDivElement
  router: ReturnType<typeof createRouter>
  buttonByText: (text: string) => HTMLButtonElement
  unmount: () => void
}

const mountedApps: Mounted[] = []

async function mountList(options: {
  initialTab?: string
  onRequest: (method: string, url: string, params?: Record<string, unknown>, headers?: Record<string, unknown>) => unknown
}): Promise<Mounted> {
  mallHttp(shopCode).axios.defaults.adapter = async (config) => {
    const data = await options.onRequest(
      (config.method ?? 'get').toUpperCase(),
      config.url ?? '',
      config.params as Record<string, unknown> | undefined,
      config.headers as unknown as Record<string, unknown>,
    )
    return {
      config,
      headers: {},
      status: 200,
      statusText: 'OK',
      data: { code: 0, msg: '', data, traceId: null },
    }
  }

  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/s/:shopCode', name: 'shop-home', component: { template: '<div />' } },
      { path: '/s/:shopCode/me', name: 'profile', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders', name: 'order-list', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:shopOrderId', name: 'order-detail', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:payOrderId/pay', name: 'order-pay', component: { template: '<div />' } },
    ],
  })
  const query = options.initialTab ? `?tab=${options.initialTab}` : ''
  await router.push(`/s/${shopCode}/orders${query}`)
  await router.isReady()

  const host = document.createElement('div')
  document.body.appendChild(host)
  const app: App = createApp(OrderListPage, { shopCode })
  app.use(router)
  app.use(Button).use(Empty).use(Icon).use(Loading)
  app.component('VanNavBar', VanNavBarStub)
  app.component('VanTabs', VanTabsStub)
  app.component('VanTab', VanTabStub)
  app.mount(host)

  let unmounted = false
  const instance: Mounted = {
    host,
    router,
    buttonByText(text: string) {
      const found = Array.from(host.querySelectorAll('button')).find((b) => b.textContent?.includes(text))
      if (!found) throw new Error(`Button not found: ${text}`)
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
  vi.mocked(showConfirmDialog).mockReset().mockResolvedValue('confirm')
  vi.mocked(showSuccessToast).mockReset()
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

describe('OrderListPage 06a 我的订单列表', () => {
  it('支持游标分页加载更多、Tab 切换、去支付与确认收货（带 Idempotency-Key）', async () => {
    const requests: { method: string; url: string; params?: Record<string, unknown>; idempotencyKey?: string }[] = []

    const view = await mountList({
      onRequest: (method, url, params, headers) => {
        const key = typeof headers?.['Idempotency-Key'] === 'string' ? headers['Idempotency-Key'] : undefined
        requests.push({ method, url, params, idempotencyKey: key })
        if (method === 'GET' && url === '/orders') {
          if (params?.cursor === 'cur-2') {
            return {
              list: [
                makeOrder({
                  shopOrderId: '9007199254742002',
                  payOrderId: '9007199254741002',
                  status: 'CREATED',
                  fulfillmentType: 'PICKUP',
                  pickupLocationName: '静安寺烘焙坊',
                  payAmount: 16800,
                }),
              ],
              nextCursor: null,
              hasMore: false,
            }
          }
          return {
            list: [makeOrder()],
            nextCursor: 'cur-2',
            hasMore: true,
          }
        }
        if (method === 'POST' && url === '/orders/9007199254742001/confirm-receive') {
          return {
            shopOrderId: '9007199254742001',
            orderNo: '202612161400001001',
            status: 'RECEIVED',
            receiveType: 'MANUAL',
            receiveTime: '2026-12-16T15:00:00+08:00',
            expiredAt: null,
          }
        }
        throw new Error(`Unexpected ${method} ${url}`)
      },
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('手工发酵黄油可颂礼盒装'), { interval: 5 })
    expect(view.host.textContent).toContain('118.00')
    expect(view.host.textContent).toContain('加载更多')

    // 点击加载更多
    view.buttonByText('加载更多').click()
    await vi.waitFor(() => expect(view.host.textContent).toContain('静安寺烘焙坊'), { interval: 5 })
    expect(view.host.textContent).toContain('没有更多订单了')

    // 点击确认收货（校验 Idempotency-Key）
    view.buttonByText('确认收货').click()
    await vi.waitFor(() =>
      expect(requests.some((r) => r.method === 'POST' && r.url === '/orders/9007199254742001/confirm-receive')).toBe(true),
      { interval: 5 },
    )
    const confirmReq = requests.find((r) => r.url === '/orders/9007199254742001/confirm-receive')
    expect(confirmReq?.idempotencyKey).toBeTruthy()
    expect(showSuccessToast).toHaveBeenCalledWith('已确认收货')

    // 切换 Tab 到待自提
    const pickupTab = view.host.querySelector('[data-tab="PENDING_PICKUP"]') as HTMLButtonElement
    pickupTab.click()
    await vi.waitFor(
      () => expect(requests.some((r) => r.method === 'GET' && r.params?.tab === 'PENDING_PICKUP')).toBe(true),
      { interval: 5 },
    )
  })

  it('终态订单支持二次确认软删并从列表移除', async () => {
    let deleted = false
    const view = await mountList({
      initialTab: 'COMPLETED',
      onRequest: (method, url) => {
        if (method === 'GET' && url === '/orders') {
          return {
            list: [makeOrder({ shopOrderId: '9007199254742099', status: 'COMPLETED' })],
            nextCursor: null,
            hasMore: false,
          }
        }
        if (method === 'DELETE' && url === '/orders/9007199254742099') {
          deleted = true
          return null
        }
        throw new Error(`Unexpected ${method} ${url}`)
      },
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('删除订单'), { interval: 5 })
    view.buttonByText('删除订单').click()
    await vi.waitFor(() => expect(deleted).toBe(true), { interval: 5 })
    await vi.waitFor(() => expect(view.host.textContent).toContain('暂无相关订单'), { interval: 5 })
  })
})
