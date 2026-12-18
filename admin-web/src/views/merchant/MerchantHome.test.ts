import { createPinia, setActivePinia } from 'pinia'
import { createSSRApp, defineComponent, h, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { DashboardOverview } from '@/api/dashboard'
import type { PendingCardItem } from '@/composables/useMerchantDashboard'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { MeContext } from '@/types/merchantAuth'
import type { ShopSetupProgress } from '@/types/shopSetup'
import MerchantHome from './MerchantHome.vue'
import { SHOP_SETUP_DEFERRED_KEY } from './shopSetup/shopSetup'

const routerMock = vi.hoisted(() => ({ push: vi.fn(), replace: vi.fn() }))
const shopSetupApiMock = vi.hoisted(() => ({ progress: vi.fn() }))
const dashboardMock = vi.hoisted(() => ({ current: null as Record<string, unknown> | null }))

vi.mock('vue-router', () => ({
  useRouter: () => routerMock,
}))
vi.mock('@/api', () => import('@/api/http'))
vi.mock('@/api/dashboard', () => ({ dashboardApi: { overview: vi.fn() } }))
vi.mock('@/api/shopSetup', () => ({ shopSetupApi: shopSetupApiMock }))
vi.mock('@/api/merchantAuth', () => ({ merchantAuthApi: {} }))
vi.mock('@/composables/useMerchantDashboard', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/composables/useMerchantDashboard')>()
  return {
    ...actual,
    useMerchantDashboard: () => dashboardMock.current,
  }
})

interface HomeExposed {
  setupProgress: { value: ShopSetupProgress | null }
  loadSetupProgress: () => Promise<void>
  continueSetup: () => void
  openPendingCard: (card: PendingCardItem) => void
  selectLocation: (id: string) => void
  refresh: () => Promise<void>
}

function makeContext(overrides: Partial<MeContext> = {}): MeContext {
  return {
    merchant: {
      id: '1001',
      shopCode: 'JZDG01',
      name: '橘子蛋糕',
      businessMode: 'CHAIN',
      inventoryMode: 'PER_STORE',
      status: 'ACTIVE',
      planExpireAt: null,
      planExpired: false,
    },
    staff: { id: '2001', name: '陈晓橙', phone: '13800138000', role: 'OWNER' },
    passwordSet: true,
    allLocations: true,
    stores: [
      { id: '11', code: 'S01', name: '静安寺烘焙坊', type: 'STORE', status: 'ACTIVE' },
      { id: '12', code: 'S02', name: '新天地手作店', type: 'STORE', status: 'ACTIVE' },
    ],
    permissions: ['dashboard:view', 'order:view', 'after-sale:view', 'inventory:view', 'shop-settings:edit'],
    ...overrides,
  }
}

function makeOverview(overrides: Partial<DashboardOverview> = {}): DashboardOverview {
  return {
    pending: {
      pendingShipmentCount: 14,
      pendingPickupCount: 23,
      overduePickupCount: 3,
      pendingAfterSaleCount: 2,
      stockWarningCount: 4,
    },
    today: {
      paidAmount: 1864200,
      orderCount: 86,
      avgOrderAmount: 21676,
      newMemberCount: 29,
    },
    storeOrders: [
      { locationId: '11', locationName: '静安寺烘焙坊', orderCount: 39, paidAmount: 872000 },
      { locationId: '12', locationName: '新天地手作店', orderCount: 29, paidAmount: 648200 },
    ],
    ...overrides,
  }
}

