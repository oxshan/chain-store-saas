import type { StockBizType } from '@/types/inventory'

export const STOCK_BIZ_TYPE_LABEL: Record<StockBizType, string> = {
  ORDER_DEDUCT: '下单扣减',
  ORDER_CANCEL_RETURN: '取消回补',
  REFUND_RETURN: '退款回补',
  MANUAL_IN: '手工入库',
  MANUAL_OUT: '手工出库',
}

export const STOCK_BIZ_TYPE_TAG: Record<StockBizType, 'primary' | 'success' | 'warning' | 'danger' | 'info'> = {
  ORDER_DEDUCT: 'info',
  ORDER_CANCEL_RETURN: 'primary',
  REFUND_RETURN: 'primary',
  MANUAL_IN: 'success',
  MANUAL_OUT: 'warning',
}

export function formatChangeQty(qty: number): string {
  if (qty > 0) {
    return `+${qty}`
  }
  return String(qty)
}

export function isPositiveId(value: string): boolean {
  return /^[1-9]\d*$/.test(value.trim())
}

function firstQueryValue(raw: unknown): string {
  const value = Array.isArray(raw) ? raw[0] : raw
  return typeof value === 'string' ? value.trim() : ''
}

/** 从路由 query 初始化库存列表筛选（如从概况首页「库存预警」跳转携带 lowStockOnly=true）。 */
export function resolveStockFiltersFromQuery(
  query: Record<string, unknown>,
  fallbackLocationId: string,
  allowedStoreIds: string[],
): { locationId: string; skuId: string; lowStockOnly: boolean } {
  const rawLocationId = firstQueryValue(query.locationId)
  const locationId =
    rawLocationId && (allowedStoreIds.length === 0 || allowedStoreIds.includes(rawLocationId))
      ? rawLocationId
      : fallbackLocationId
  const skuId = firstQueryValue(query.skuId)
  const rawLowStock = firstQueryValue(query.lowStockOnly)
  const lowStockOnly = rawLowStock === 'true' || rawLowStock === '1'
  return { locationId, skuId, lowStockOnly }
}

export interface AdjustFormModel {
  locationId: string
  skuId: string
  bizType: 'MANUAL_IN' | 'MANUAL_OUT'
  quantity: number | null
  reason: string
  bizNo: string
}

export function validateAdjustForm(form: AdjustFormModel, currentAvailable?: number): string | null {
  if (!form.locationId.trim()) {
    return '请选择库存点'
  }
  if (!isPositiveId(form.skuId)) {
    return 'SKU ID 必须为正整数'
  }
  if (form.quantity === null || !Number.isInteger(form.quantity) || form.quantity < 1) {
    return '数量必须为大于 0 的整数'
  }
  if (form.bizType === 'MANUAL_OUT' && currentAvailable !== undefined && form.quantity > currentAvailable) {
    return `出库数量不能超过当前可售库存（${currentAvailable}）`
  }
  if (!form.reason.trim()) {
    return '请填写变动原因'
  }
  if (form.reason.trim().length > 255) {
    return '变动原因不能超过 255 字符'
  }
  if (form.bizNo.trim().length > 64) {
    return '手工单号不能超过 64 字符'
  }
  return null
}

export interface BatchInitRowModel {
  locationId: string
  skuId: string
  quantity: number | null
  warnThreshold: number | null
}

export function validateBatchInitRows(rows: BatchInitRowModel[]): string | null {
  if (rows.length === 0) {
    return '请至少添加一条录入明细'
  }
  if (rows.length > 200) {
    return '单次最多录入 200 条'
  }
  const seen = new Set<string>()
  for (let i = 0; i < rows.length; i++) {
    const row = rows[i]
    const rowNo = i + 1
    if (!row.locationId.trim()) {
      return `第 ${rowNo} 行请选择库存点`
    }
    if (!isPositiveId(row.skuId)) {
      return `第 ${rowNo} 行 SKU ID 必须为正整数`
    }
    if (row.quantity === null || !Number.isInteger(row.quantity) || row.quantity < 1) {
      return `第 ${rowNo} 行初始数量必须大于 0`
    }
    if (row.warnThreshold !== null && (!Number.isInteger(row.warnThreshold) || row.warnThreshold < 0)) {
      return `第 ${rowNo} 行预警值不能为负数`
    }
    const key = `${row.locationId.trim()}:${row.skuId.trim()}`
    if (seen.has(key)) {
      return `第 ${rowNo} 行存在重复的库存点与 SKU 组合`
    }
    seen.add(key)
  }
  return null
}

export function validateWarnThreshold(locationId: string, skuId: string, warnThreshold: number | null): string | null {
  if (!locationId.trim()) {
    return '请选择库存点'
  }
  if (!isPositiveId(skuId)) {
    return 'SKU ID 必须为正整数'
  }
  if (warnThreshold === null || !Number.isInteger(warnThreshold) || warnThreshold < 0) {
    return '预警值必须为不小于 0 的整数'
  }
  return null
}
