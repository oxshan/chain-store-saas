/** 订单主状态（与后端 OrderStatus 一致）。 */
export type OrderStatus =
  | 'CREATED'
  | 'PAID'
  | 'SHIPPED'
  | 'RECEIVED'
  | 'COMPLETED'
  | 'CANCELED'
  | 'CLOSED'

/** 配送/履约方式（与后端 OrderFulfillmentType 一致）。 */
export type OrderFulfillmentType = 'EXPRESS' | 'PICKUP'

/** 核销码状态（与后端 PickupCodeStatus 一致）。 */
export type PickupCodeStatus = 'UNUSED' | 'USED' | 'VOID'

/** 商户后台店铺级订单分页查询参数（MerchantOrderPageReqDTO）。 */
export interface MerchantOrderPageParams {
  pageNo?: number
  pageSize?: number
  status?: OrderStatus
  fulfillmentType?: OrderFulfillmentType
  locationId?: string
  orderNo?: string
  buyerPhone?: string
  createdFrom?: string
  createdTo?: string
  pickupOverdue?: boolean
}

/** 订单商品快照明细摘要（OrderItemSummaryRspDTO）。 */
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

/** 商户后台店铺级订单列表条目（MerchantOrderListItemRspDTO）。 */
export interface MerchantOrderListItem {
  shopOrderId: string
  payOrderId: string
  orderNo: string
  status: OrderStatus
  statusEx: string | null
  fulfillmentType: OrderFulfillmentType
  locationId: string
  locationName: string | null
  pickupLocationId: string | null
  pickupLocationName: string | null
  customerId: string
  customerNickname: string | null
  customerMaskedPhone: string | null
  quantity: number
  goodsAmount: number
  promotionAmount: number
  pointsUsed: number
  pointsAmount: number
  freightAmount: number
  payAmount: number
  pickupDate: string | null
  pickupSlotStart: string | null
  pickupSlotEnd: string | null
  pickupOverdue: boolean
  buyerRemark: string | null
  sellerRemark: string | null
  createdAt: string
  payTime: string | null
  shipTime: string | null
  receiveTime: string | null
  completeTime: string | null
  cancelTime: string | null
  expiredAt: string | null
  items: OrderItemSummary[]
}

/** 订单收货地址快照（OrderAddressRspDTO）。 */
export interface OrderAddress {
  name: string | null
  phone: string | null
  province: string | null
  city: string | null
  district: string | null
  street: string | null
  detail: string | null
}

/** 订单命中的单条满减活动优惠摘要（OrderFullReductionHitRspDTO）。 */
export interface OrderFullReductionHit {
  activityId: string
  discountAmount: number
}

/** 订单优惠与积分抵扣摘要（OrderPromotionSummaryRspDTO）。 */
export interface OrderPromotionSummary {
  fullReductionAmount: number
  couponAmount: number
  memberCouponId: string | null
  pointsUsed: number
  pointsAmount: number
  fullReductions: OrderFullReductionHit[]
}

/** 商户端订单详情中的核销码脱敏摘要（OrderPickupSummaryRspDTO）。 */
export interface OrderPickupSummary {
  pickupCodeId: string
  maskedCode: string
  status: PickupCodeStatus | string
  verifiedBy: string | null
  verifiedAt: string | null
}

/** 发货包裹中的单条商品明细（OrderShipmentItemRspDTO）。 */
export interface OrderShipmentItem {
  id: string
  itemOrderId: string
  quantity: number
}

/** 订单详情中的包裹及物流摘要（OrderShipmentDetailRspDTO）。 */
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

/** 单条物流轨迹节点（ShipmentTraceNodeRspDTO）。 */
export interface ShipmentTraceNode {
  id: string
  traceTime: string
  context: string
  state: string | null
  areaName: string | null
}

/** 包裹物流状态摘要与轨迹时间线（ShipmentTraceSummaryRspDTO）。 */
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

/** 订单操作日志条目（OrderOperateLogRspDTO）。 */
export interface OrderOperateLog {
  id: string
  operateType: string
  operatorType: string | null
  operatorId: string | null
  fromContent: string | null
  toContent: string | null
  remark: string | null
  createdAt: string
}

