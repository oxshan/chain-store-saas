/** 校验店铺编码格式，防止路径遍历或跨店注入。 */
export function isValidShopCode(value: unknown): value is string {
  return typeof value === 'string' && /^[A-Za-z0-9_-]{1,64}$/.test(value)
}

/** 构造本店铺 05c 支付结果页站内相对路径。 */
export function buildPayResultPath(shopCode: string, payOrderId: string): string {
  return `/s/${encodeURIComponent(shopCode)}/orders/${encodeURIComponent(payOrderId)}/pay-result`
}

/**
 * 校验支付跳转地址协议安全性：
 * 仅允许安全 http:/https: 外链或单斜杠开头的站内相对路径，
 * 拦截 javascript:/data:/vbscript:/file:/协议相对 // 等非预期协议。
 */
export function isSafePayUrl(raw: unknown): raw is string {
  if (typeof raw !== 'string') return false
  const trimmed = raw.trim()
  if (!trimmed) return false
  // 禁止空白字符、反斜杠或控制字符（防止编码绕过与换行注入）
  if (/[\s\\\u0000-\u001f\u007f]/.test(trimmed)) return false
  if (trimmed.startsWith('/')) {
    return !trimmed.startsWith('//')
  }
  try {
    const parsed = new URL(trimmed)
    return parsed.protocol === 'http:' || parsed.protocol === 'https:'
  } catch {
    return false
  }
}

export type PayUrlNavigator = (url: string) => void

export function defaultNavigateToPayUrl(url: string): void {
  window.location.assign(url)
}

/**
 * 将 payUrl 中本店铺相对路径的 redirect_url 补全为当前站点的绝对 URL，
 * 以兼容跨源收银台（如微信支付 H5 与 mock-services/wechatpay 仅接受 http/https 绝对回跳地址）。
 */
export function resolvePayUrlRedirect(
  payUrl: string,
  shopCode: string,
  origin: string = typeof window !== 'undefined' ? window.location.origin : '',
): string {
  if (!isSafePayUrl(payUrl) || !isValidShopCode(shopCode) || !origin) return payUrl
  if (!/^https?:\/\//i.test(payUrl) || !/^https?:\/\//i.test(origin)) return payUrl
  try {
    const parsed = new URL(payUrl)
    const redirect = parsed.searchParams.get('redirect_url')
    const shopPrefix = `/s/${encodeURIComponent(shopCode)}`
    if (
      redirect &&
      redirect.startsWith(shopPrefix) &&
      (redirect.length === shopPrefix.length || ['/', '?', '#'].includes(redirect[shopPrefix.length])) &&
      !redirect.startsWith('//')
    ) {
      parsed.searchParams.set('redirect_url', `${origin.replace(/\/$/, '')}${redirect}`)
      return parsed.toString()
    }
    return payUrl
  } catch {
    return payUrl
  }
}

/** 分 → 固定两位小数元字符串（如 18800 → '188.00'，0 → '0.00'）。 */
export function formatFenFixed(fen: number | null | undefined): string {
  if (typeof fen !== 'number' || !Number.isFinite(fen)) return '0.00'
  return (fen / 100).toFixed(2)
}

/** 根据 ISO 截止时间计算剩余秒数（不足 1 秒按 1 秒计，已过或无效返回 0）。 */
export function calcRemainingSeconds(expiredAt: string | null | undefined, nowMs: number = Date.now()): number {
  if (!expiredAt) return 0
  const target = Date.parse(expiredAt)
  if (!Number.isFinite(target) || target <= nowMs) return 0
  return Math.ceil((target - nowMs) / 1000)
}

/** 剩余秒数格式化为 MM:SS（超过 1 小时显示 HH:MM:SS）。 */
export function formatCountdownMmSs(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(Number.isFinite(totalSeconds) ? totalSeconds : 0))
  const hours = Math.floor(safe / 3600)
  const minutes = Math.floor((safe % 3600) / 60)
  const seconds = safe % 60
  const mm = String(minutes).padStart(2, '0')
  const ss = String(seconds).padStart(2, '0')
  if (hours > 0) {
    return `${String(hours).padStart(2, '0')}:${mm}:${ss}`
  }
  return `${mm}:${ss}`
}

/** 格式化自提预约时段。 */
export function formatPickupSchedule(
  pickupDate: string | null | undefined,
  slotStart: string | null | undefined,
  slotEnd: string | null | undefined,
): string {
  const start = slotStart ? slotStart.slice(0, 5) : ''
  const end = slotEnd ? slotEnd.slice(0, 5) : ''
  const range = start && end ? `${start}–${end}` : start || end
  if (pickupDate && range) return `${pickupDate} ${range}`
  if (pickupDate) return pickupDate
  if (range) return range
  return '待门店确认'
}

/** 格式化快递预计发货提示。 */
export function formatExpectedShipDate(expectedShipDate: string | null | undefined): string {
  if (!expectedShipDate) return '商家将尽快为您安排发货'
  return `预计 ${expectedShipDate} 起陆续发货`
}
