import type {
  ActivityStatus,
  CouponTemplateRsp,
  CouponTemplateSaveReq,
  CouponType,
  ScopeType,
  ValidType,
} from '@/types/marketing'

export const COUPON_TYPE_LABEL: Record<CouponType, string> = {
  AMOUNT_OFF: '满减券',
  DISCOUNT: '折扣券',
}

export const ACTIVITY_STATUS_LABEL: Record<ActivityStatus, string> = {
  ACTIVE: '发放中',
  STOPPED: '已停发',
}

export interface CouponFormState {
  name: string
  type: CouponType
  thresholdYuan: number | null
  discountYuan: number | null
  /** 1-99 整数，如 88 表示 8.8 折 */
  discountRate: number | null
  maxDiscountYuan: number | null
  storeScope: ScopeType
  storeIds: string[]
  productScope: ScopeType
  /** 逗号分隔的总部商品 ID 文本 */
  productIdsText: string
  validType: ValidType
  validRange: [string, string] | null
  validDays: number | null
  totalQty: number | null
  perCustomerLimit: number | null
}

export function createEmptyCouponForm(): CouponFormState {
  return {
    name: '',
    type: 'AMOUNT_OFF',
    thresholdYuan: 0,
    discountYuan: null,
    discountRate: 88,
    maxDiscountYuan: null,
    storeScope: 'ALL',
    storeIds: [],
    productScope: 'ALL',
    productIdsText: '',
    validType: 'RELATIVE',
    validRange: null,
    validDays: 15,
    totalQty: 1000,
    perCustomerLimit: 1,
  }
}

export function toFormState(coupon: CouponTemplateRsp): CouponFormState {
  return {
    name: coupon.name,
    type: coupon.type,
    thresholdYuan: coupon.thresholdAmount / 100,
    discountYuan: coupon.discountAmount == null ? null : coupon.discountAmount / 100,
    discountRate: coupon.discountRate,
    maxDiscountYuan: coupon.maxDiscountAmount == null ? null : coupon.maxDiscountAmount / 100,
    storeScope: coupon.storeScope,
    storeIds: [...coupon.storeIds],
    productScope: coupon.productScope,
    productIdsText: coupon.productIds.join(', '),
    validType: coupon.validType,
    validRange: coupon.validStart && coupon.validEnd ? [coupon.validStart, coupon.validEnd] : null,
    validDays: coupon.validDays,
    totalQty: coupon.totalQty,
    perCustomerLimit: coupon.perCustomerLimit,
  }
}

/** 将元转成分（四舍五入到整数分）。 */
export function yuanToFen(yuan: number): number {
  return Math.round(yuan * 100)
}

/** 展示用金额：整元不带小数，有角分保留两位。 */
export function formatFenShort(fen: number): string {
  const yuan = fen / 100
  return Number.isInteger(yuan) ? String(yuan) : yuan.toFixed(2)
}

/** 格式化「面额与门槛」列，对照原型 13。 */
export function formatCouponBenefit(coupon: Pick<
  CouponTemplateRsp,
  'type' | 'thresholdAmount' | 'discountAmount' | 'discountRate' | 'maxDiscountAmount'
>): string {
  const threshold = coupon.thresholdAmount > 0 ? `满 ¥${formatFenShort(coupon.thresholdAmount)}` : '无门槛'
  if (coupon.type === 'AMOUNT_OFF') {
    const face = coupon.discountAmount == null ? '0' : formatFenShort(coupon.discountAmount)
    return coupon.thresholdAmount > 0 ? `${threshold} 减 ¥${face}` : `无门槛减 ¥${face}`
  }
  const rateText = coupon.discountRate == null ? '-' : `${(coupon.discountRate / 10).toFixed(1).replace(/\.0$/, '')} 折`
  const cap = coupon.maxDiscountAmount ? `，封顶 ¥${formatFenShort(coupon.maxDiscountAmount)}` : ''
  return `${rateText}（${threshold}${cap}）`
}

export function formatCouponValidity(coupon: Pick<
  CouponTemplateRsp,
  'validType' | 'validStart' | 'validEnd' | 'validDays'
>): string {
  if (coupon.validType === 'RELATIVE') {
    return `领取后 ${coupon.validDays ?? 0} 天内有效`
  }
  const start = coupon.validStart ? coupon.validStart.slice(0, 10) : '-'
  const end = coupon.validEnd ? coupon.validEnd.slice(0, 10) : '-'
  return `${start} ~ ${end}`
}