/** 商户后台店铺级订单完整详情（MerchantOrderDetailRspDTO）。 */
export interface MerchantOrderDetail {
  shopOrderId: string
  payOrderId: string
  orderNo: string
  status: OrderStatus
  statusEx: string | null
  reverseStatus: string | null
  fulfillmentType: OrderFulfillmentType
  locationId: string
  locationName: string | null
  pickupLocationId: string | null
  pickupLocationName: string | null
  pickupLocationAddress: string | null
  pickupLocationPhone: string | null
  customerId: string
  customerNickname: string | null
  customerMaskedPhone: string | null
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
  pickupOverdue: boolean
  expectedShipDate: string | null
  buyerRemark: string | null
  sellerRemark: string | null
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
  pickupCode: OrderPickupSummary | null
  items: OrderItemSummary[]
  shipments: OrderShipmentDetail[]
  operateLogs: OrderOperateLog[]
}

/** 修改卖家备注请求（SellerRemarkUpdateReqDTO）。 */
export interface SellerRemarkUpdateReq {
  sellerRemark: string
}

/** 修改卖家备注响应（SellerRemarkRspDTO）。 */
export interface SellerRemarkRsp {
  shopOrderId: string
  sellerRemark: string | null
  updatedAt: string
}

/** 分包发货请求中的单条商品明细（OrderShipmentItemReqDTO）。 */
export interface OrderShipmentItemReq {
  itemOrderId: string
  quantity: number
}

/** 创建分包发货请求（OrderShipmentCreateReqDTO）。 */
export interface OrderShipmentCreateReq {
  companyCode: string
  waybillNo: string
  items: OrderShipmentItemReq[]
}

/** 创建发货包裹响应（OrderShipmentRspDTO）。 */
export interface OrderShipmentRsp {
  shipmentId: string
  shopOrderId: string
  shopOrderNo: string
  packageSeq: number
  companyCode: string
  companyName: string
  waybillNo: string
  shippedAt: string
  shippedBy: string | null
  orderStatus: OrderStatus
  statusEx: string | null
  allShipped: boolean
  items: OrderShipmentItem[]
}

/** 启用的物流公司（LogisticsCompanyController.CompanyView）。 */
export interface LogisticsCompany {
  code: string
  name: string
  providerCode: string
}

/** 核销预览中的单条商品明细（PickupOrderItemRspDTO）。 */
export interface PickupOrderItem {
  itemOrderId: string
  productId: string
  skuId: string
  title: string
  imageKey: string | null
  specText: string | null
  quantity: number
  unitPrice: number
  payAmount: number
}

/** 自提核销预览响应（PickupPreviewRspDTO）。 */
export interface PickupPreview {
  pickupCodeId: string
  code: string
  pickupCodeStatus: PickupCodeStatus | string
  shopOrderId: string
  shopOrderNo: string
  orderStatus: OrderStatus
  pickupLocationId: string
  pickupLocationName: string | null
  pickupDate: string | null
  pickupSlotStart: string | null
  pickupSlotEnd: string | null
  outsidePickupSlot: boolean
  outsidePickupSlotTip: string | null
  customerNickname: string | null
  customerMaskedPhone: string | null
  goodsAmount: number
  promotionAmount: number
  pointsAmount: number
  payAmount: number
  buyerRemark: string | null
  verifiedAt: string | null
  verifiedBy: string | null
  items: PickupOrderItem[]
}

/** 确认自提核销请求（PickupVerifyReqDTO）。 */
export interface PickupVerifyReq {
  code: string
}

/** 自提核销结果响应（PickupVerifyRspDTO）。 */
export interface PickupVerifyRsp {
  shopOrderId: string
  shopOrderNo: string
  code: string
  orderStatus: OrderStatus
  pickupLocationId: string
  pickupLocationName: string | null
  verifiedAt: string
  verifiedBy: string | null
  outsidePickupSlot: boolean
  outsidePickupSlotTip: string | null
}

/** 已核销记录分页查询参数（PickupRecordPageReqDTO）。 */
export interface PickupRecordPageParams {
  pageNo?: number
  pageSize?: number
  locationId?: string
  from?: string
  to?: string
}

/** 已核销记录列表项（PickupRecordRspDTO）。 */
export interface PickupRecord {
  pickupCodeId: string
  code: string
  shopOrderId: string
  shopOrderNo: string
  pickupLocationId: string
  pickupLocationName: string | null
  customerNickname: string | null
  customerMaskedPhone: string | null
  itemSummary: string | null
  totalQuantity: number
  payAmount: number
  verifiedAt: string
  verifiedBy: string | null
}
