import type { MallOrderTab, OrderFulfillmentType, OrderStatus } from '@/types/order'
import type { StaffRole } from '@/types/staff'

export const MALL_ORDER_TABS: readonly { key: MallOrderTab; label: string }[] = [
  { key: 'ALL', label: '全部' },
  { key: 'PENDING_PAY', label: '待支付' },
  { key: 'PENDING_SHIP', label: '待发货' },
  { key: 'PENDING_PICKUP', label: '待自提' },
  { key: 'PENDING_RECEIVE', label: '待收货' },
  { key: 'COMPLETED', label: '已完成' },
]

export function isValidMallOrderTab(value: unknown): value is MallOrderTab {
  return typeof value === 'string' && MALL_ORDER_TABS.some((item) => item.key === value)
}

/** 按订单状态与履约方式输出 C 端状态文案。 */
export function orderStatusLabel(status: OrderStatus, fulfillmentType: OrderFulfillmentType): string {
  switch (status) {
    case 'CREATED':
      return '待支付'
    case 'PAID':
      return fulfillmentType === 'PICKUP' ? '待自提' : '待发货'
    case 'SHIPPED':
      return '待收货'
    case 'RECEIVED':
      return '已收货'
    case 'COMPLETED':
      return '已完成'
    case 'CANCELED':
      return '已取消'
    case 'CLOSED':
      return '已关闭'
    default:
      return status
  }
}

/** 订单详情顶部主标题。 */
export function orderDetailHeadline(status: OrderStatus, fulfillmentType: OrderFulfillmentType): string {
  switch (status) {
    case 'CREATED':
      return '待支付 · 请尽快完成付款'
    case 'PAID':
      return fulfillmentType === 'PICKUP' ? '待自提 · 请到店核销取货' : '待发货 · 商家正在备货'
    case 'SHIPPED':
      return '已发货 · 物流轨迹实时更新'
    case 'RECEIVED':
      return '已收货 · 感谢您的信任'
    case 'COMPLETED':
      return fulfillmentType === 'PICKUP' ? '已完成 · 自提核销完成' : '已完成 · 交易成功'
    case 'CANCELED':
      return '已取消'
    case 'CLOSED':
      return '已关闭'
    default:
      return status
  }
}

/** 终态订单允许买家软删除。 */
export function isTerminalOrderStatus(status: OrderStatus): boolean {
  return status === 'COMPLETED' || status === 'CANCELED' || status === 'CLOSED'
}

/** 12 位核销码按 4-4-4 分组展示，例如 8492 6105 3318。 */
export function formatPickupCode(code: string | null | undefined): string {
  if (!code) return ''
  const digits = code.replace(/\s+/g, '')
  return digits.replace(/(.{4})(?=.)/g, '$1 ').trim()
}

/** 清洗并提取最多 12 位数字核销码。 */
export function normalizePickupCode(input: string): string {
  return input.replace(/\D/g, '').slice(0, 12)
}

/** 从扫码内容或手工输入中提取 12 位核销码（兼容纯 12 位数字或包含 12 位连续数字的二维码载荷）。 */
export function extractPickupCodeFromScan(raw: string): string | null {
  const trimmed = raw.trim()
  if (!trimmed) return null
  const exact = trimmed.replace(/\s+/g, '')
  if (/^\d{12}$/.test(exact)) return exact
  const match = trimmed.match(/(?<!\d)(\d{12})(?!\d)/)
  return match ? match[1] : null
}

/** ISO 时间格式化为 YYYY-MM-DD HH:mm:ss（保留北京时间显示，不依赖运行环境时区）。 */
export function formatDateTime(iso: string | null | undefined, withSeconds = true): string {
  if (!iso) return ''
  const m = iso.match(/^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})(?::(\d{2}))?/)
  if (!m) return iso
  return withSeconds && m[3] ? `${m[1]} ${m[2]}:${m[3]}` : `${m[1]} ${m[2]}`
}

/** 提取 HH:mm 时间段。 */
export function formatTimeOnly(iso: string | null | undefined): string {
  if (!iso) return ''
  const m = iso.match(/T(\d{2}:\d{2})/)
  return m ? m[1] : iso
}

/** 获取 Asia/Shanghai 当天日期字符串 YYYY-MM-DD。 */
export function formatTodayShanghai(now: Date = new Date()): string {
  const shanghaiMs = now.getTime() + 8 * 60 * 60 * 1000
  const d = new Date(shanghaiMs)
  const y = d.getUTCFullYear()
  const m = String(d.getUTCMonth() + 1).padStart(2, '0')
  const day = String(d.getUTCDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}

/** 获取 MM-DD 简写日期。 */
export function formatMonthDay(dateStr: string): string {
  const m = dateStr.match(/^\d{4}-(\d{2}-\d{2})/)
  return m ? m[1] : dateStr
}

/** 员工角色中文文案。 */
export function staffRoleLabel(role: StaffRole): string {
  switch (role) {
    case 'OWNER':
      return '老板'
    case 'ADMIN':
      return '管理员'
    case 'MANAGER':
      return '店长'
    case 'CLERK':
      return '店员'
    default:
      return role
  }
}

/** 复制文本到剪贴板（含降级方案）。 */
export async function copyText(text: string): Promise<boolean> {
  if (!text) return false
  try {
    if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
      return true
    }
  } catch {
    // fallback below
  }
  if (typeof document === 'undefined') return false
  try {
    const textarea = document.createElement('textarea')
    textarea.value = text
    textarea.style.position = 'fixed'
    textarea.style.opacity = '0'
    document.body.appendChild(textarea)
    textarea.select()
    const ok = document.execCommand('copy')
    textarea.remove()
    return ok
  } catch {
    return false
  }
}
