import type {
  MerchantOrderDetail,
  MerchantOrderListItem,
  MerchantOrderPageParams,
  OrderAddress,
  OrderFulfillmentType,
  OrderItemSummary,
  OrderShipmentCreateReq,
  OrderShipmentDetail,
  OrderStatus,
} from '@/types/order'

export type OrderListTabKey = 'ALL' | 'CREATED' | 'PAID_EXPRESS' | 'SHIPPED' | 'PAID_PICKUP' | 'COMPLETED' | 'CANCELED'

export interface OrderListTabDef {
  key: OrderListTabKey
  label: string
}

export const ORDER_LIST_TABS: OrderListTabDef[] = [
  { key: 'ALL', label: '全部' },
  { key: 'CREATED', label: '待付款' },
  { key: 'PAID_EXPRESS', label: '待发货' },
  { key: 'SHIPPED', label: '已发货' },
  { key: 'PAID_PICKUP', label: '待自提' },
  { key: 'COMPLETED', label: '已完成' },
  { key: 'CANCELED', label: '已关闭' },
]

export interface OrderFilterForm {
  orderNo: string
  buyerPhone: string
  fulfillmentType: OrderFulfillmentType | ''
  locationId: string
  createdRange: [string, string] | null
  pickupOverdue: boolean
}

export function createDefaultOrderFilters(): OrderFilterForm {
  return {
    orderNo: '',
    buyerPhone: '',
    fulfillmentType: '',
    locationId: '',
    createdRange: null,
    pickupOverdue: false,
  }
}

function firstQueryValue(raw: unknown): string {
  const value = Array.isArray(raw) ? raw[0] : raw
  return typeof value === 'string' ? value.trim() : ''
}

/** 从路由 query 初始化订单列表的 Tab 与筛选条件（如从概况首页待办卡片跳转）。 */
export function resolveOrderListInitialState(
  query: Record<string, unknown>,
  allowedStoreIds: string[],
): { tab: OrderListTabKey; filters: OrderFilterForm } {
  const filters = createDefaultOrderFilters()
  const status = firstQueryValue(query.status)
  const fulfillmentType = firstQueryValue(query.fulfillmentType)
  const locationId = firstQueryValue(query.locationId)
  const pickupOverdue = firstQueryValue(query.pickupOverdue)

  let tab: OrderListTabKey = 'ALL'
  if (status === 'PAID' && fulfillmentType === 'EXPRESS') {
    tab = 'PAID_EXPRESS'
    filters.fulfillmentType = 'EXPRESS'
  } else if (status === 'PAID' && fulfillmentType === 'PICKUP') {
    tab = 'PAID_PICKUP'
    filters.fulfillmentType = 'PICKUP'
  } else if (status === 'CREATED') {
    tab = 'CREATED'
  } else if (status === 'SHIPPED') {
    tab = 'SHIPPED'
  } else if (status === 'COMPLETED') {
    tab = 'COMPLETED'
  } else if (status === 'CANCELED') {
    tab = 'CANCELED'
  }

  if (!filters.fulfillmentType && (fulfillmentType === 'EXPRESS' || fulfillmentType === 'PICKUP')) {
    filters.fulfillmentType = fulfillmentType
  }
  if (pickupOverdue === 'true' || pickupOverdue === '1') {
    filters.pickupOverdue = true
  }
  if (locationId && (allowedStoreIds.length === 0 || allowedStoreIds.includes(locationId))) {
    filters.locationId = locationId
  }

  return { tab, filters }
}

export function validateBuyerPhoneFilter(phone: string): string {
  const trimmed = phone.trim()
  if (!trimmed) {
    return ''
  }
  if (!/^1\d{10}$/.test(trimmed)) {
    return '请输入 11 位完整手机号'
  }
  return ''
}

export function buildOrderListQuery(
  tab: OrderListTabKey,
  filters: OrderFilterForm,
  pageNo: number,
  pageSize: number,
  scopedStoreId: string | null,
): MerchantOrderPageParams {
  let status: OrderStatus | undefined
  let tabFulfillment: OrderFulfillmentType | undefined

  switch (tab) {
    case 'CREATED':
      status = 'CREATED'
      break
    case 'PAID_EXPRESS':
      status = 'PAID'
      tabFulfillment = 'EXPRESS'
      break
    case 'SHIPPED':
      status = 'SHIPPED'
      break
    case 'PAID_PICKUP':
      status = 'PAID'
      tabFulfillment = 'PICKUP'
      break
    case 'COMPLETED':
      status = 'COMPLETED'
      break
    case 'CANCELED':
      status = 'CANCELED'
      break
    case 'ALL':
    default:
      break
  }

  const effectiveFulfillment = tabFulfillment ?? (filters.fulfillmentType || undefined)
  const effectiveLocationId = filters.locationId || scopedStoreId || undefined

  return {
    pageNo,
    pageSize,
    status,
    fulfillmentType: effectiveFulfillment,
    locationId: effectiveLocationId,
    orderNo: filters.orderNo.trim() || undefined,
    buyerPhone: filters.buyerPhone.trim() || undefined,
    createdFrom: filters.createdRange?.[0] || undefined,
    createdTo: filters.createdRange?.[1] || undefined,
    pickupOverdue: filters.pickupOverdue ? true : undefined,
  }
}