function makePendingCards(options: {
  locationId?: string
  overdueCount?: number
  allowOrder?: boolean
  allowAfterSale?: boolean
  allowInventory?: boolean
} = {}): PendingCardItem[] {
  const loc: Record<string, string> = options.locationId ? { locationId: options.locationId } : {}
  const overdue = options.overdueCount ?? 3
  return [
    {
      key: 'shipment',
      label: '待发货',
      actionLabel: '去发货',
      count: 14,
      overdueCount: 0,
      danger: false,
      hint: '快递配送待发货订单',
      permission: 'order:view',
      allowed: options.allowOrder ?? true,
      disabledReason: '暂无订单查看权限',
      to: { name: 'merchant-orders', query: { fulfillmentType: 'EXPRESS', status: 'PAID', ...loc } },
    },
    {
      key: 'pickup',
      label: '待自提',
      actionLabel: '去查看',
      count: 23,
      overdueCount: overdue,
      danger: overdue > 0,
      hint: overdue > 0 ? `含 ${overdue} 单超期未取` : '到店自提待核销订单',
      permission: 'order:view',
      allowed: options.allowOrder ?? true,
      disabledReason: '暂无订单查看权限',
      to: { name: 'merchant-orders', query: { fulfillmentType: 'PICKUP', status: 'PAID', ...loc } },
    },
    {
      key: 'afterSale',
      label: '售后待审核',
      actionLabel: '去审核',
      count: 2,
      overdueCount: 0,
      danger: false,
      hint: '待商户审核售后申请',
      permission: 'after-sale:view',
      allowed: options.allowAfterSale ?? true,
      disabledReason: '暂无售后查看权限',
      to: { name: 'merchant-after-sales', query: { status: 'PENDING_REVIEW', ...loc } },
    },
    {
      key: 'stockWarning',
      label: '库存预警',
      actionLabel: '去补货',
      count: 4,
      overdueCount: 0,
      danger: true,
      hint: '低于或等于预警阈值 SKU',
      permission: 'inventory:view',
      allowed: options.allowInventory ?? true,
      disabledReason: '暂无库存查看权限',
      to: { name: 'merchant-inventory', query: { lowStockOnly: 'true', ...loc } },
    },
  ]
}

function makeSetupProgress(completed: boolean): ShopSetupProgress {
  return {
    merchantId: '1001',
    shopCode: 'JZDG01',
    shopName: '橘子蛋糕',
    logoKey: null,
    logoUrl: null,
    storageEnabled: false,
    businessMode: 'CHAIN',
    inventoryMode: 'PER_STORE',
    inventoryModeLocked: false,
    expressEnabled: true,
    pickupEnabled: true,
    activeStoreCount: 1,
    hasHqWarehouse: false,
    primaryStore: null,
    freightTemplateCount: 0,
    completed,
    completedStepCount: completed ? 5 : 2,
    totalStepCount: 5,
    currentStep: 'STORE',
    steps: [
      { code: 'BUSINESS_INFO', title: '经营信息', description: '', applicable: true, required: true, completed: true, summary: '橘子蛋糕' },
      { code: 'INVENTORY_MODE', title: '库存模式', description: '', applicable: true, required: true, completed: true, summary: '独立库存' },
      { code: 'FULFILLMENT', title: '履约方式', description: '', applicable: true, required: true, completed, summary: '' },
      { code: 'STORE', title: '门店设置', description: '', applicable: true, required: true, completed, summary: '' },
      { code: 'FREIGHT_TEMPLATE', title: '运费模板', description: '', applicable: true, required: true, completed, summary: '' },
    ],
  }
}

function createDashboardState(overrides: Record<string, unknown> = {}) {
  const overview = makeOverview()
  return {
    canViewDashboard: ref(true),
    allLocations: ref(true),
    stores: ref(makeContext().stores),
    canSwitchStore: ref(true),
    selectedLocationId: ref(''),
    activeScopeLabel: ref('全部门店（2 家）'),
    overview: ref<DashboardOverview | null>(overview),
    loading: ref(false),
    error: ref(''),
    lastUpdatedAt: ref('2026-12-19 02:30:00'),
    pendingCards: ref(makePendingCards()),
    todayMetrics: ref({
      paidAmountText: '¥18,642.00',
      orderCount: 86,
      avgOrderAmountText: '¥216.76',
      newMemberCount: 29,
    }),
    storeOrders: ref(overview.storeOrders),
    refresh: vi.fn(),
    selectLocation: vi.fn(),
    ...overrides,
  }
}

const elementStubs = {
  ElAlert: defineComponent({
    props: { title: String, type: String },
    render() {
      return h('div', { class: `el-alert el-alert--${this.type ?? 'info'}`, role: 'alert' }, [
        this.title,
        this.$slots.default?.(),
      ])
    },
  }),
  ElButton: defineComponent({
    props: { type: String, loading: Boolean, disabled: Boolean },
    render() {
      return h('button', { 'data-type': this.type, 'data-loading': String(this.loading), disabled: this.disabled }, this.$slots.default?.())
    },
  }),
  ElCard: defineComponent({
    render() {
      return h('section', { class: 'el-card' }, [
        this.$slots.header ? h('header', this.$slots.header()) : null,
        this.$slots.default?.(),
      ])
    },
  }),
  ElEmpty: defineComponent({
    props: { description: String },
    render() {
      return h('div', { class: 'el-empty' }, this.description)
    },
  }),
  ElOption: defineComponent({
    props: { value: String, label: String },
    render() {
      return h('option', { value: this.value }, this.label)
    },
  }),
  ElSelect: defineComponent({
    props: { modelValue: String },
    render() {
      return h('select', { class: 'el-select', value: this.modelValue }, this.$slots.default?.())
    },
  }),
  ElSkeleton: defineComponent({
    render() {
      return h('div', { class: 'el-skeleton' }, 'loading')
    },
  }),
  ElTable: defineComponent({
    props: { data: { type: Array, default: () => [] } },
    render() {
      return h('div', { class: 'el-table', 'data-rows': String(this.data.length) }, [
        this.$slots.default?.(),
        ...(this.data as Record<string, unknown>[]).map((row, idx) =>
          h('div', { class: 'el-table-row', key: idx }, JSON.stringify(row)),
        ),
      ])
    },
  }),
  ElTableColumn: defineComponent({
    props: { label: String, prop: String },
    render() {
      return h('span', { class: 'el-table-col' }, this.label)
    },
  }),
  ElTag: defineComponent({
    render() {
      return h('span', { class: 'el-tag' }, this.$slots.default?.())
    },
  }),
}

