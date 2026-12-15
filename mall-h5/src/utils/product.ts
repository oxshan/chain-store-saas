import type { FulfillmentType, MallSku } from '@/types/product'

// 商品展示用的纯函数。

/** 价格（分）→ 展示：整元不带小数，`19800` → `198`，`1990` → `19.9`，`1999` → `19.99` */
export function priceText(fen: number): string {
  const yuan = fen / 100
  return Number.isInteger(yuan) ? String(yuan) : String(Number(yuan.toFixed(2)))
}

export const FULFILLMENT_TAG: Record<FulfillmentType, string> = {
  EXPRESS_ONLY: '仅快递',
  PICKUP_ONLY: '仅自提',
  BOTH: '快递/自提',
}

export function presaleNotice(minutes: number): string {
  if (minutes <= 0) {
    return ''
  }
  if (minutes % 1440 === 0) {
    return `需提前 ${minutes / 1440} 天预订`
  }
  if (minutes % 60 === 0) {
    return `需提前 ${minutes / 60} 小时预订`
  }
  return `需提前 ${minutes} 分钟预订`
}

/** 按已选规格找 SKU；规格没选全时为 null。 */
export function findSku(skus: MallSku[], selected: Record<string, string>, specNames: string[]): MallSku | null {
  if (specNames.some((name) => !selected[name])) {
    return null
  }
  return skus.find((sku) => specNames.every((name) => sku.spec[name] === selected[name])) ?? null
}

/**
 * 某个规格值在当前其他选择下是否还能买（存在在售的 SKU）。用来把选不了的规格值置灰。
 */
export function valueAvailable(skus: MallSku[], selected: Record<string, string>, name: string, value: string): boolean {
  return skus.some(
    (sku) => sku.onSale && sku.spec[name] === value
      && Object.entries(selected).every(([k, v]) => k === name || !v || sku.spec[k] === v),
  )
}

/** 默认选中最便宜的在售 SKU 的规格。 */
export function defaultSelection(skus: MallSku[]): Record<string, string> {
  const onSale = skus.filter((s) => s.onSale)
  if (onSale.length === 0) {
    return {}
  }
  const cheapest = onSale.reduce((a, b) => (b.price < a.price ? b : a))
  return { ...cheapest.spec }
}
