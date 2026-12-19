// @vitest-environment jsdom
import { Button, Empty, Icon, Loading, showConfirmDialog, showSuccessToast } from 'vant'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import { clearToken, setToken } from '@/api/session'
import type { MallOrderDetail, ShipmentTraceSummary } from '@/types/order'
import OrderDetailPage from './OrderDetailPage.vue'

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
const shopOrderId = '9007199254742001'

function makeExpressDetail(overrides?: Partial<MallOrderDetail>): MallOrderDetail {
  return {
    shopOrderId,
    payOrderId: '9007199254741001',
    orderNo: '202612161400001001',
    status: 'SHIPPED',
    statusEx: null,
    reverseStatus: 'NONE',
    fulfillmentType: 'EXPRESS',
    locationId: '101',
    locationName: '线上发货仓',
    pickupLocationId: null,
    pickupLocationName: null,
    pickupLocationAddress: null,
    pickupLocationPhone: null,
    quantity: 2,
    goodsAmount: 27600,
    promotionAmount: 5600,
    pointsUsed: 0,
    pointsAmount: 0,
    freightAmount: 1200,
    payAmount: 23200,
    promotionSummary: {
      fullReductionAmount: 3600,
      couponAmount: 2000,
      memberCouponId: '8001',
      pointsUsed: 0,
      pointsAmount: 0,
      fullReductions: [],
    },
    pickupDate: null,
    pickupSlotStart: null,
    pickupSlotEnd: null,
    expectedShipDate: '2026-12-16',
    buyerRemark: '请放前台',
    receiveType: null,
    cancelReason: null,
    createdAt: '2026-12-15T16:20:00+08:00',
    payTime: '2026-12-15T16:21:00+08:00',
    shipTime: '2026-12-16T09:00:00+08:00',
    receiveTime: null,
    completeTime: null,
    cancelTime: null,
    expiredAt: null,
    shippingAddress: {
      name: '林知夏',
      phone: '138****8821',
      province: '上海市',
      city: '上海市',
      district: '静安区',
      street: '南京西路',
      detail: '1266号恒隆广场1期2805',
    },
    pickupCode: null,
    items: [
      {
        itemOrderId: '9001',
        productId: '501',
        skuId: '601',
        title: '柑橘伯爵鲜奶生日蛋糕',
        imageKey: null,
        imageUrl: null,
        specText: '6寸',
        quantity: 1,
        shippedQty: 1,
        remainingShipQty: 0,
        unitPrice: 19800,
        originalPrice: null,
        goodsAmount: 19800,
        promotionAmount: 4000,
        pointsAmount: 0,
        payAmount: 15800,
        status: 'SHIPPED',
        statusEx: null,
      },
      {
        itemOrderId: '9002',
        productId: '502',
        skuId: '602',
        title: '香橙芝士慕斯切块礼盒',
        imageKey: null,
        imageUrl: null,
        specText: '4枚装',
        quantity: 1,
        shippedQty: 1,
        remainingShipQty: 0,
        unitPrice: 7800,
        originalPrice: null,
        goodsAmount: 7800,
        promotionAmount: 1600,
        pointsAmount: 0,
        payAmount: 6200,
        status: 'SHIPPED',
        statusEx: null,
      },
    ],
    shipments: [
      {
        shipmentId: '7001',
        packageSeq: 1,
        companyCode: 'SF',
        companyName: '顺丰冷链',
        waybillNo: 'SF1682930485120',
        shippedBy: '11',
        shippedAt: '2026-12-16T08:30:00+08:00',
        trackState: 'SIGNED',
        trackStateName: '已签收',
        lastTrackAt: '2026-12-16T11:20:00+08:00',
        signedAt: '2026-12-16T11:20:00+08:00',
        items: [{ id: '1', itemOrderId: '9001', quantity: 1 }],
      },
      {
        shipmentId: '7002',
        packageSeq: 2,
        companyCode: 'JD',
        companyName: '京东快递',
        waybillNo: 'JD0094827165320',
        shippedBy: '11',
        shippedAt: '2026-12-16T09:00:00+08:00',
        trackState: 'DELIVERING',
        trackStateName: '派件中',
        lastTrackAt: '2026-12-16T10:12:00+08:00',
        signedAt: null,
        items: [{ id: '2', itemOrderId: '9002', quantity: 1 }],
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

interface Mounted {
  host: HTMLDivElement
  router: ReturnType<typeof createRouter>
  buttonByText: (text: string) => HTMLButtonElement
  unmount: () => void
}

const mountedApps: Mounted[] = []

interface TraceHandlerArgs {
  shipmentId: string
  refresh: boolean
}

async function mountDetail(
  detailPayload: MallOrderDetail,
  onPost?: (url: string) => unknown,
  onTrace?: (args: TraceHandlerArgs) => ShipmentTraceSummary,
): Promise<Mounted> {
  mallHttp(shopCode).axios.defaults.adapter = async (config) => {
    const method = (config.method ?? 'get').toUpperCase()
    const url = config.url ?? ''
    if (method === 'GET' && url === `/orders/${shopOrderId}`) {
      return {
        config,
        headers: {},
        status: 200,
        statusText: 'OK',
        data: { code: 0, msg: '', data: detailPayload, traceId: null },
      }
    }
    const traceMatch = method === 'GET' ? url.match(/^\/orders\/([^/]+)\/shipments\/([^/]+)\/traces$/) : null
    if (traceMatch && onTrace) {
      const params = (config.params ?? {}) as { refresh?: boolean }
      return {
        config,
        headers: {},
        status: 200,
        statusText: 'OK',
        data: {
          code: 0,
          msg: '',
          data: onTrace({ shipmentId: traceMatch[2], refresh: Boolean(params.refresh) }),
          traceId: null,
        },
      }
    }
    if (method === 'POST' && onPost) {
      return {
        config,
        headers: {},
        status: 200,
        statusText: 'OK',
        data: { code: 0, msg: '', data: onPost(url), traceId: null },
      }
    }
    throw new Error(`Unexpected ${method} ${url}`)
  }

  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/s/:shopCode/orders', name: 'order-list', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:shopOrderId', name: 'order-detail', component: { template: '<div />' } },
      { path: '/s/:shopCode/orders/:payOrderId/pay', name: 'order-pay', component: { template: '<div />' } },
      { path: '/s/:shopCode/after-sales/apply', name: 'after-sale-apply', component: { template: '<div />' } },
    ],
  })
  await router.push(`/s/${shopCode}/orders/${shopOrderId}`)
  await router.isReady()

  const host = document.createElement('div')
  document.body.appendChild(host)
  const app: App = createApp(OrderDetailPage, { shopCode, shopOrderId })
  app.use(router)
  app.use(Button).use(Empty).use(Icon).use(Loading)
  app.component('VanNavBar', VanNavBarStub)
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
})

