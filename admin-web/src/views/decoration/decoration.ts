import type { HomeConfigSaveRequest } from '@/types/decoration'

export const MAX_BANNERS = 10
export const MAX_CATEGORY_ENTRIES = 12
export const MAX_PRODUCT_GROUPS = 10
export const MAX_PRODUCTS_PER_GROUP = 50

const NUMERIC_ID = /^[1-9][0-9]{0,18}$/

/** 判断跳转 URL 是否安全：仅允许 http://、https:// 或站内单斜杠相对路径，禁止 javascript: / // 等。 */
export function isSafeBannerUrl(raw: string): boolean {
  const url = raw.trim()
  if (!url || /[\s\x00-\x1f\x7f]/.test(url)) return false
  if (url.startsWith('/')) {
    return !url.startsWith('//') && !url.startsWith('/\\')
  }
  const lower = url.toLowerCase()
  if (!lower.startsWith('http://') && !lower.startsWith('https://')) {
    return false
  }
  try {
    const parsed = new URL(url)
    return Boolean(parsed.hostname)
  } catch {
    return false
  }
}

/** 移动数组元素（返回新数组，不修改原数组）。 */
export function moveItem<T>(list: T[], index: number, delta: -1 | 1): T[] {
  const target = index + delta
  if (index < 0 || index >= list.length || target < 0 || target >= list.length) {
    return [...list]
  }
  const copy = [...list]
  const current = copy[index]
  const swapped = copy[target]
  if (current === undefined || swapped === undefined) return copy
  copy[index] = swapped
  copy[target] = current
  return copy
}

/** 解析逗号 / 空格 / 换行分隔的商品 ID 字符串，去重并保留顺序。 */
export function parseProductIds(raw: string): string[] {
  const seen = new Set<string>()
  const result: string[] = []
  for (const part of raw.split(/[\s,，]+/)) {
    const trimmed = part.trim()
    if (trimmed && !seen.has(trimmed)) {
      seen.add(trimmed)
      result.push(trimmed)
    }
  }
  return result
}

/** 前端提交前校验，返回第一条中文错误提示；无误返回 null。 */
export function validateDecorationForm(form: HomeConfigSaveRequest): string | null {
  if (form.banners.length > MAX_BANNERS) {
    return `轮播图最多配置 ${MAX_BANNERS} 张`
  }
  for (let i = 0; i < form.banners.length; i++) {
    const b = form.banners[i]
    if (!b) continue
    if (!b.imageKey.trim()) {
      return `第 ${i + 1} 张轮播图缺少图片地址`
    }
    const type = b.link?.type ?? 'NONE'
    if (type === 'PRODUCT' && !NUMERIC_ID.test((b.link.id ?? '').trim())) {
      return `第 ${i + 1} 张轮播图的跳转商品 ID 必须为数字`
    }
    if (type === 'CATEGORY' && !NUMERIC_ID.test((b.link.id ?? '').trim())) {
      return `第 ${i + 1} 张轮播图的跳转分类 ID 必须为数字`
    }
    if (type === 'URL' && !isSafeBannerUrl(b.link.url ?? '')) {
      return `第 ${i + 1} 张轮播图的跳转链接不合法（仅允许 http://、https:// 或站内路径）`
    }
  }
  if (form.categoryEntries.length > MAX_CATEGORY_ENTRIES) {
    return `首页分类入口最多配置 ${MAX_CATEGORY_ENTRIES} 个`
  }
  for (let i = 0; i < form.categoryEntries.length; i++) {
    const c = form.categoryEntries[i]
    if (!c) continue
    if (!NUMERIC_ID.test(c.categoryId.trim())) {
      return `第 ${i + 1} 个分类入口的分类 ID 必须为数字`
    }
  }
  if (form.notice && form.notice.trim().length > 255) {
    return '店铺公告不能超过 255 字'
  }
  if (form.productGroups.length > MAX_PRODUCT_GROUPS) {
    return `首页商品分组最多配置 ${MAX_PRODUCT_GROUPS} 个`
  }
  for (let i = 0; i < form.productGroups.length; i++) {
    const g = form.productGroups[i]
    if (!g) continue
    if (!g.title.trim()) {
      return `第 ${i + 1} 个商品分组标题不能为空`
    }
    if (g.hqProductIds.length > MAX_PRODUCTS_PER_GROUP) {
      return `「${g.title}」分组最多选择 ${MAX_PRODUCTS_PER_GROUP} 件商品`
    }
    for (const pid of g.hqProductIds) {
      if (!NUMERIC_ID.test(pid.trim())) {
        return `「${g.title}」分组包含非数字的商品 ID：${pid}`
      }
    }
  }
  return null
}
