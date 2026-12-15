import type { PointsBizType } from '@/types/member'

// 会员页面用到的纯函数（便于单测）。

export const BIZ_TYPE_LABEL: Record<PointsBizType, string> = {
  EARN: '下单支付获得',
  USE: '下单抵扣',
  USE_RETURN: '退回抵扣',
  EARN_REVOKE: '退款扣回',
  ADJUST: '手动调整',
}

/** 积分变动：正数带 +，千分位。 */
export function formatPointsChange(points: number): string {
  const text = Math.abs(points).toLocaleString('en-US')
  if (points > 0) {
    return `+${text}`
  }
  return points < 0 ? `-${text}` : '0'
}

/** 金额（分）→ `¥1,842.00` */
export function formatYuan(fen: number): string {
  const yuan = (fen / 100).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
  return `¥${yuan}`
}

/** 手机号筛选：空、11 位完整手机号或 4 位后四位才合法；返回错误提示，合法时返回空字符串。 */
export function phoneFilterError(phone: string): string {
  const value = phone.trim()
  return value === '' || /^\d{4}$/.test(value) || /^\d{11}$/.test(value) ? '' : '请输入完整手机号或手机号后四位'
}

/**
 * 从商户 token（JWT）里读出角色，只用于界面上隐藏没有权限的按钮；真正的权限由后端校验。
 * 解析失败返回空数组。
 */
export function rolesFromToken(token: string | null): string[] {
  if (!token) {
    return []
  }
  const payload = token.split('.')[1]
  if (!payload) {
    return []
  }
  try {
    const base64 = payload.replace(/-/g, '+').replace(/_/g, '/')
    const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4)
    const bytes = Uint8Array.from(atob(padded), (c) => c.charCodeAt(0))
    const claims = JSON.parse(new TextDecoder().decode(bytes)) as { roles?: unknown }
    return Array.isArray(claims.roles) ? claims.roles.filter((r): r is string => typeof r === 'string') : []
  } catch {
    return []
  }
}

/** 老板、管理员可以调整积分；店长对会员只读（PRD 店长权限边界）。 */
export function canAdjustPoints(roles: string[]): boolean {
  return roles.includes('OWNER') || roles.includes('ADMIN')
}

export interface AdjustForm {
  direction: 'INCREASE' | 'DECREASE'
  points: number | null
  remark: string
}

export const MAX_ADJUST_POINTS = 1_000_000

/** 校验手动调整表单；通过时返回带符号的积分数，否则返回错误提示。 */
export function validateAdjust(form: AdjustForm, balance: number): { points: number } | { error: string } {
  if (form.points == null || !Number.isInteger(form.points) || form.points <= 0) {
    return { error: '请输入大于 0 的整数积分' }
  }
  if (form.points > MAX_ADJUST_POINTS) {
    return { error: `单次最多调整 ${MAX_ADJUST_POINTS.toLocaleString('en-US')} 积分` }
  }
  if (form.direction === 'DECREASE' && form.points > balance) {
    return { error: `扣减不能超过当前余额 ${balance.toLocaleString('en-US')} 积分` }
  }
  const remark = form.remark.trim()
  if (!remark) {
    return { error: '请填写调整原因' }
  }
  if (remark.length > 200) {
    return { error: '调整原因不超过 200 个字' }
  }
  return { points: form.direction === 'INCREASE' ? form.points : -form.points }
}
