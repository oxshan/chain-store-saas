export type CouponType = 'AMOUNT_OFF' | 'DISCOUNT'
export type ScopeType = 'ALL' | 'SPECIFIED'
export type ValidType = 'FIXED' | 'RELATIVE'
export type MemberCouponTab = 'UNUSED' | 'USED' | 'EXPIRED'

export interface MallCouponTemplateRsp {
  id: string
  name: string
  type: CouponType
  thresholdAmount: number
  discountAmount: number | null
  discountRate: number | null
  maxDiscountAmount: number | null
  storeScope: ScopeType
  productScope: ScopeType
  validType: ValidType
  validStart: string | null
  validEnd: string | null
  validDays: number | null
  totalQty: number
  issuedQty: number
  perCustomerLimit: number
  claimedCount: number
  claimable: boolean
}

export interface MallMemberCouponRsp {
  id: string
  templateId: string
  name: string | null
  type: CouponType | null
  thresholdAmount: number | null
  discountAmount: number | null
  discountRate: number | null
  maxDiscountAmount: number | null
  storeScope: ScopeType | null
  productScope: ScopeType | null
  status: MemberCouponTab | 'LOCKED'
  validStart: string
  validEnd: string
  usedAt: string | null
  claimedAt: string
}
