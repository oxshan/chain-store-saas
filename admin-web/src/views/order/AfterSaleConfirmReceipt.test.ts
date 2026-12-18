import { createSSRApp, defineComponent, h, reactive, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { components } from '@/types/afterSale'
import AfterSaleConfirmReceiptDialog from './AfterSaleConfirmReceiptDialog.vue'
import AfterSaleList from './AfterSaleList.vue'

type Detail = components['schemas']['Detail']

function makePendingReceiveDetail(overrides: Partial<Detail> = {}): Detail {
  return {
    summary: {
      id: '101',
      afterSaleNo: 'AS202612190008',
      shopOrderId: '201',
      orderNo: 'JZ202612190008',
      locationId: '11',
      locationName: '静安寺烘焙坊',
      type: 'RETURN_REFUND',
      status: 'PENDING_RECEIVE',
      refundAmount: 12850,
      refundPoints: 128,
      createdAt: '2026-12-19T01:00:00+08:00',
    },
    reason: '商品外盒破损',
    description: null,
    rejectReason: null,
    refundFreightAmount: 800,
    items: [
      {
        itemOrderId: '301',
        title: '招牌可颂礼盒',
        specText: '6枚装',
        quantity: 1,
        orderItemPayAmount: 12050,
        refundAmount: 12050,
        refundPoints: 128,
      },
    ],
    reviewedAt: '2026-12-19T02:00:00+08:00',
    shippedAt: '2026-12-19T03:00:00+08:00',
    refundedAt: null,
    allowedActions: ['CONFIRM_RECEIPT', 'REJECT_RECEIPT'],
    returnShipment: {
      companyName: '顺丰速运',
      waybillNo: 'SF1234567890',
      trackStateName: '已签收',
      trackState: '3',
      signedAt: '2026-12-19T06:00:00+08:00',
      abnormal: false,
      traces: [],
    },
    ...overrides,
  }
}

const mockState = vi.hoisted(() => ({ current: null as Record<string, unknown> | null }))

vi.mock('@/api', () => import('@/api/http'))
vi.mock('@/api/merchantAuth', () => ({ merchantAuthApi: {} }))
vi.mock('@/composables/useAfterSales', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/composables/useAfterSales')>()
  return {
    ...actual,
    useAfterSales: () => mockState.current,
  }
})

function createMockSalesState(overrides: Record<string, unknown> = {}) {
  const detail = makePendingReceiveDetail()
  return {
    accessible: ref(true),
    filters: reactive({ afterSaleNo: '', orderNo: '' }),
    status: ref(''),
    pageNo: ref(1),
    pageSize: ref(20),
    rows: ref([detail.summary]),
    total: ref(1),
    pending: ref(0),
    countFailed: ref(false),
    loading: ref(false),
    error: ref(''),
    selected: ref(detail.summary.id),
    detail: ref<Detail | null>(detail),
    detailError: ref(''),
    select: vi.fn(),
    load: vi.fn(),
    search: vi.fn(),
    reset: vi.fn(),
    action: ref<'REJECT' | 'REJECT_RECEIPT' | null>('REJECT_RECEIPT'),
    reason: ref(''),
    validReason: ref(false),
    confirming: ref(false),
    submitting: ref(false),
    submit: vi.fn(),
    rejectError: ref(''),
    notice: ref(''),
    noticeFailed: ref(false),
    canApprove: ref(false),
    approveDialogOpen: ref(false),
    returnAddress: ref(''),
    trimmedReturnAddress: ref(''),
    validReturnAddress: ref(false),
    approveTouched: ref(false),
    approveValidationError: ref(''),
    approveSubmitting: ref(false),
    approveError: ref(''),
    openApproveDialog: vi.fn(),
    closeApproveDialog: vi.fn(),
    submitApprove: vi.fn(),
    canConfirmReceipt: ref(true),
    confirmReceiptDialogOpen: ref(false),
    confirmReceiptSubmitting: ref(false),
    confirmReceiptError: ref(''),
    openConfirmReceiptDialog: vi.fn(),
    closeConfirmReceiptDialog: vi.fn(),
    submitConfirmReceipt: vi.fn(),
    ...overrides,
  }
}

