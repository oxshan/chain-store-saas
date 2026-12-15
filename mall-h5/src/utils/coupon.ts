import type { CouponType, MallCouponTemplateRsp, MallMemberCouponRsp, ScopeType } from '@/types/marketing'

export function formatFenShort(fen: number): string {
  const yuan = fen / 100
  return Number.isInteger(yuan) ? String(yuan) : yuan.toFixed(2)
}

export function formatCouponValue(
  type: CouponType | null,
  discountAmount: number | null,
  discountRate: number | null,
): { prefix: string; main: string; suffix: string } {
  if (type === 'DISCOUNT') {
    const text = discountRate == null ? '-' : (discountRate / 10).toFixed(1).replace(/\.0$/, '')
    return { prefix: '', main: text, suffix: '折' }
  }
  return { prefix: '¥', main: formatFenShort(discountAmount ?? 0), suffix: '' }
}

export function formatThreshold(thresholdAmount: number | null): string {
  if (!thresholdAmount || thresholdAmount <= 0) {
    return '无门槛'
  }
  return `满${formatFenShort(thresholdAmount)}可用`
}

export function formatScopeSummary(storeScope: ScopeType | null, productScope: ScopeType | null): string {
  const store = storeScope === 'SPECIFIED' ? '指定门店' : '全部门店'
  const product = productScope === 'SPECIFIED' ? '指定商品可用' : '全场商品通用'
  return `${store} · ${product}`
}

export function formatDotDate(iso: string | null): string {
  if (!iso || iso.length < 10) return ''
  return iso.slice(0, 10).replace(/-/g, '.')
}

export function formatTemplateValidity(item: Pick<MallCouponTemplateRsp, 'validType' | 'validDays' | 'validStart' | 'validEnd'>): string {
  if (item.validType === 'RELATIVE') {
    return `领取后 ${item.validDays ?? 0} 天内有效`
  }
  return `${formatDotDate(item.validStart)}–${formatDotDate(item.validEnd)}`
}

export function remainingPercent(totalQty: number, issuedQty: number): number {
  if (totalQty <= 0) return 0
  const left = Math.max(0, totalQty - issuedQty)
  return Math.round((left / totalQty) * 100)
}

/** 若距到期 <= 3 天且未过期，返回剩余天数（>= 1），用于展示「剩 N 天」标签。 */
export function expiringDaysLeft(validEnd: string, nowMs = Date.now()): number | null {
  const endMs = Date.parse(validEnd)
  if (Number.isNaN(endMs) || endMs <= nowMs) return null
  const days = Math.ceil((endMs - nowMs) / (24 * 60 * 60 * 1000))
  return days <= 3 ? Math.max(1, days) : null
}

export function formatMemberCouponDateLine(coupon: Pick<MallMemberCouponRsp, 'status' | 'validEnd' | 'usedAt'>): string {
  if (coupon.status === 'USED') {
    return coupon.usedAt ? `已于 ${formatDotDate(coupon.usedAt)} 使用` : '已使用'
  }
  if (coupon.status === 'EXPIRED') {
    return `已于 ${formatDotDate(coupon.validEnd)} 过期`
  }
  return `有效期至 ${formatDotDate(coupon.validEnd)}`
}