export function formatStoreScope(
  coupon: Pick<CouponTemplateRsp, 'storeScope' | 'storeIds'>,
  storeNames: Map<string, string>,
  totalStores: number,
): string {
  if (coupon.storeScope === 'ALL') {
    return totalStores > 0 ? `全部 ${totalStores} 家门店` : '全部门店'
  }
  if (coupon.storeIds.length === 0) {
    return '指定门店'
  }
  const names = coupon.storeIds.map((id) => storeNames.get(id) ?? `#${id}`)
  return names.length <= 2 ? names.join(' / ') : `${names.slice(0, 2).join(' / ')} 等 ${names.length} 家`
}

export function parseProductIds(raw: string): string[] {
  const seen = new Set<string>()
  for (const part of raw.split(/[\s,，]+/)) {
    const trimmed = part.trim()
    if (trimmed) {
      seen.add(trimmed)
    }
  }
  return Array.from(seen)
}

export function validateAndBuildCouponPayload(
  form: CouponFormState,
  minTotalQty = 1,
): { payload?: CouponTemplateSaveReq; error?: string } {
  const name = form.name.trim()
  if (!name) {
    return { error: '请输入优惠券名称' }
  }
  if (name.length > 64) {
    return { error: '优惠券名称不能超过 64 个字符' }
  }
  if (form.thresholdYuan == null || form.thresholdYuan < 0) {
    return { error: '使用门槛不能为负数' }
  }

  let discountAmount: number | null = null
  let discountRate: number | null = null
  let maxDiscountAmount: number | null = null

  if (form.type === 'AMOUNT_OFF') {
    if (form.discountYuan == null || form.discountYuan <= 0) {
      return { error: '满减券减免面额必须大于 0' }
    }
    discountAmount = yuanToFen(form.discountYuan)
  } else {
    if (form.discountRate == null || !Number.isInteger(form.discountRate) || form.discountRate < 1 || form.discountRate > 99) {
      return { error: '折扣率须为 1 到 99 的整数（如 88 表示 8.8 折）' }
    }
    discountRate = form.discountRate
    if (form.maxDiscountYuan != null) {
      if (form.maxDiscountYuan <= 0) {
        return { error: '封顶金额必须大于 0' }
      }
      maxDiscountAmount = yuanToFen(form.maxDiscountYuan)
    }
  }

  if (form.storeScope === 'SPECIFIED' && form.storeIds.length === 0) {
    return { error: '请选择至少一家适用门店' }
  }

  const productIds = form.productScope === 'SPECIFIED' ? parseProductIds(form.productIdsText) : []
  if (form.productScope === 'SPECIFIED') {
    if (productIds.length === 0) {
      return { error: '请输入至少一个适用总部商品 ID' }
    }
    if (productIds.some((id) => !/^\d+$/.test(id))) {
      return { error: '适用商品 ID 必须为正整数' }
    }
  }

  let validStart: string | null = null
  let validEnd: string | null = null
  let validDays: number | null = null
  if (form.validType === 'FIXED') {
    if (!form.validRange || !form.validRange[0] || !form.validRange[1]) {
      return { error: '请选择固定有效期的起止时间' }
    }
    if (form.validRange[1] <= form.validRange[0]) {
      return { error: '有效期结束时间必须晚于开始时间' }
    }
    validStart = form.validRange[0]
    validEnd = form.validRange[1]
  } else {
    if (form.validDays == null || !Number.isInteger(form.validDays) || form.validDays <= 0) {
      return { error: '有效天数必须为正整数' }
    }
    validDays = form.validDays
  }

  if (form.totalQty == null || !Number.isInteger(form.totalQty) || form.totalQty < minTotalQty) {
    return { error: minTotalQty > 1 ? `发放总量不能小于已发放数量（${minTotalQty}）` : '发放总量必须为正整数' }
  }
  if (form.perCustomerLimit == null || !Number.isInteger(form.perCustomerLimit) || form.perCustomerLimit < 1) {
    return { error: '每人限领张数必须为正整数' }
  }

  return {
    payload: {
      name,
      type: form.type,
      thresholdAmount: yuanToFen(form.thresholdYuan),
      discountAmount,
      discountRate,
      maxDiscountAmount,
      storeScope: form.storeScope,
      storeIds: form.storeScope === 'SPECIFIED' ? form.storeIds : [],
      productScope: form.productScope,
      productIds,
      validType: form.validType,
      validStart,
      validEnd,
      validDays,
      totalQty: form.totalQty,
      perCustomerLimit: form.perCustomerLimit,
    },
  }
}
