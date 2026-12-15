export type CouponType = 'AMOUNT_OFF' | 'DISCOUNT'
export type ScopeType = 'ALL' | 'SPECIFIED'
export type ValidType = 'FIXED' | 'RELATIVE'
export type ActivityStatus = 'ACTIVE' | 'STOPPED'

export interface CouponTemplateRsp {
  id: string
  name: string
  type: CouponType
  thresholdAmount: number
  discountAmount: number | null
  discountRate: number | null
  maxDiscountAmount: number | null
  storeScope: ScopeType
  storeIds: string[]
  productScope: ScopeType
  productIds: string[]
  validType: ValidType
  validStart: string | null
  validEnd: string | null
  validDays: number | null
  totalQty: number
  issuedQty: number
  perCustomerLimit: number
  status: ActivityStatus
  createdAt: string
  updatedAt: string
}

export interface CouponTemplatePageReq {
  pageNo: number
  pageSize: number
  status?: ActivityStatus
  type?: CouponType
  keyword?: string
}

export interface CouponTemplateSaveReq {
  name: string
  type: CouponType
  thresholdAmount: number
  discountAmount: number | null
  discountRate: number | null
  maxDiscountAmount: number | null
  storeScope: ScopeType
  storeIds: string[]
  productScope: ScopeType
  productIds: string[]
  validType: ValidType
  validStart: string | null
  validEnd: string | null
  validDays: number | null
  totalQty: number
  perCustomerLimit: number
}

export interface FullReductionTier {
  thresholdAmount: number
  reduceAmount: number
}

export interface FullReductionRsp {
  id: string
  name: string
  tiers: FullReductionTier[]
  storeScope: ScopeType
  storeIds: string[]
  productScope: ScopeType
  productIds: string[]
  startAt: string
  endAt: string
  status: ActivityStatus
  createdAt: string
  updatedAt: string
}

export interface FullReductionPageReq {
  pageNo: number
  pageSize: number
  status?: ActivityStatus
  keyword?: string
}

export interface FullReductionSaveReq {
  name: string
  tiers: FullReductionTier[]
  storeScope: ScopeType
  storeIds: string[]
  productScope: ScopeType
  productIds: string[]
  startAt: string
  endAt: string
}
