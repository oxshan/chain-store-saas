import { createSSRApp, defineComponent, h, reactive, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { components } from '@/types/afterSale'
import AfterSaleApproveDialog from './AfterSaleApproveDialog.vue'
import AfterSaleList from './AfterSaleList.vue'

type Detail = components['schemas']['Detail']

function makeDetail(overrides: Partial<Detail> = {}): Detail {
  return {
    summary: {
      id: '101',
      afterSaleNo: 'AS202612190001',
      shopOrderId: '201',
      orderNo: 'JZ202612190001',
      locationId: '11',
      locationName: '静安寺烘焙坊',
      type: 'RETURN_REFUND',
      status: 'PENDING_REVIEW',
      refundAmount: 6217,
      refundPoints: 62,
      createdAt: '2026-12-19T01:00:00+08:00',
    },
    reason: '外盒挤压',
    description: null,
    rejectReason: null,
    refundFreightAmount: 0,
    items: [],
    reviewedAt: null,
    shippedAt: null,
    refundedAt: null,
    allowedActions: ['APPROVE', 'REJECT'],
    returnShipment: null,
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
  const detail = makeDetail()
  return {
    accessible: ref(true),
    filters: reactive({ afterSaleNo: '', orderNo: '' }),
    status: ref(''),
    pageNo: ref(1),
    pageSize: ref(20),
    rows: ref([detail.summary]),
    total: ref(1),
    pending: ref(1),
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
    action: ref<'REJECT' | 'REJECT_RECEIPT' | null>('REJECT'),
    reason: ref(''),
    validReason: ref(false),
    confirming: ref(false),
    submitting: ref(false),
    submit: vi.fn(),
    rejectError: ref(''),
    notice: ref(''),
    noticeFailed: ref(false),
    canApprove: ref(true),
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
    canConfirmReceipt: ref(false),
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
    props: { modelValue: Boolean, title: String },
    render() {
      if (!this.modelValue) return null
      return h('div', { class: 'el-dialog', role: 'dialog', 'aria-label': this.title }, [
        h('header', this.title),
        h('div', { class: 'el-dialog__body' }, this.$slots.default?.()),
        h('footer', { class: 'el-dialog__footer' }, this.$slots.footer?.()),
      ])
    },
  }),
  ElEmpty: defineComponent({
    props: { description: String },
    render() { return h('div', { class: 'el-empty' }, this.description) },
  }),
  ElInput: defineComponent({
    props: { modelValue: String, disabled: Boolean, placeholder: String, id: String },
    render() {
      return h('textarea', {
        id: this.id,
        value: this.modelValue,
        disabled: this.disabled,
        placeholder: this.placeholder,
      }, this.modelValue)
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

describe('AfterSaleApproveDialog component', () => {
  it('renders nothing when closed and displays afterSaleNo, counter and hints when open', async () => {
    const closedApp = createSSRApp(AfterSaleApproveDialog, {
      modelValue: false,
      afterSaleNo: 'AS202612190001',
      returnAddress: '',
      trimmedLength: 0,
      validationError: '',
      submitting: false,
      submitError: '',
    })
    registerStubs(closedApp)
    expect(await renderToString(closedApp)).not.toContain('确认同意退货')

    const openApp = createSSRApp(AfterSaleApproveDialog, {
      modelValue: true,
      afterSaleNo: 'AS202612190001',
      returnAddress: '上海市静安区愚园路188号',
      trimmedLength: 12,
      validationError: '',
      submitting: false,
      submitError: '',
    })
    registerStubs(openApp)
    const html = await renderToString(openApp)
    expect(html).toContain('同意退货')
    expect(html).toContain('AS202612190001')
    expect(html).toContain('上海市静安区愚园路188号')
    expect(html).toContain('12 / 255')
    expect(html).toContain('确认同意退货')
  })

  it('displays validation error, over-limit counter, backend error while preserving input, and disables actions while submitting', async () => {
    const invalidApp = createSSRApp(AfterSaleApproveDialog, {
      modelValue: true,
      afterSaleNo: 'AS202612190001',
      returnAddress: '址'.repeat(256),
      trimmedLength: 256,
      validationError: '退货地址不能超过 255 个字符',
      submitting: false,
      submitError: '订单状态已变更，请刷新后重试',
    })
    registerStubs(invalidApp)
    const invalidHtml = await renderToString(invalidApp)
    expect(invalidHtml).toContain('退货地址不能超过 255 个字符')
    expect(invalidHtml).toContain('class="char-count over"')
    expect(invalidHtml).toContain('256 / 255')
    expect(invalidHtml).toContain('订单状态已变更，请刷新后重试')
    expect(invalidHtml).toContain('址'.repeat(256))

    const submittingApp = createSSRApp(AfterSaleApproveDialog, {
      modelValue: true,
      afterSaleNo: 'AS202612190001',
      returnAddress: '上海市静安区愚园路188号',
      trimmedLength: 12,
      validationError: '',
      submitting: true,
      submitError: '',
    })
    registerStubs(submittingApp)
    const submittingHtml = await renderToString(submittingApp)
    expect(submittingHtml).toContain('data-loading="true"')
    expect(submittingHtml).toContain('disabled')
  })
})

describe('AfterSaleList approve UI integration', () => {
  beforeEach(() => {
    mockState.current = null
  })

  async function renderList(overrides: Record<string, unknown> = {}) {
    mockState.current = createMockSalesState(overrides)
    const app = createSSRApp(AfterSaleList)
    registerStubs(app)
    return renderToString(app)
  }

  it('shows 同意退货 entry when canApprove is true and renders dialog when opened', async () => {
    const closedHtml = await renderList({ canApprove: ref(true), approveDialogOpen: ref(false) })
    expect(closedHtml).toContain('审核同意退货')
    expect(closedHtml).toContain('同意退货')
    expect(closedHtml).not.toContain('确认同意退货')

    const openHtml = await renderList({
      canApprove: ref(true),
      approveDialogOpen: ref(true),
      returnAddress: ref('上海市静安区愚园路188号 静安寺烘焙坊'),
      trimmedReturnAddress: ref('上海市静安区愚园路188号 静安寺烘焙坊'),
    })
    expect(openHtml).toContain('role="dialog"')
    expect(openHtml).toContain('AS202612190001')
    expect(openHtml).toContain('确认同意退货')
    expect(openHtml).toContain('20 / 255')
  })

  it('hides 同意退货 and 拒绝申请 after approval transitions detail to PENDING_RETURN', async () => {
    const approvedDetail = makeDetail({
      summary: { ...makeDetail().summary, status: 'PENDING_RETURN' },
      allowedActions: ['RETURN_SHIPMENT'],
    })
    const html = await renderList({
      detail: ref(approvedDetail),
      canApprove: ref(false),
      action: ref(null),
      notice: ref('已同意退货，等待顾客寄回商品'),
      noticeFailed: ref(false),
    })
    expect(html).not.toContain('审核同意退货')
    expect(html).not.toContain('拒绝申请')
    expect(html).toContain('待顾客寄回')
    expect(html).toContain('已同意退货，等待顾客寄回商品')
  })
})
