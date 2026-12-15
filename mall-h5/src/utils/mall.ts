import type { BannerLink, BusinessHours } from '@/types/mall'

/** 分 → 元展示字符串（整数元不带 .00，带角分保留两位）。 */
export function formatFen(fen: number | null | undefined): string {
  if (fen == null || Number.isNaN(fen)) return '0'
  const yuan = fen / 100
  return fen % 100 === 0 ? String(yuan) : yuan.toFixed(2)
}

/** 距离（米）→ 人类可读文案。 */
export function formatDistance(meters: number | null | undefined): string {
  if (meters == null || meters < 0) return ''
  if (meters < 1000) return `${Math.round(meters)}m`
  return `${(meters / 1000).toFixed(1)}km`
}

/** 营业时间摘要（取今日或首条）。 */
export function formatBusinessHours(hours: BusinessHours[] | null | undefined, weekday?: number): string {
  if (!hours || hours.length === 0) return '营业时间以门店公告为准'
  const day = weekday ?? (new Date().getDay() === 0 ? 7 : new Date().getDay())
  const matched = hours.find((h) => h.weekday === day) ?? hours[0]
  return matched ? `${matched.open.slice(0, 5)} - ${matched.close.slice(0, 5)}` : '营业时间以门店公告为准'
}

/** 构建「在高德地图中打开」安全外链（无坐标返回 null）。 */
export function buildAmapUrl(store: {
  lat: number | null
  lng: number | null
  name: string
  amapUri?: string | null
}): string | null {
  if (store.amapUri && /^https:\/\/uri\.amap\.com\//.test(store.amapUri)) {
    return store.amapUri
  }
  if (store.lat == null || store.lng == null) return null
  return `https://uri.amap.com/marker?position=${store.lng},${store.lat}&name=${encodeURIComponent(store.name)}`
}

/** 校验轮播图外部 URL 是否安全。 */
export function isSafeExternalUrl(raw: string | null | undefined): boolean {
  if (!raw) return false
  const trimmed = raw.trim()
  if (/[\s\\]/.test(trimmed)) return false
  return /^https?:\/\//i.test(trimmed) || (trimmed.startsWith('/') && !trimmed.startsWith('//'))
}

export type BannerAction =
  | { kind: 'none' }
  | { kind: 'product'; hqProductId: string }
  | { kind: 'category'; categoryId: string }
  | { kind: 'internal'; path: string }
  | { kind: 'external'; url: string }

/** 解析轮播图点击动作，过滤不安全链接。 */
export function resolveBannerAction(link?: BannerLink | null): BannerAction {
  if (!link || link.type === 'NONE') return { kind: 'none' }
  if (link.type === 'PRODUCT' && link.id) return { kind: 'product', hqProductId: link.id }
  if (link.type === 'CATEGORY' && link.id) return { kind: 'category', categoryId: link.id }
  if (link.type === 'URL' && isSafeExternalUrl(link.url)) {
    const url = link.url!.trim()
    return url.startsWith('/') ? { kind: 'internal', path: url } : { kind: 'external', url }
  }
  return { kind: 'none' }
}
