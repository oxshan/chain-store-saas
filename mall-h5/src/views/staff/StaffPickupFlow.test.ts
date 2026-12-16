// @vitest-environment jsdom
import { createPinia, setActivePinia } from 'pinia'
import { Button, Empty, Icon, Loading, showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { createApp, defineComponent, h, nextTick, type App, type Component } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { clearToken, getToken, setToken } from '@/api/session'
import { staffHttp } from '@/api/staffHttp'
import { clearStaffToken, getStaffToken, setCachedStaffContext, setStaffToken } from '@/api/staffSession'
import { useStaffPickupStore } from '@/stores/useStaffPickupStore'
import type { MeContext, PickupPreview, PickupRecord } from '@/types/staff'
import StaffLoginPage from './StaffLoginPage.vue'
import StaffPickupHomePage from './StaffPickupHomePage.vue'
import StaffPickupRecordsPage from './StaffPickupRecordsPage.vue'
import StaffPickupResultPage from './StaffPickupResultPage.vue'
import StaffPickupVerifyPage from './StaffPickupVerifyPage.vue'

vi.mock('@/router', async (importOriginal) => {
  const original = await importOriginal<typeof import('@/router')>()
  return {
    ...original,
    default: { currentRoute: { value: { name: 'staff-home', params: { shopCode: 'orange-cake' }, fullPath: '/staff/orange-cake' } }, replace: vi.fn() },
  }
})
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

const sampleContext: MeContext = {
  merchant: {
    id: '1001',
    shopCode,
    name: '橘子蛋糕',
    businessMode: 'MULTI_STORE',
    inventoryMode: 'STORE_ISOLATED',
    status: 'ACTIVE',
    planExpireAt: null,
    planExpired: false,
  },
  staff: { id: '301', name: '小周', phone: '136****9988', role: 'CLERK' },
  passwordSet: true,
  allLocations: false,
  stores: [{ id: '201', name: '静安寺烘焙坊', code: 'JAS01', type: 'STORE', status: 'ACTIVE' }],
  permissions: ['pickup:verify'],
}

const samplePreview: PickupPreview = {
  pickupCodeId: '5001',
  code: '849261053318',
  pickupCodeStatus: 'PENDING',
  shopOrderId: '9001',
  shopOrderNo: '202612161400001001',
  orderStatus: 'PAID',
  pickupLocationId: '201',
  pickupLocationName: '静安寺烘焙坊',
  pickupDate: '2026-12-16',
  pickupSlotStart: '10:00:00',
  pickupSlotEnd: '11:00:00',
  outsidePickupSlot: true,
  outsidePickupSlotTip: '提示：非预约时段（预约 2026-12-16 10:00–11:00），核对无误后仍可放行核销。',
  customerNickname: '林知夏',
  customerMaskedPhone: '138****8821',
  goodsAmount: 19800,
  promotionAmount: 1000,
  pointsAmount: 0,
  payAmount: 18800,
  buyerRemark: '生日牌写 Happy Birthday',
  verifiedAt: null,
  verifiedBy: null,
  items: [
    {
      itemOrderId: '701',
      productId: '501',
      skuId: '601',
      title: '柑橘伯爵鲜奶生日蛋糕',
      imageKey: null,
      specText: '6寸 · 海盐橘子鲜奶',
      quantity: 2,
      unitPrice: 9900,
      payAmount: 18800,
    },
  ],
}

const sampleRecords: PickupRecord[] = [
  {
    pickupCodeId: '5001',
    code: '849261053318',
    shopOrderId: '9001',
    shopOrderNo: '202612161400001001',
    pickupLocationId: '201',
    pickupLocationName: '静安寺烘焙坊',
    customerNickname: '林知夏',
    customerMaskedPhone: '138****8821',
    itemSummary: '柑橘伯爵鲜奶生日蛋糕(6寸) ×2',
    totalQuantity: 2,
    payAmount: 18800,
    verifiedAt: '2026-12-16T18:45:12+08:00',
    verifiedBy: '301',
  },
]

const VanNavBarStub = defineComponent({
  name: 'VanNavBar',
  props: {
    title: { type: String, default: '' },
    rightText: { type: String, default: '' },
    leftArrow: { type: Boolean, default: false },
  },
  emits: ['click-left'],
  setup(props) {
    return () => h('header', { class: 'van-nav-bar-stub' }, `${props.title} ${props.rightText}`)
  },
})

interface Mounted {
  host: HTMLDivElement
  router: ReturnType<typeof createRouter>
  unmount: () => void
}

const mountedApps: Mounted[] = []

async function mountStaffView(
  component: Component,
  props: Record<string, unknown>,
  initialPath: string,
  handler: (method: string, url: string, body?: unknown, headers?: Record<string, unknown>) => unknown,
): Promise<Mounted> {
  staffHttp().axios.defaults.adapter = async (config) => {
    const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
    const data = await handler(
      (config.method ?? 'get').toUpperCase(),
      config.url ?? '',
      body,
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
      { path: '/staff/:shopCode/login', name: 'staff-login', component: { template: '<div />' } },
      { path: '/staff/:shopCode', name: 'staff-home', component: { template: '<div />' } },
      { path: '/staff/:shopCode/verify/:code', name: 'staff-verify', component: { template: '<div />' } },
      { path: '/staff/:shopCode/result', name: 'staff-result', component: { template: '<div />' } },
      { path: '/staff/:shopCode/records', name: 'staff-records', component: { template: '<div />' } },
    ],
  })
  await router.push(initialPath)
  await router.isReady()

  const pinia = createPinia()
  setActivePinia(pinia)

  const host = document.createElement('div')
  document.body.appendChild(host)
  const app: App = createApp(component, props)
  app.use(pinia)
  app.use(router)
  app.use(Button).use(Empty).use(Icon).use(Loading)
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

beforeEach(() => {
  const store = new Map<string, string>()
  vi.stubGlobal('localStorage', {
    getItem: vi.fn((k: string) => store.get(k) ?? null),
    setItem: vi.fn((k: string, v: string) => store.set(k, v)),
    removeItem: vi.fn((k: string) => store.delete(k)),
  })
  clearToken()
  clearStaffToken()
  vi.mocked(showConfirmDialog).mockReset().mockResolvedValue('confirm')
  vi.mocked(showSuccessToast).mockReset()
  vi.mocked(showToast).mockReset()
})

afterEach(() => {
  while (mountedApps.length) mountedApps.pop()!.unmount()
  clearToken()
  clearStaffToken()
  vi.clearAllTimers()
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('店员移动核销 5 页全流程', () => {
  it('01 店员登录：支持多商户选择并仅写入店员 token，不影响顾客 token', async () => {
    setToken('customer-token-keep')

    const view = await mountStaffView(
      StaffLoginPage,
      { shopCode },
      `/staff/${shopCode}/login`,
      (method, url) => {
        if (method === 'POST' && url === '/auth/login') {
          return {
            ticket: 'tkt-001',
            passwordSet: true,
            merchants: [
              {
                merchantId: '1001',
                shopCode,
                name: '橘子蛋糕',
                role: 'CLERK',
                selectable: true,
                reason: null,
                planExpired: false,
              },
            ],
            session: null,
          }
        }
        if (method === 'POST' && url === '/auth/select-merchant') {
          return {
            token: 'staff-token-001',
            expiresAt: '2026-12-17T00:00:00+08:00',
            merchantId: '1001',
            role: 'CLERK',
            passwordSet: true,
          }
        }
        if (method === 'GET' && url === '/me/context') {
          return sampleContext
        }
        throw new Error(`Unexpected ${method} ${url}`)
      },
    )

    const phoneInput = view.host.querySelector('[data-testid="staff-phone-input"]') as HTMLInputElement
    const pwdInput = view.host.querySelector('[data-testid="staff-password-input"]') as HTMLInputElement
    phoneInput.value = '13622109988'
    phoneInput.dispatchEvent(new Event('input'))
    pwdInput.value = 'Pass123456'
    pwdInput.dispatchEvent(new Event('input'))
    await nextTick()

    view.host.querySelector('form')!.dispatchEvent(new Event('submit'))
    await vi.waitFor(() => expect(view.host.querySelector('[data-testid="merchant-select-card"]')).not.toBeNull(), {
      interval: 5,
    })

    const merchantBtn = view.host.querySelector('.merchant-item') as HTMLButtonElement
    merchantBtn.click()
    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('staff-home'), { interval: 5 })

    expect(getStaffToken()).toBe('staff-token-001')
    expect(getToken()).toBe('customer-token-keep')
  })

  it('02 核销首页：展示门店、今日核销数，支持 12 位输码查询与扫码载荷提取', async () => {
    setStaffToken('staff-token-001')
    const view = await mountStaffView(
      StaffPickupHomePage,
      { shopCode },
      `/staff/${shopCode}`,
      (method, url) => {
        if (method === 'GET' && url === '/me/context') return sampleContext
        if (method === 'GET' && url === '/pickups/records') {
          return { list: sampleRecords, pageNo: 1, pageSize: 3, total: 16 }
        }
        throw new Error(`Unexpected ${method} ${url}`)
      },
    )

    await vi.waitFor(() => expect(view.host.textContent).toContain('静安寺烘焙坊'), { interval: 5 })
    expect(view.host.querySelector('[data-testid="today-count"]')?.textContent).toBe('16')

    const codeInput = view.host.querySelector('[data-testid="manual-code-input"]') as HTMLInputElement
    codeInput.value = '849261053318'
    codeInput.dispatchEvent(new Event('input'))
    await nextTick()

    const queryBtn = view.host.querySelector('[data-testid="manual-query-btn"]') as HTMLButtonElement
    expect(queryBtn.disabled).toBe(false)
    queryBtn.click()

    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('staff-verify'), { interval: 5 })
    expect(view.router.currentRoute.value.params.code).toBe('849261053318')
  })

  it('03 核销确认：非预约时段展示弱提示横幅但仍允许确认核销（带 Idempotency-Key）', async () => {
    setStaffToken('staff-token-001')
    setCachedStaffContext(sampleContext)
    let capturedKey = ''

    const view = await mountStaffView(
      StaffPickupVerifyPage,
      { shopCode, code: '849261053318' },
      `/staff/${shopCode}/verify/849261053318`,
      (method, url, _body, headers) => {
        if (method === 'GET' && url === '/pickups/849261053318') {
          return samplePreview
        }
        if (method === 'POST' && url === '/pickups/verify') {
          capturedKey = String(headers?.['Idempotency-Key'] ?? '')
          return {
            shopOrderId: '9001',
            shopOrderNo: '202612161400001001',
            code: '849261053318',
            orderStatus: 'COMPLETED',
            pickupLocationId: '201',
            pickupLocationName: '静安寺烘焙坊',
            verifiedAt: '2026-12-16T18:45:12+08:00',
            verifiedBy: '301',
            outsidePickupSlot: true,
            outsidePickupSlotTip: samplePreview.outsidePickupSlotTip,
          }
        }
        throw new Error(`Unexpected ${method} ${url}`)
      },
    )

    await vi.waitFor(() => expect(view.host.querySelector('[data-testid="outside-slot-banner"]')).not.toBeNull(), {
      interval: 5,
    })
    expect(view.host.textContent).toContain('非预约时段')
    expect(view.host.textContent).toContain('柑橘伯爵鲜奶生日蛋糕')

    const confirmBtn = view.host.querySelector('[data-testid="confirm-verify-btn"]') as HTMLButtonElement
    expect(confirmBtn.disabled).toBe(false)
    confirmBtn.click()

    await vi.waitFor(() => expect(view.router.currentRoute.value.name).toBe('staff-result'), { interval: 5 })
    expect(view.router.currentRoute.value.query.status).toBe('success')
    expect(capturedKey.length).toBeGreaterThan(0)
  })

  it('04 核销结果：展示核销成功摘要并支持继续核销与查看今日记录', async () => {
    setStaffToken('staff-token-001')
    const view = await mountStaffView(
      StaffPickupResultPage,
      { shopCode },
      `/staff/${shopCode}/result?status=success`,
      () => null,
    )

    const store = useStaffPickupStore()
    store.setSuccess({
      result: {
        shopOrderId: '9001',
        shopOrderNo: '202612161400001001',
        code: '849261053318',
        orderStatus: 'COMPLETED',
        pickupLocationId: '201',
        pickupLocationName: '静安寺烘焙坊',
        verifiedAt: '2026-12-16T18:45:12+08:00',
        verifiedBy: '301',
        outsidePickupSlot: false,
        outsidePickupSlotTip: null,
      },
      totalQuantity: 2,
      operatorName: '小周',
    })
    await nextTick()

    expect(view.host.querySelector('[data-testid="verify-success-card"]')).not.toBeNull()
    expect(view.host.textContent).toContain('核销成功')
    expect(view.host.textContent).toContain('8492 6105 3318')
    expect(view.host.textContent).toContain('静安寺烘焙坊')
  })

  it('05 今日核销记录：分页展示当日记录并支持本地关键词筛选', async () => {
    setStaffToken('staff-token-001')
    setCachedStaffContext(sampleContext)

    const view = await mountStaffView(
      StaffPickupRecordsPage,
      { shopCode },
      `/staff/${shopCode}/records`,
      (method, url) => {
        if (method === 'GET' && url === '/pickups/records') {
          return { list: sampleRecords, pageNo: 1, pageSize: 20, total: 1 }
        }
        throw new Error(`Unexpected ${method} ${url}`)
      },
    )

    await vi.waitFor(() => expect(view.host.textContent).toContain('8492 6105 3318'), { interval: 5 })
    expect(view.host.textContent).toContain('柑橘伯爵鲜奶生日蛋糕')

    const searchInput = view.host.querySelector('[data-testid="records-search-input"]') as HTMLInputElement
    searchInput.value = '不存在的码'
    searchInput.dispatchEvent(new Event('input'))
    await nextTick()
    expect(view.host.textContent).toContain('未找到匹配的核销记录')
  })
})