afterEach(() => {
  while (mountedApps.length) mountedApps.pop()!.unmount()
  clearToken()
  vi.clearAllTimers()
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('OrderDetailPage 06 快递详情 & 07 自提详情', () => {
  it('快递单：展示多包裹明细、运单号、收货地址、优惠拆分与确认收货', async () => {
    let confirmed = false
    const view = await mountDetail(makeExpressDetail(), (url) => {
      if (url === `/orders/${shopOrderId}/confirm-receive`) {
        confirmed = true
        return {
          shopOrderId,
          orderNo: '202612161400001001',
          status: 'RECEIVED',
          receiveType: 'MANUAL',
          receiveTime: '2026-12-16T18:00:00+08:00',
          expiredAt: null,
        }
      }
      throw new Error(`Unexpected POST ${url}`)
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('顺丰冷链'), { interval: 5 })
    expect(view.host.textContent).toContain('共 2 个包裹')
    expect(view.host.textContent).toContain('SF1682930485120')
    expect(view.host.textContent).toContain('JD0094827165320')
    expect(view.host.textContent).toContain('林知夏')
    expect(view.host.textContent).toContain('232.00')

    view.buttonByText('确认收货').click()
    await vi.waitFor(() => expect(confirmed).toBe(true), { interval: 5 })
  })

  it('自提单（待核销）：本地纯前端渲染 SVG 二维码与 12 位核销码', async () => {
    const view = await mountDetail(
      makeExpressDetail({
        status: 'PAID',
        fulfillmentType: 'PICKUP',
        pickupLocationId: '201',
        pickupLocationName: '静安寺烘焙坊',
        pickupLocationAddress: '上海市静安区愚园路188号底层商铺',
        pickupLocationPhone: '021-62345678',
        pickupDate: '2026-12-16',
        pickupSlotStart: '10:00:00',
        pickupSlotEnd: '11:00:00',
        shippingAddress: null,
        shipments: [],
        pickupCode: {
          code: '849261053318',
          qrPayload: 'PICKUP:849261053318',
          status: 'PENDING',
          verifiedAt: null,
        },
      }),
    )

    await vi.waitFor(() => expect(view.host.querySelector('[data-testid="pickup-qr-img"]')).not.toBeNull(), {
      interval: 5,
    })
    const qrImg = view.host.querySelector('[data-testid="pickup-qr-img"]') as HTMLImageElement
    expect(qrImg.getAttribute('src')?.startsWith('data:image/svg+xml;charset=utf-8,')).toBe(true)
    expect(view.host.textContent).toContain('8492 6105 3318')
    expect(view.host.textContent).toContain('静安寺烘焙坊')
    expect(view.host.querySelector('[data-testid="verified-stamp"]')).toBeNull()
  })

  it('自提单（已核销）：展示已核销印章与核销时间（兼容后端 PickupCodeStatus.USED）', async () => {
    const view = await mountDetail(
      makeExpressDetail({
        status: 'RECEIVED',
        fulfillmentType: 'PICKUP',
        pickupLocationName: '静安寺烘焙坊',
        shippingAddress: null,
        shipments: [],
        pickupCode: {
          code: '849261053318',
          qrPayload: 'PICKUP:849261053318',
          status: 'USED',
          verifiedAt: '2026-12-16T10:35:00+08:00',
        },
      }),
    )

    await vi.waitFor(() => expect(view.host.querySelector('[data-testid="verified-stamp"]')).not.toBeNull(), {
      interval: 5,
    })
    expect(view.host.textContent).toContain('已核销')
    expect(view.host.textContent).toContain('2026-12-16 10:35')
    expect(view.host.textContent).not.toContain('待核销')
  })

  it('快递多包裹：支持逐个包裹独立展开物流轨迹、刷新轨迹与异常态高亮', async () => {
    const calls: TraceHandlerArgs[] = []
    const view = await mountDetail(makeExpressDetail(), undefined, ({ shipmentId, refresh }) => {
      calls.push({ shipmentId, refresh })
      if (shipmentId === '7001') {
        return {
          shipmentId: '7001',
          shopOrderId,
          shipmentType: 'DELIVERY',
          packageSeq: 1,
          companyCode: 'SF',
          companyName: '顺丰冷链',
          waybillNo: 'SF1682930485120',
          trackSubscribed: true,
          trackState: '3',
          trackBasicState: '3',
          trackStateName: '已签收',
          abnormal: false,
          lastTrackAt: '2026-12-16T11:20:00+08:00',
          signedAt: '2026-12-16T11:20:00+08:00',
          traces: [
            {
              id: '101',
              traceTime: '2026-12-16T11:20:00+08:00',
              context: '快件已由前台代收签收',
              state: '签收',
              areaName: '上海市静安区',
            },
            {
              id: '100',
              traceTime: '2026-12-16T08:40:00+08:00',
              context: '顺丰冷链已揽收快件',
              state: '揽收',
              areaName: '上海市青浦区',
            },
          ],
        }
      }
      return {
        shipmentId: '7002',
        shopOrderId,
        shipmentType: 'DELIVERY',
        packageSeq: 2,
        companyCode: 'JD',
        companyName: '京东快递',
        waybillNo: 'JD0094827165320',
        trackSubscribed: true,
        trackState: refresh ? '6' : '5',
        trackBasicState: refresh ? '6' : '5',
        trackStateName: refresh ? '退回' : '派件中',
        abnormal: refresh,
        lastTrackAt: refresh ? '2026-12-16T15:00:00+08:00' : '2026-12-16T10:12:00+08:00',
        signedAt: null,
        traces: refresh
          ? [
              {
                id: '202',
                traceTime: '2026-12-16T15:00:00+08:00',
                context: '多次派送未果，快件正在退回寄件人',
                state: '退回',
                areaName: '上海市静安区',
              },
            ]
          : [
              {
                id: '201',
                traceTime: '2026-12-16T10:12:00+08:00',
                context: '快递员正在派件，请保持电话畅通',
                state: '派件',
                areaName: '上海市静安区',
              },
            ],
      }
    })

    await vi.waitFor(() => expect(view.host.textContent).toContain('顺丰冷链'), { interval: 5 })

    // 展开包裹 1 轨迹
    const toggle1 = view.host.querySelector('[data-testid="toggle-trace-7001"]') as HTMLButtonElement
    toggle1.click()
    await vi.waitFor(
      () => expect(view.host.querySelector('[data-testid="trace-panel-7001"]')?.textContent).toContain('快件已由前台代收签收'),
      { interval: 5 },
    )
    expect(calls).toEqual([{ shipmentId: '7001', refresh: false }])

    // 独立展开包裹 2 轨迹并刷新为异常退回态
    const toggle2 = view.host.querySelector('[data-testid="toggle-trace-7002"]') as HTMLButtonElement
    toggle2.click()
    await vi.waitFor(
      () => expect(view.host.querySelector('[data-testid="trace-panel-7002"]')?.textContent).toContain('快递员正在派件'),
      { interval: 5 },
    )

    const refresh2 = view.host.querySelector('[data-testid="refresh-trace-7002"]') as HTMLButtonElement
    refresh2.click()
    await vi.waitFor(
      () => expect(view.host.querySelector('[data-testid="trace-panel-7002"]')?.textContent).toContain('快件正在退回寄件人'),
      { interval: 5 },
    )
    expect(calls).toEqual([
      { shipmentId: '7001', refresh: false },
      { shipmentId: '7002', refresh: false },
      { shipmentId: '7002', refresh: true },
    ])
    expect(view.host.querySelector('[data-testid="pkg-abnormal-strip"]')?.textContent).toContain('物流异常（退回）')
  })

  it.each(['PAID', 'SHIPPED', 'RECEIVED', 'COMPLETED'] as const)(
    '已支付未取消/未关闭订单（%s）展示申请售后入口并跳转 09a 页面',
    async (status) => {
      const view = await mountDetail(makeExpressDetail({ status }))
      await vi.waitFor(() => {
        expect(view.host.querySelector('[data-testid="apply-after-sale-btn"]')).not.toBeNull()
      }, { interval: 5 })

      const applyBtn = view.host.querySelector('[data-testid="apply-after-sale-btn"]') as HTMLButtonElement
      applyBtn.click()
      await vi.waitFor(() => {
        expect(view.router.currentRoute.value.fullPath).toBe(
          `/s/${shopCode}/after-sales/apply?shopOrderId=${shopOrderId}`,
        )
      }, { interval: 5 })
    },
  )

  it.each(['CREATED', 'CANCELED', 'CLOSED'] as const)(
    '未支付、已取消或已关闭订单（%s）隐藏申请售后入口',
    async (status) => {
      const view = await mountDetail(makeExpressDetail({ status }))
      await vi.waitFor(() => {
        expect(view.host.textContent).toContain('202612161400001001')
      }, { interval: 5 })
      expect(view.host.querySelector('[data-testid="apply-after-sale-btn"]')).toBeNull()
    },
  )
})
