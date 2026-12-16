import type { Cart, CartAddition, CartItem } from '@/types/cart'
import type { FulfillmentType, MallSku } from '@/types/mall'

export const reasons = {
  NOT_AVAILABLE: '当前门店不售',
  OFF_SHELF: '商品已下架',
  OUT_OF_STOCK: '当前门店已售罄',
  OPTIONS_CHANGED: '加购项已变更，请重新选择',
}

export const fulfillmentNames = {
  EXPRESS_ONLY: '仅快递',
  PICKUP_ONLY: '仅自提',
  BOTH: '快递/自提',
}

export function maxQty(stock: number | null) {
  return Math.min(999, stock ?? 999)
}

export function cartAddition(sku: MallSku, qty: number, values: Record<string, string>): CartAddition | string {
  if (sku.soldOut || !sku.onSale) return '当前规格不可售，请选择其他规格'
  const max = maxQty(sku.availableStock)
  if (!Number.isInteger(qty) || qty < 1 || qty > max) return '购买数量超出可售范围'
  const options: CartAddition['options'] = []
  for (const option of sku.options) {
    const value = values[option.id]?.trim()
    if (!value && !option.required) continue
    if (!value || (option.type === 'SELECT' && !option.choices.includes(value))) {
      return `请填写或选择「${option.name}」`
    }
    if (value.length > 200) return `「${option.name}」不能超过 200 个字符`
    if (options.some(entry => entry.optionId === option.id)) return '加购项重复，请刷新商品'
    options.push({ optionId: option.id, value })
  }
  if (options.length > 10) return '最多选择 10 个加购项'
  return { hqSkuId: sku.hqSkuId, qty, options }
}

export interface CartSelection {
  shopCode: string
  storeId: string
  itemIds: string[]
  fulfillmentType: FulfillmentType | null
}

export function checkoutChoices(cart: Cart) {
  const selected = cart.validItems.filter(item => item.selected)
  if (!selected.length || !cart.selectedQty) return []
  if (!cart.fulfillmentConflict) {
    return [{ fulfillmentType: null, items: selected, selectedQty: cart.selectedQty, selectedAmount: cart.selectedAmount }]
  }
  const remaining = new Map(selected.map(item => [item.id, item]))
  const seen = new Set<FulfillmentType>()
  const choices = []
  for (const group of cart.groups) {
    if (!group.itemIds.length || seen.has(group.fulfillmentType)) return []
    seen.add(group.fulfillmentType)
    const items: CartItem[] = []
    for (const id of group.itemIds) {
      const item = remaining.get(id)
      if (!item || item.fulfillmentType !== group.fulfillmentType) return []
      items.push(item)
      remaining.delete(id)
    }
    choices.push({ ...group, items })
  }
  return remaining.size || !seen.has('EXPRESS_ONLY') || !seen.has('PICKUP_ONLY') ? [] : choices
}

export function checkoutSelection(
  shopCode: string,
  storeId: string,
  choice: ReturnType<typeof checkoutChoices>[number],
): CartSelection | null {
  if (choice.items.some(item => item.qty < 1 || item.qty > maxQty(item.availableStock))) return null
  return { shopCode, storeId, itemIds: choice.items.map(item => item.id), fulfillmentType: choice.fulfillmentType }
}
