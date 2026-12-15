import type { BusinessHours, MallLocationItem } from '@/types/store'

const SELECTED_STORE_PREFIX = 'mall.store.'

export function formatDistance(meters: number | null | undefined): string {
  if (meters == null || Number.isNaN(meters)) return ''
  if (meters < 1000) {
    return `${Math.round(meters)}m`
  }
  return `${(meters / 1000).toFixed(1)}km`
}

export function formatFullAddress(
  loc: Pick<MallLocationItem, 'provinceName' | 'cityName' | 'districtName' | 'address'>,
): string {
  const parts = [loc.provinceName, loc.cityName, loc.districtName, loc.address].filter(
    (p): p is string => Boolean(p && p.trim()),
  )
  return parts.length > 0 ? parts.join('') : '地址待补充'
}

export function formatBusinessHours(hours: BusinessHours[]): string {
  if (!hours || hours.length === 0) return '营业时间待补充'
  const first = hours[0]
  const open = first.open.slice(0, 5)
  const close = first.close.slice(0, 5)
  return `${open} - ${close}`
}

/** 构造「在高德地图中打开」外部链接（C 端不嵌地图，直接跳转高德 URI）。 */
export function buildAmapNavUrl(
  loc: Pick<MallLocationItem, 'lat' | 'lng' | 'name'>,
): string | null {
  if (loc.lat == null || loc.lng == null) return null
  const position = `${loc.lng},${loc.lat}`
  return `https://uri.amap.com/marker?position=${encodeURIComponent(position)}&name=${encodeURIComponent(loc.name)}`
}

export function getSelectedStoreId(shopCode: string): string | null {
  try {
    return localStorage.getItem(`${SELECTED_STORE_PREFIX}${shopCode}`)
  } catch {
    return null
  }
}

export function setSelectedStoreId(shopCode: string, storeId: string | null): void {
  try {
    if (storeId == null) localStorage.removeItem(`${SELECTED_STORE_PREFIX}${shopCode}`)
    else localStorage.setItem(`${SELECTED_STORE_PREFIX}${shopCode}`, storeId)
  } catch {
    // 忽略隐私模式等存储异常
  }
}
