import type { OrderStatus } from './order'

/** 员工角色（与后端 StaffRole 一致）。 */
export type StaffRole = 'OWNER' | 'ADMIN' | 'MANAGER' | 'CLERK'

/** 账号所属商户选项（对应 MerchantOptionRspDTO）。 */
export interface MerchantOption {
  merchantId: string
  shopCode: string
  name: string
  role: StaffRole
  selectable: boolean
  reason: string | null
  planExpired: boolean
}

/** 商户员工会话（对应 MerchantSessionRspDTO）。 */
export interface MerchantSession {
  token: string
  expiresAt: string
  merchantId: string
  role: StaffRole
  passwordSet: boolean
}

/** 员工登录第一步响应（对应 StaffLoginRspDTO）。 */
export interface StaffLoginRsp {
  ticket: string | null
  passwordSet: boolean
  merchants: MerchantOption[]
  session: MerchantSession | null
}

/** 员工短信验证码响应（对应 StaffSmsCodeRspDTO）。 */
export interface StaffSmsCodeRsp {
  retryAfterSeconds: number
}

/** 当前商户信息（对应 MeMerchantRspDTO）。 */
export interface MeMerchant {
  id: string
  shopCode: string
  name: string
  businessMode: string
  inventoryMode: string
  status: string
  planExpireAt: string | null
  planExpired: boolean
}

/** 当前员工信息（对应 MeStaffRspDTO）。 */
export interface MeStaff {
  id: string
  name: string
  phone: string
  role: StaffRole
}

/** 员工可访问门店摘要（对应 StoreRspDTO）。 */
export interface StaffStore {
  id: string
  name: string
  code: string
  type: string
  status: string
}

/** 当前员工上下文（对应 MeContextRspDTO）。 */
export interface MeContext {
  merchant: MeMerchant
  staff: MeStaff
  passwordSet: boolean
  allLocations: boolean
  stores: StaffStore[]
  permissions: string[]
}

/** 核销预览中的商品明细（对应 PickupOrderItemRspDTO）。 */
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

/** 12 位核销码预览响应（对应 PickupPreviewRspDTO）。 */
export interface PickupPreview {
  pickupCodeId: string
  code: string
  pickupCodeStatus: string
  shopOrderId: string
  shopOrderNo: string
  orderStatus: OrderStatus
  pickupLocationId: string
  pickupLocationName: string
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

/** 确认核销响应（对应 PickupVerifyRspDTO）。 */
export interface PickupVerifyRsp {
  shopOrderId: string
  shopOrderNo: string
  code: string
  orderStatus: OrderStatus
  pickupLocationId: string
  pickupLocationName: string
  verifiedAt: string
  verifiedBy: string
  outsidePickupSlot: boolean
  outsidePickupSlotTip: string | null
}

/** 已核销记录列表项（对应 PickupRecordRspDTO）。 */
export interface PickupRecord {
  pickupCodeId: string
  code: string
  shopOrderId: string
  shopOrderNo: string
  pickupLocationId: string
  pickupLocationName: string
  customerNickname: string | null
  customerMaskedPhone: string | null
  itemSummary: string | null
  totalQuantity: number
  payAmount: number
  verifiedAt: string
  verifiedBy: string
}