async function renderHome(
  ctx: MeContext,
  dashboardOverrides: Record<string, unknown> = {},
  initialSetupProgress?: ShopSetupProgress,
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const store = useMerchantContextStore()
  store.context = ctx
  dashboardMock.current = createDashboardState(dashboardOverrides)

  let exposed: HomeExposed | null = null
  const app = createSSRApp(MerchantHome)
  app.use(pinia)
  app.mixin({
    created() {
      const candidate = this.$?.exposed as Partial<HomeExposed> | null | undefined
      if (candidate && typeof candidate.openPendingCard === 'function') {
        exposed = candidate as HomeExposed
        if (initialSetupProgress) {
          exposed.setupProgress.value = initialSetupProgress
        }
      }
    },
  })
  for (const [name, comp] of Object.entries(elementStubs)) {
    app.component(name, comp)
  }

  const html = await renderToString(app)
  if (!exposed) {
    throw new Error('Failed to capture MerchantHome exposed instance')
  }
  return { html, exposed: exposed as HomeExposed }
}

describe('MerchantHome.vue', () => {
  beforeEach(() => {
    routerMock.push.mockReset()
    routerMock.replace.mockReset()
    shopSetupApiMock.progress.mockReset().mockResolvedValue(makeSetupProgress(true))
    dashboardMock.current = null
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('renders store selector, 4 pending cards with overdue highlight, KPIs, store orders, and auxiliary sections for multi-store owner', async () => {
    const { html } = await renderHome(makeContext())

    expect(html).toContain('data-testid="dashboard-store-select"')
    expect(html).toContain('全部门店（2 家）')
    expect(html).toContain('静安寺烘焙坊')
    expect(html).toContain('新天地手作店')

    expect(html).toContain('data-testid="pending-card-shipment"')
    expect(html).toContain('data-testid="pending-card-pickup"')
    expect(html).toContain('data-testid="pending-card-afterSale"')
    expect(html).toContain('data-testid="pending-card-stockWarning"')
    expect(html).toContain('data-testid="overdue-pickup-badge"')
    expect(html).toContain('含 3 单超期未取')

    expect(html).toContain('¥18,642.00')
    expect(html).toContain('86')
    expect(html).toContain('¥216.76')
    expect(html).toContain('29')

    expect(html).toContain('各门店今日订单数')
    expect(html).toContain('陈晓橙，你好')
    expect(html).toContain('我的权限')
  })

  it('hides store switcher and shows read-only scope for store manager', async () => {
    const managerCtx = makeContext({
      staff: { id: '2002', name: '林店长', phone: '13900139000', role: 'STORE_MANAGER' },
      allLocations: false,
      stores: [{ id: '11', code: 'S01', name: '静安寺烘焙坊', type: 'STORE', status: 'ACTIVE' }],
    })
    const { html } = await renderHome(managerCtx, {
      allLocations: ref(false),
      canSwitchStore: ref(false),
      selectedLocationId: ref('11'),
      activeScopeLabel: ref('静安寺烘焙坊'),
      storeOrders: ref([{ locationId: '11', locationName: '静安寺烘焙坊', orderCount: 12, paidAmount: 240000 }]),
    })

    expect(html).not.toContain('data-testid="dashboard-store-select"')
    expect(html).toContain('data-testid="scope-readonly"')
    expect(html).toContain('静安寺烘焙坊')
    expect(html).toContain('仅限本店')
  })

  it('navigates with filter params on allowed pending cards and blocks unauthorized cards', async () => {
    const cards = makePendingCards({
      locationId: '11',
      allowOrder: true,
      allowAfterSale: false,
      allowInventory: true,
    })
    const { html, exposed } = await renderHome(
      makeContext({ permissions: ['dashboard:view', 'order:view', 'inventory:view'] }),
      { pendingCards: ref(cards) },
    )

    expect(html).toContain('暂无售后查看权限')
    expect(html).toContain('无权限')
    expect(html).toMatch(/disabled[^>]*data-testid="pending-card-afterSale"|data-testid="pending-card-afterSale"[^>]*disabled/)

    exposed.openPendingCard(cards[0])
    expect(routerMock.push).toHaveBeenLastCalledWith({
      name: 'merchant-orders',
      query: { fulfillmentType: 'EXPRESS', status: 'PAID', locationId: '11' },
    })

    exposed.openPendingCard(cards[1])
    expect(routerMock.push).toHaveBeenLastCalledWith({
      name: 'merchant-orders',
      query: { fulfillmentType: 'PICKUP', status: 'PAID', locationId: '11' },
    })

    routerMock.push.mockClear()
    exposed.openPendingCard(cards[2])
    expect(routerMock.push).not.toHaveBeenCalled()

    exposed.openPendingCard(cards[3])
    expect(routerMock.push).toHaveBeenLastCalledWith({
      name: 'merchant-inventory',
      query: { lowStockOnly: 'true', locationId: '11' },
    })
  })

  it('displays ¥0.00 avg order amount for 0 orders, hides overdue badge when 0, and renders empty store orders', async () => {
    const { html } = await renderHome(makeContext(), {
      pendingCards: ref(makePendingCards({ overdueCount: 0 })),
      todayMetrics: ref({
        paidAmountText: '¥0.00',
        orderCount: 0,
        avgOrderAmountText: '¥0.00',
        newMemberCount: 0,
      }),
      storeOrders: ref([]),
    })

    expect(html).not.toContain('data-testid="overdue-pickup-badge"')
    expect(html).toContain('¥0.00')
    expect(html).toContain('data-testid="store-orders-empty"')
    expect(html).toContain('暂无门店今日订单数据')
  })

  it('renders error alert with retry action and triggers refresh', async () => {
    const refresh = vi.fn().mockResolvedValue(undefined)
    const { html, exposed } = await renderHome(makeContext(), {
      overview: ref(null),
      error: ref('网络异常，请稍后再试'),
      refresh,
    })

    expect(html).toContain('data-testid="dashboard-error"')
    expect(html).toContain('网络异常，请稍后再试')
    expect(html).toContain('重试')

    await exposed.refresh()
    expect(refresh).toHaveBeenCalledTimes(1)
  })

  it('shows no-permission alert when dashboard:view is missing', async () => {
    const { html } = await renderHome(makeContext({ permissions: ['order:view'] }), {
      canViewDashboard: ref(false),
      overview: ref(null),
    })

    expect(html).toContain('当前账号暂无经营概况查看权限')
    expect(html).not.toContain('data-testid="pending-section"')
  })

  it('preserves F18 shop setup auto-redirect when not deferred and renders progress banner when deferred', async () => {
    const incomplete = makeSetupProgress(false)
    shopSetupApiMock.progress.mockResolvedValue(incomplete)

    // Case 1: Not deferred -> loadSetupProgress auto-redirects to merchant-shop-setup
    vi.stubGlobal('sessionStorage', { getItem: vi.fn().mockReturnValue(null) })
    const first = await renderHome(makeContext())
    await first.exposed.loadSetupProgress()
    expect(routerMock.replace).toHaveBeenCalledWith({ name: 'merchant-shop-setup' })

    // Case 2: Deferred ('1') -> renders setup banner without auto-redirect, continueSetup navigates to wizard
    routerMock.replace.mockReset()
    vi.stubGlobal('sessionStorage', {
      getItem: vi.fn((key: string) => (key === SHOP_SETUP_DEFERRED_KEY ? '1' : null)),
    })
    const second = await renderHome(makeContext(), {}, incomplete)
    await second.exposed.loadSetupProgress()
    expect(routerMock.replace).not.toHaveBeenCalled()
    expect(second.html).toContain('data-testid="setup-banner"')
    expect(second.html).toContain('开店初始化进度 2 / 5')
    expect(second.html).toContain('履约方式、门店设置、运费模板')
    expect(second.html).toContain('继续设置')

    second.exposed.continueSetup()
    expect(routerMock.push).toHaveBeenCalledWith({ name: 'merchant-shop-setup' })
  })
})