export function formatYuan(fen: number | null | undefined): string {
  const value = typeof fen === 'number' && Number.isFinite(fen) ? fen : 0
  return `¥${(value / 100).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

export function formatPickupSlot(
  date: string | null | undefined,
  start: string | null | undefined,
  end: string | null | undefined,
): string {
  if (!date && !start && !end) {
    return '—'
  }
  const d = date ? date.slice(0, 10) : ''
  const s = start ? start.slice(0, 5) : ''
  const e = end ? end.slice(0, 5) : ''
  if (s && e) {
    return d ? `${d} ${s}-${e}` : `${s}-${e}`
  }
  return d || s || e || '—'
}

export function formatAddress(addr: OrderAddress | null | undefined): string {
  if (!addr) {
    return '—'
  }
  return [addr.province, addr.city, addr.district, addr.street, addr.detail].filter(Boolean).join(' ')
}

export const FULFILLMENT_LABEL: Record<OrderFulfillmentType, string> = {
  EXPRESS: '快递配送',
  PICKUP: '到店自提',
}

export function orderStatusLabel(status: OrderStatus, fulfillmentType: OrderFulfillmentType): string {
  switch (status) {
    case 'CREATED':
      return '待付款'
    case 'PAID':
      return fulfillmentType === 'PICKUP' ? '待自提' : '待发货'
    case 'SHIPPED':
      return '已发货'
    case 'RECEIVED':
      return '已收货'
    case 'COMPLETED':
      return '已完成'
    case 'CANCELED':
      return '已取消'
    case 'CLOSED':
      return '已关闭'
  }
}

export function orderStatusTagType(
  status: OrderStatus,
  fulfillmentType: OrderFulfillmentType,
): 'primary' | 'success' | 'warning' | 'info' | 'danger' {
  switch (status) {
    case 'CREATED':
      return 'info'
    case 'PAID':
      return fulfillmentType === 'PICKUP' ? 'primary' : 'warning'
    case 'SHIPPED':
      return 'primary'
    case 'RECEIVED':
    case 'COMPLETED':
      return 'success'
    case 'CANCELED':
    case 'CLOSED':
      return 'info'
  }
}

export function isPartialShipped(status: OrderStatus, statusEx: string | null | undefined): boolean {
  return status === 'PAID' && statusEx === 'PARTIAL_SHIPPED'
}

export function orderShipSummary(items: OrderItemSummary[]): {
  totalQty: number
  shippedQty: number
  remainingQty: number
} {
  let totalQty = 0
  let shippedQty = 0
  let remainingQty = 0
  for (const item of items) {
    totalQty += item.quantity
    shippedQty += item.shippedQty
    remainingQty += item.remainingShipQty
  }
  return { totalQty, shippedQty, remainingQty }
}

export function canShipOrder(order: Pick<MerchantOrderListItem, 'fulfillmentType' | 'status' | 'items'>): boolean {
  return order.fulfillmentType === 'EXPRESS' && order.status === 'PAID' && order.items.some((i) => i.remainingShipQty > 0)
}

export function summarizeOrderItems(items: OrderItemSummary[]): string {
  if (!items.length) {
    return '—'
  }
  return items
    .map((item) => {
      const spec = item.specText ? `（${item.specText}）` : ''
      return `${item.title}${spec} ×${item.quantity}`
    })
    .join(' + ')
}

const ABNORMAL_BASIC_STATES = new Set(['2', '4', '6'])
const ABNORMAL_TRACK_KEYWORD = /疑难|退回|退签|拒签|异常/

/** 将快递 100 高级状态码归并为大类（与后端 TrackStates.basicOf 保持一致）。 */
export function normalizeTrackBasicState(state: string | null | undefined): string | null {
  if (!state) {
    return null
  }
  const code = state.trim()
  if (code === '1001' || code === '1002' || code === '1003') return '0'
  if (code === '101' || code === '102' || code === '103') return '1'
  if (/^20[1-9]$|^210$/.test(code)) return '2'
  if (code === '301' || code === '302' || code === '303' || code === '304') return '3'
  if (code === '401' || code === '14') return '4'
  if (code === '501') return '5'
  return code
}

export function isAbnormalShipment(
  shipment: Pick<OrderShipmentDetail, 'trackState' | 'trackStateName'> & { abnormal?: boolean | null },
): boolean {
  if (shipment.abnormal === true) {
    return true
  }
  const basic = normalizeTrackBasicState(shipment.trackState)
  if (basic && ABNORMAL_BASIC_STATES.has(basic)) {
    return true
  }
  if (shipment.trackStateName && ABNORMAL_TRACK_KEYWORD.test(shipment.trackStateName)) {
    return true
  }
  return false
}

export function isSignedShipment(
  shipment: Pick<OrderShipmentDetail, 'trackState' | 'trackStateName' | 'signedAt'>,
): boolean {
  if (shipment.signedAt) {
    return true
  }
  const basic = normalizeTrackBasicState(shipment.trackState)
  if (basic === '3') {
    return true
  }
  return Boolean(shipment.trackStateName?.includes('签收') && !isAbnormalShipment(shipment))
}

export function shipmentTrackTagType(
  shipment: Pick<OrderShipmentDetail, 'trackState' | 'trackStateName' | 'signedAt'> & { abnormal?: boolean | null },
): 'danger' | 'success' | 'primary' | 'info' {
  if (isAbnormalShipment(shipment)) {
    return 'danger'
  }
  if (isSignedShipment(shipment)) {
    return 'success'
  }
  if (shipment.trackStateName) {
    return 'primary'
  }
  return 'info'
}

export function shipmentTrackLabel(
  shipment: Pick<OrderShipmentDetail, 'trackState' | 'trackStateName'>,
): string {
  if (shipment.trackStateName?.trim()) {
    return shipment.trackStateName.trim()
  }
  const basic = normalizeTrackBasicState(shipment.trackState)
  switch (basic) {
    case '0':
      return '在途'
    case '1':
      return '已揽收'
    case '2':
      return '疑难件'
    case '3':
      return '已签收'
    case '4':
      return '退签'
    case '5':
      return '派件中'
    case '6':
      return '退回'
    case '7':
      return '转投'
    case '8':
      return '清关'
    default:
      return '已发货'
  }
}

export const PICKUP_CODE_STATUS_LABEL: Record<string, string> = {
  UNUSED: '待核销',
  USED: '已核销',
  VOID: '已作废',
}

export function pickupCodeStatusLabel(status: string | null | undefined): string {
  if (!status) {
    return '—'
  }
  return PICKUP_CODE_STATUS_LABEL[status] ?? status
}

const OPERATE_TYPE_LABEL: Record<string, string> = {
  STATUS_CHANGE: '状态变更',
  SHIP: '发货完成',
  PARTIAL_SHIP: '分包发货',
  PICKUP_VERIFY: '到店核销',
  SELLER_REMARK: '修改卖家备注',
  CONFIRM_RECEIVE: '确认收货',
  AUTO_CONFIRM_RECEIVE: '自动确认收货',
  SIGNED_SHORTEN_CONFIRM: '签收缩短确认收货',
  AUTO_COMPLETE: '自动完成交易',
  PICKUP_OVERDUE: '超期未自提标记',
  AFTER_SALE_APPLY: '申请售后',
  REFUND_SUCCESS: '退款成功',
  CLOSE: '订单关闭',
  BUYER_DELETE: '买家删除订单',
}

export function operateTypeLabel(type: string): string {
  return OPERATE_TYPE_LABEL[type] ?? type
}

const OPERATOR_TYPE_LABEL: Record<string, string> = {
  CUSTOMER: '买家',
  STAFF: '商家员工',
  SYSTEM: '系统',
}

export function operatorTypeLabel(type: string | null | undefined): string {
  if (!type) {
    return '系统'
  }
  return OPERATOR_TYPE_LABEL[type] ?? type
}

export interface ProgressStepItem {
  title: string
  time: string | null
  done: boolean
}

export function buildOrderProgress(detail: MerchantOrderDetail): { activeIndex: number; steps: ProgressStepItem[] } {
  if (detail.status === 'CANCELED' || detail.status === 'CLOSED') {
    const steps: ProgressStepItem[] = [
      { title: '提交订单', time: detail.createdAt, done: true },
      { title: detail.status === 'CANCELED' ? '订单已取消' : '订单已关闭', time: detail.cancelTime, done: true },
    ]
    return { activeIndex: 1, steps }
  }

  if (detail.fulfillmentType === 'PICKUP') {
    const steps: ProgressStepItem[] = [
      { title: '提交订单', time: detail.createdAt, done: true },
      { title: '买家付款', time: detail.payTime, done: Boolean(detail.payTime) },
      {
        title: '到店核销',
        time: detail.pickupCode?.verifiedAt ?? detail.completeTime,
        done: detail.status === 'COMPLETED' || detail.pickupCode?.status === 'USED',
      },
      { title: '交易完成', time: detail.completeTime, done: detail.status === 'COMPLETED' },
    ]
    const activeIndex = steps.reduce((acc, s, idx) => (s.done ? idx : acc), 0)
    return { activeIndex, steps }
  }

  const steps: ProgressStepItem[] = [
    { title: '提交订单', time: detail.createdAt, done: true },
    { title: '买家付款', time: detail.payTime, done: Boolean(detail.payTime) },
    {
      title: isPartialShipped(detail.status, detail.statusEx) ? '部分发货' : '商家发货',
      time: detail.shipTime,
      done: Boolean(detail.shipTime) || detail.status === 'SHIPPED' || detail.status === 'RECEIVED' || detail.status === 'COMPLETED',
    },
    {
      title: '确认收货',
      time: detail.receiveTime,
      done: Boolean(detail.receiveTime) || detail.status === 'RECEIVED' || detail.status === 'COMPLETED',
    },
    { title: '交易完成', time: detail.completeTime, done: detail.status === 'COMPLETED' },
  ]
  const activeIndex = steps.reduce((acc, s, idx) => (s.done ? idx : acc), 0)
  return { activeIndex, steps }
}

// ---------- 分包发货草稿与校验 ----------

export interface ShipmentItemDraft {
  itemOrderId: string
  title: string
  specText: string | null
  quantity: number
  shippedQty: number
  remainingShipQty: number
  selected: boolean
  shipQty: number
}

export function initShipmentDraft(items: OrderItemSummary[]): ShipmentItemDraft[] {
  return items
    .filter((item) => item.remainingShipQty > 0)
    .map((item) => ({
      itemOrderId: item.itemOrderId,
      title: item.title,
      specText: item.specText,
      quantity: item.quantity,
      shippedQty: item.shippedQty,
      remainingShipQty: item.remainingShipQty,
      selected: true,
      shipQty: item.remainingShipQty,
    }))
}

export function validateShipmentDraft(
  companyCode: string,
  waybillNo: string,
  drafts: ShipmentItemDraft[],
): { payload: OrderShipmentCreateReq } | { error: string } {
  const trimmedCompany = companyCode.trim()
  if (!trimmedCompany) {
    return { error: '请选择快递公司' }
  }
  const trimmedWaybill = waybillNo.trim()
  if (!trimmedWaybill) {
    return { error: '请填写运单号' }
  }
  if (trimmedWaybill.length > 64) {
    return { error: '运单号最长 64 位' }
  }

  const chosen = drafts.filter((d) => d.selected)
  if (!chosen.length) {
    return { error: '请至少勾选一件待发商品' }
  }

  for (const item of chosen) {
    if (!Number.isInteger(item.shipQty) || item.shipQty < 1) {
      return { error: `商品「${item.title}」的发货数量必须为正整数` }
    }
    if (item.shipQty > item.remainingShipQty) {
      return { error: `商品「${item.title}」本次发货数量不能超过剩余可发数量（${item.remainingShipQty}）` }
    }
  }

  return {
    payload: {
      companyCode: trimmedCompany,
      waybillNo: trimmedWaybill,
      items: chosen.map((d) => ({ itemOrderId: d.itemOrderId, quantity: d.shipQty })),
    },
  }
}

// ---------- 卖家备注校验 ----------

export function validateSellerRemark(remark: string): { sellerRemark: string } | { error: string } {
  const trimmed = remark.trim()
  if (trimmed.length > 255) {
    return { error: '卖家备注不能超过 255 个字符' }
  }
  return { sellerRemark: trimmed }
}

// ---------- 自提核销码校验与格式化 ----------

export function normalizePickupCodeInput(raw: string): string {
  return raw.replace(/[\s-]+/g, '')
}

export function validatePickupCode(raw: string): { code: string } | { error: string } {
  const normalized = normalizePickupCodeInput(raw)
  if (!normalized) {
    return { error: '请输入 12 位核销码' }
  }
  if (!/^\d{12}$/.test(normalized)) {
    return { error: '核销码必须为 12 位数字' }
  }
  return { code: normalized }
}

export function formatPickupCodeDisplay(code: string | null | undefined): string {
  if (!code) {
    return '—'
  }
  const clean = normalizePickupCodeInput(code)
  if (/^\d{12}$/.test(clean)) {
    return `${clean.slice(0, 4)} ${clean.slice(4, 8)} ${clean.slice(8, 12)}`
  }
  return code
}
