// 展示用的格式化。后端时间是 ISO 8601 带 +08:00 的字符串，业务时区固定为 Asia/Shanghai，直接按字符串截取即可。

const SHANGHAI_OFFSET_MS = 8 * 3600 * 1000

/** `2026-12-15T16:30:00+08:00` → `2026-12-15 16:30` */
export function formatDateTime(iso: string | null | undefined): string {
  return iso ? iso.slice(0, 16).replace('T', ' ') : '—'
}

/** `2026-12-15T16:30:00+08:00` → `2026-12-15` */
export function formatDate(iso: string | null | undefined): string {
  return iso ? iso.slice(0, 10) : '—'
}

/** 手机号脱敏：`13988206620` → `139****6620`。不是 11 位的原样返回。 */
export function maskPhone(phone: string): string {
  return /^\d{11}$/.test(phone) ? `${phone.slice(0, 3)}****${phone.slice(7)}` : phone
}

/** 日期（`2027-12-15`）→ 当天结束时刻，作为套餐有效期提交给后端。 */
export function endOfDay(date: string): string {
  return `${date}T23:59:59+08:00`
}

/** 上海时区的今天再加若干年，`YYYY-MM-DD`。用于有效期的默认值。 */
export function dateAfterYears(years: number, now: Date = new Date()): string {
  const shanghai = new Date(now.getTime() + SHANGHAI_OFFSET_MS)
  const year = shanghai.getUTCFullYear() + years
  const month = shanghai.getUTCMonth()
  // 2 月 29 日加一年落到 2 月 28 日，而不是滚到 3 月
  const lastDay = new Date(Date.UTC(year, month + 1, 0)).getUTCDate()
  const day = Math.min(shanghai.getUTCDate(), lastDay)
  return `${year}-${String(month + 1).padStart(2, '0')}-${String(day).padStart(2, '0')}`
}

/** 套餐有效期选择器的默认日期：一年后；当前有效期比这更晚时保持当前有效期。 */
export function defaultExpireDate(currentExpireAt: string | null | undefined, now: Date = new Date()): string {
  const oneYearLater = dateAfterYears(1, now)
  const current = currentExpireAt ? currentExpireAt.slice(0, 10) : ''
  return current > oneYearLater ? current : oneYearLater
}

/** 上海时区的今天，`YYYY-MM-DD`。 */
export function today(now: Date = new Date()): string {
  return dateAfterYears(0, now)
}

export const BUSINESS_MODE_LABEL = { SINGLE: '单店', CHAIN: '连锁' } as const
export const INVENTORY_MODE_LABEL = { SHARED: '共享库存', PER_STORE: '独立库存' } as const
export const APPLICATION_STATUS_LABEL = { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已驳回' } as const

/**
 * 商户在平台后台显示的状态。「管理员停用」和「套餐到期」是两回事：到期不改 status，C 端暂停营业但商户后台仍可登录。
 */
export function merchantStateLabel(m: { status: 'ACTIVE' | 'SUSPENDED'; planExpired: boolean }): string {
  if (m.status === 'SUSPENDED') {
    return '已停用'
  }
  return m.planExpired ? '已到期' : '正常'
}

export function merchantStateType(m: { status: 'ACTIVE' | 'SUSPENDED'; planExpired: boolean }): 'success' | 'warning' | 'danger' {
  if (m.status === 'SUSPENDED') {
    return 'danger'
  }
  return m.planExpired ? 'warning' : 'success'
}

const AUDIT_ACTION_LABEL: Record<string, string> = {
  APPLICATION_APPROVE: '审核通过入驻',
  APPLICATION_REJECT: '驳回入驻申请',
  APPLICATION_RESUBMIT: '申请人重新提交',
  MERCHANT_SUSPEND: '停用商户',
  MERCHANT_RESUME: '恢复商户',
  MERCHANT_CHANGE_PLAN: '更换套餐 / 续期',
}

export function auditActionLabel(action: string): string {
  return AUDIT_ACTION_LABEL[action] ?? action
}

/** 把审计日志的 detail（JSON 文本）转成一句给人看的说明。 */
export function auditDetailText(action: string, detail: string | null): string {
  let d: Record<string, unknown> = {}
  try {
    d = detail ? (JSON.parse(detail) as Record<string, unknown>) : {}
  } catch {
    return detail ?? ''
  }
  const text = (key: string) => (d[key] == null ? '' : String(d[key]))
  switch (action) {
    case 'APPLICATION_APPROVE':
      return `分配「${text('planName')}」至 ${formatDate(text('planExpireAt'))}，生成 shopCode：${text('shopCode')}，子商户号 ${text('wxSubMchid')}`
    case 'APPLICATION_REJECT':
      return `原因：${text('reason')}`
    case 'APPLICATION_RESUBMIT':
      return `上次驳回原因：${text('previousRejectReason')}`
    case 'MERCHANT_SUSPEND':
      return text('reason') ? `原因：${text('reason')}` : '未填写原因'
    case 'MERCHANT_CHANGE_PLAN':
      return `由「${text('fromPlanName') || '无'}」（至 ${formatDate(text('fromPlanExpireAt'))}）调整为「${text('toPlanName')}」（至 ${formatDate(text('toPlanExpireAt'))}，上限 ${text('toMaxStores')} 店 / ${text('toMaxProducts')} 商品）`
    default:
      return ''
  }
}

/** 套餐到期时商户后台顶部的提示；没到期返回空字符串。 */
export function planExpiredNotice(shop: { planExpired: boolean; planExpireAt: string | null; planName: string | null }): string {
  if (!shop.planExpired) {
    return ''
  }
  const date = shop.planExpireAt ? shop.planExpireAt.slice(0, 10) : ''
  const plan = shop.planName ? `「${shop.planName}」` : ''
  return `套餐${plan}已${date ? `于 ${date} ` : ''}到期，商城已暂停营业，请联系平台续期。续期后立即恢复。`
}
