import type { CartAddition, CartItem } from '@/types/cart'
import type { FulfillmentType, MallShopSummary } from '@/types/mall'
import type { PreviewCoupon, PreviewGroup, PreviewRequest } from '@/types/order-preview'
import type { CartSelection } from './cart'
import { shanghaiTime } from './pickup'

export type Delivery = PreviewRequest['fulfillmentType']
export function validOrderId(value: unknown): value is string {
  return typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value) &&
    (value.length < 19 || value <= '9223372036854775807')
}

type ProductLine = Pick<CartItem, 'title' | 'mainImageUrl' | 'specText' | 'qty'> & { extras?: string }
export type OrderSource = { lines: ProductLine[]; restriction: FulfillmentType } & (
  | { kind: 'cart'; ids: string[] }
  | { kind: 'direct'; items: CartAddition[] }
)
export interface Checkout {
  shop: Pick<MallShopSummary, 'shopCode' | 'name' | 'expressEnabled' | 'pickupEnabled'>
  storeId: string
  source: OrderSource
}

export function supports(restriction: FulfillmentType, mode: Delivery) {
  return restriction === 'BOTH' || restriction === `${mode}_ONLY`
}

export function couponAvailable(coupon: PreviewCoupon, now = Date.now()) {
  return coupon.usable && shanghaiTime(coupon.validStart) <= now && now < shanghaiTime(coupon.validEnd)
}

export function cartSource(
  selection: CartSelection,
  validItems: (ProductLine & Pick<CartItem, 'id' | 'selected' | 'fulfillmentType' | 'options'>)[],
): OrderSource | null {
  const ids = selection.itemIds
  if (!ids.length || new Set(ids).size !== ids.length) return null
  const available = new Map(validItems.map(item => [item.id, item]))
  const lines: ProductLine[] = []
  let restriction = selection.fulfillmentType ?? 'BOTH'
  for (const id of ids) {
    const item = available.get(id)
    if (!item?.selected || !item.fulfillmentType) return null
    if (item.fulfillmentType !== 'BOTH') {
      if (restriction !== 'BOTH' && restriction !== item.fulfillmentType) return null
      restriction = item.fulfillmentType
    }
    const { title, mainImageUrl, specText, qty, options } = item
    lines.push({ title, mainImageUrl, specText, qty, extras: options.map(option => option.value).join(' · ') })
  }
  return { kind: 'cart', ids: [...ids], lines, restriction }
}

export function groupSources(source: OrderSource, groups: PreviewGroup[]): OrderSource[] {
  const seen = new Set<number>()
  const restrictions = new Set<FulfillmentType>()
  const choices: OrderSource[] = []
  for (const { itemIndexes, itemIds, fulfillmentType: restriction, selectedQty, selectedAmount } of groups) {
    if (!Array.isArray(itemIndexes) || !Array.isArray(itemIds) || !itemIndexes.length || restrictions.has(restriction) ||
      !Number.isSafeInteger(selectedQty) || selectedQty < 1 || !Number.isSafeInteger(selectedAmount) || selectedAmount < 0 ||
      !['EXPRESS_ONLY', 'PICKUP_ONLY', 'BOTH'].includes(restriction)) return []
    restrictions.add(restriction)
    for (const index of itemIndexes) {
      if (!Number.isInteger(index) || !source.lines[index] || seen.has(index)) return []
      seen.add(index)
    }
    const lines = itemIndexes.map(index => source.lines[index])
    if (source.kind === 'cart') {
      const ids = itemIndexes.map(index => source.ids[index])
      if (itemIds.length !== ids.length || ids.some(id => !itemIds.includes(id))) return []
      choices.push({ kind: 'cart', ids, restriction, lines })
    } else {
      if (itemIds.length) return []
      choices.push({ kind: 'direct', items: itemIndexes.map(index => source.items[index]), restriction, lines })
    }
  }
  return seen.size === source.lines.length && restrictions.has('EXPRESS_ONLY') && restrictions.has('PICKUP_ONLY')
    ? choices : []
}

export function previewRequest(
  source: OrderSource, storeId: string, fulfillmentType: Delivery, provinceCode?: string,
  memberCouponId?: string, requestedPoints?: number,
): PreviewRequest {
  return {
    storeId, fulfillmentType,
    ...(source.kind === 'cart' ? { cartItemIds: [...source.ids] } : {
      items: source.items.map(({ hqSkuId, qty, options }) => ({
        hqSkuId, qty, options: options.map(({ optionId, value }) => ({ optionId, value })),
      })),
    }),
    ...(fulfillmentType === 'EXPRESS' && provinceCode ? { provinceCode } : {}),
    ...(memberCouponId ? { memberCouponId } : {}),
    ...(requestedPoints ? { requestedPoints } : {}),
  }
}