const elementStubs = {
  ElAlert: defineComponent({
    props: { title: String, type: String },
    render() {
      return h('div', { class: `el-alert el-alert--${this.type ?? 'info'}`, role: 'alert' }, [this.title, this.$slots.default?.()])
    },
  }),
  ElButton: defineComponent({
    props: { type: String, disabled: Boolean, loading: Boolean },
    render() {
      return h(
        'button',
        {
          'data-type': this.type,
          'data-loading': this.loading ? 'true' : 'false',
          disabled: this.disabled || this.loading,
        },
        this.$slots.default?.(),
      )
    },
  }),
  ElCard: defineComponent({ render() { return h('section', { class: 'el-card' }, this.$slots.default?.()) } }),
  ElDialog: defineComponent({
    props: {
      modelValue: Boolean,
      title: String,
      closeOnPressEscape: Boolean,
      showClose: Boolean,
    },
    render() {
      if (!this.modelValue) return null
      return h(
        'div',
        {
          class: 'el-dialog',
          role: 'dialog',
          'aria-label': this.title,
          'data-show-close': String(this.showClose),
          'data-close-on-press-escape': String(this.closeOnPressEscape),
        },
        [
          h('header', this.title),
          h('div', { class: 'el-dialog__body' }, this.$slots.default?.()),
          h('footer', { class: 'el-dialog__footer' }, this.$slots.footer?.()),
        ],
      )
    },
  }),
  ElEmpty: defineComponent({
    props: { description: String },
    render() { return h('div', { class: 'el-empty' }, this.description) },
  }),
  ElInput: defineComponent({
    props: { modelValue: String, disabled: Boolean, placeholder: String },
    render() {
      return h('textarea', { value: this.modelValue, disabled: this.disabled, placeholder: this.placeholder }, this.modelValue)
    },
  }),
  ElPagination: defineComponent({ render() { return h('div', { class: 'el-pagination' }) } }),
  ElSkeleton: defineComponent({ render() { return h('div', { class: 'el-skeleton' }) } }),
  ElTabPane: defineComponent({
    props: { label: String },
    render() { return h('div', { class: 'el-tab-pane' }, this.label) },
  }),
  ElTable: defineComponent({ render() { return h('div', { class: 'el-table' }, this.$slots.default?.()) } }),
  ElTableColumn: defineComponent({ render() { return h('div', { class: 'el-table-column' }) } }),
  ElTabs: defineComponent({ render() { return h('div', { class: 'el-tabs' }, this.$slots.default?.()) } }),
  ElTag: defineComponent({ render() { return h('span', { class: 'el-tag' }, this.$slots.default?.()) } }),
  ElTimeline: defineComponent({ render() { return h('ul', { class: 'el-timeline' }, this.$slots.default?.()) } }),
  ElTimelineItem: defineComponent({ render() { return h('li', this.$slots.default?.()) } }),
}

function registerStubs(app: ReturnType<typeof createSSRApp>) {
  for (const [name, comp] of Object.entries(elementStubs)) {
    app.component(name, comp)
  }
  app.directive('loading', {})
}

