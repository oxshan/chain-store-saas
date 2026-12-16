/** 订单主状态（与后端 com.chainstore.order.api.dto.OrderStatus 一致）。 */
export type OrderStatus =
  | 'CREATED'
  | 'PAID'
  | 'SHIPPED'
  | 'RECEIVED'
  | 'COMPLETED'
  | 'CANCELED'
  | 'CLOSED'

/** C 端我的订单列表 Tab（与后端 MallOrderTab 一致）。 */
export type MallOrderTab =
  | 'ALL'
  | 'PENDING_PAY'
  | 'PENDING_SHIP'
  | 'PENDING_RECEIVE'
  | 'PENDING_PICKUP'
  | 'COMPLETED'

/** 履约方式。 */
export type OrderFulfillmentType = 'EXPRESS' | 'PICKUP'

/** 订单商品明细摘要（对应 OrderItemSummaryRspDTO）。 */
export interface OrderItemSummary {
  itemOrderId: string
  productId: string
  skuId: string
  title: string
  imageKey: string | null
  imageUrl: string | null
  specText: string | null
  quantity: number
  shippedQty: number
  remainingShipQty: number
  unitPrice: number
  originalPrice: number | null
  goodsAmount: number
  promotionAmount: number
  pointsAmount: number
  payAmount: number
  status: OrderStatus
  statusEx: string | null
}

/** 订单收货地址快照（对应 OrderAddressRspDTO）。 */
export interface OrderAddress {
  name: string
  phone: string
  province: string
  city: string
  district: string
  street: string | null
  detail: string
}

/** 订单命中的单条满减活动摘要（对应 OrderFullReductionHitRspDTO）。 */
export interface OrderFullReductionHit {
  activityId: string
  discountAmount: number
}

/** 订单优惠与积分抵扣摘要（对应 OrderPromotionSummaryRspDTO）。 */
export interface OrderPromotionSummary {
  fullReductionAmount: number
  couponAmount: number
  memberCouponId: string | null
  pointsUsed: number
  pointsAmount: number
  fullReductions: OrderFullReductionHit[]
}

/** 发货包裹中的商品明细（对应 OrderShipmentItemRspDTO）。 */
export interface OrderShipmentItem {
  id: string
  itemOrderId: string
  quantity: number
}

/** 订单详情中的包裹与物流摘要（对应 OrderShipmentDetailRspDTO）。 */
export interface OrderShipmentDetail {
  shipmentId: string
  packageSeq: number
  companyCode: string
  companyName: string
  waybillNo: string
  shippedBy: string | null
  shippedAt: string | null
  trackState: string | null
  trackStateName: string | null
  lastTrackAt: string | null
  signedAt: string | null
  items: OrderShipmentItem[]
}

/** 单条物流轨迹节点（对应 ShipmentTraceNodeDTO）。 */
export interface ShipmentTraceNode {
  id: string
  traceTime: string
  context: string
  state: string | null
  areaName: string | null
}

/** 包裹物流状态摘要与轨迹列表（对应 ShipmentTraceSummaryDTO）。 */
export interface ShipmentTraceSummary {
  shipmentId: string
  shopOrderId: string
  shipmentType: string | null
  packageSeq: number
  companyCode: string
  companyName: string
  waybillNo: string
  trackSubscribed: boolean | null
  trackState: string | null
  trackBasicState: string | null
  trackStateName: string | null
  abnormal: boolean | null
  lastTrackAt: string | null
  signedAt: string | null
  traces: ShipmentTraceNode[]
}

/** C 端自提订单核销码与二维码载荷（对应 MallOrderPickupCodeRspDTO）。 */
export interface MallOrderPickupCode {
  code: string
  qrPayload: string
  status: string
  verifiedAt: string | null
}

/** C 端我的订单列表条目（对应 MallOrderListItemRspDTO）。 */
export interface MallOrderListItem {
  shopOrderId: string
  payOrderId: string
  orderNo: string
  status: OrderStatus
  statusEx: string | null
  fulfillmentType: OrderFulfillmentType
  locationId: string | null
  locationName: string | null
  pickupLocationId: string | null
  pickupLocationName: string | null
  quantity: number
  goodsAmount: number
  promotionAmount: number
  pointsAmount: number
  freightAmount: number
  payAmount: number
  pickupDate: string | null
  pickupSlotStart: string | null
  pickupSlotEnd: string | null
  createdAt: string
  expiredAt: string | null
  items: OrderItemSummary[]
}

/** C 端订单详情（对应 MallOrderDetailRspDTO）。 */
export interface MallOrderDetail {
  shopOrderId: string
  payOrderId: string
  orderNo: string
  status: OrderStatus
  statusEx: string | null
  reverseStatus: string | null
  fulfillmentType: OrderFulfillmentType
  locationId: string | null
  locationName: string | null
  pickupLocationId: string | null
  pickupLocationName: string | null
  pickupLocationAddress: string | null
  pickupLocationPhone: string | null
  quantity: number
  goodsAmount: number
  promotionAmount: number
  pointsUsed: number
  pointsAmount: number
  freightAmount: number
  payAmount: number
  promotionSummary: OrderPromotionSummary | null
  pickupDate: string | null
  pickupSlotStart: string | null
  pickupSlotEnd: string | null
  expectedShipDate: string | null
  buyerRemark: string | null
  receiveType: string | null
  cancelReason: string | null
  createdAt: string
  payTime: string | null
  shipTime: string | null
  receiveTime: string | null
  completeTime: string | null
  cancelTime: string | null
  expiredAt: string | null
  shippingAddress: OrderAddress | null
  pickupCode: MallOrderPickupCode | null
  items: OrderItemSummary[]
  shipments: OrderShipmentDetail[]
}

/** C 端确认收货响应（对应 MallOrderConfirmReceiveRspDTO）。 */
export interface MallOrderConfirmReceiveRsp {
  shopOrderId: string
  orderNo: string
  status: OrderStatus
  receiveType: string | null
  receiveTime: string | null
  expiredAt: string | null
}