describe('AfterSaleConfirmReceiptDialog component', () => {
  it('renders nothing when closed and shows afterSaleNo, orderNo, amounts, points, shipment and warning when open', async () => {
    const detail = makePendingReceiveDetail()
    const closedApp = createSSRApp(AfterSaleConfirmReceiptDialog, {
      modelValue: false,
      detail,
      submitting: false,
      submitError: '',
    })
    registerStubs(closedApp)
    expect(await renderToString(closedApp)).not.toContain('确认收货后将立即发起退款')

    const openApp = createSSRApp(AfterSaleConfirmReceiptDialog, {
      modelValue: true,
      detail,
      submitting: false,
      submitError: '',
    })
    registerStubs(openApp)
    const html = await renderToString(openApp)
    expect(html).toContain('确认收货并退款')
    expect(html).toContain('确认收货后将立即发起退款，操作不可撤销')
    expect(html).toContain('AS202612190008')
    expect(html).toContain('JZ202612190008')
    expect(html).toContain('¥128.50')
    expect(html).toContain('含运费 ¥8.00')
    expect(html).toContain('128 积分')
    expect(html).toContain('顺丰速运 SF1234567890')
  })

  it('omits shipment row when returnShipment is null and shows error / submitting lock states', async () => {
    const detailWithoutShipment = makePendingReceiveDetail({ returnShipment: null })
    const errorApp = createSSRApp(AfterSaleConfirmReceiptDialog, {
      modelValue: true,
      detail: detailWithoutShipment,
      submitting: false,
      submitError: '服务暂时不可用，请重试',
    })
    registerStubs(errorApp)
    const errorHtml = await renderToString(errorApp)
    expect(errorHtml).not.toContain('寄回物流')
    expect(errorHtml).toContain('服务暂时不可用，请重试')

    const submittingApp = createSSRApp(AfterSaleConfirmReceiptDialog, {
      modelValue: true,
      detail: detailWithoutShipment,
      submitting: true,
      submitError: '',
    })
    registerStubs(submittingApp)
    const submittingHtml = await renderToString(submittingApp)
    expect(submittingHtml).toContain('data-loading="true"')
    expect(submittingHtml).toContain('data-show-close="false"')
    expect(submittingHtml).toContain('data-close-on-press-escape="false"')
    expect(submittingHtml).toContain('disabled')
  })
})

describe('AfterSaleList confirm receipt UI integration', () => {
  beforeEach(() => {
    mockState.current = null
  })

  async function renderList(overrides: Record<string, unknown> = {}) {
    mockState.current = createMockSalesState(overrides)
    const app = createSSRApp(AfterSaleList)
    registerStubs(app)
    return renderToString(app)
  }

  it('shows 确认收货并退款 above 拒收退货 when canConfirmReceipt is true and opens dialog when active', async () => {
    const closedHtml = await renderList({ canConfirmReceipt: ref(true), confirmReceiptDialogOpen: ref(false) })
    expect(closedHtml).toContain('确认收到退货并退款')
    expect(closedHtml).toContain('确认收货并退款')
    expect(closedHtml).toContain('拒收退货')
    expect(closedHtml.indexOf('确认收到退货并退款')).toBeLessThan(closedHtml.indexOf('拒收退货'))
    expect(closedHtml).not.toContain('role="dialog"')

    const openHtml = await renderList({
      canConfirmReceipt: ref(true),
      confirmReceiptDialogOpen: ref(true),
    })
    expect(openHtml).toContain('role="dialog"')
    expect(openHtml).toContain('确认收货后将立即发起退款，操作不可撤销')
    expect(openHtml).toContain('AS202612190008')
    expect(openHtml).toContain('¥128.50')
  })

  it('hides both confirm receipt and reject receipt sections after transitioning to REFUNDED', async () => {
    const refundedDetail = makePendingReceiveDetail({
      summary: { ...makePendingReceiveDetail().summary, status: 'REFUNDED' },
      allowedActions: [],
    })
    const html = await renderList({
      detail: ref(refundedDetail),
      canConfirmReceipt: ref(false),
      action: ref(null),
      notice: ref('已确认收货并触发退款'),
      noticeFailed: ref(false),
    })
    expect(html).not.toContain('确认收到退货并退款')
    expect(html).not.toContain('拒收退货')
    expect(html).toContain('已退款')
    expect(html).toContain('已确认收货并触发退款')
  })
})
