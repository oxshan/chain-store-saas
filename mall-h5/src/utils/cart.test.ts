import { describe, expect, it } from 'vitest'
import type { Cart, CartItem } from '@/types/cart'
import type { FulfillmentType, MallSku } from '@/types/mall'
import { cartAddition, checkoutChoices, checkoutSelection, maxQty, reasons } from './cart'

const sku: MallSku = {
  skuId: '101', hqSkuId: '100', specText: '6寸', imageKey: null, price: 19800,
  originalPrice: 21800, availableStock: 1000, soldOut: false, onSale: true,
  options: [
    { id: '31', name: '数字蜡烛', type: 'SELECT', required: true, choices: ['一根', '两根'] },
    { id: '32', name: '贺卡', type: 'TEXT', required: false, choices: [] },
  ],
}

describe('商品加购', () => {
  it('只提交当前 SKU 的选项与总部 ID，去首尾空格并略过可选空项', () => {
    expect(cartAddition(sku, 999, { 31: ' 一根 ', 32: ' ', 33: '上一规格' })).toEqual({
      hqSkuId: '100', qty: 999, options: [{ optionId: '31', value: '一根' }],
    })
    expect(cartAddition(sku, 1, { 31: '一根', 32: ' 好 ' })).toMatchObject({
      options: [{ optionId: '31', value: '一根' }, { optionId: '32', value: '好' }],
    })
  })

  it('拒绝非法选项、超过 10 项或 200 字、重复项与缺少必填项', () => {
    const values = { 31: '两根', 32: '好'.repeat(200) }
    expect(cartAddition(sku, 1, values)).toHaveProperty('options')
    for (const value of ['', '三根']) expect(cartAddition(sku, 1, { 31: value })).toMatch('数字蜡烛')
    expect(cartAddition(sku, 1, { ...values, 32: values[32] + '呀' })).toMatch('200')
    expect(cartAddition({ ...sku, options: [...sku.options, ...sku.options] }, 1, values)).toMatch('重复')
    const options = Array.from({ length: 11 }, (_, index) => ({ ...sku.options[1], id: String(index), required: true }))
    expect(cartAddition({ ...sku, options }, 1, {})).toMatch('贺卡')
    expect(cartAddition({ ...sku, options }, 1, Object.fromEntries(options.map(entry => [entry.id, '字'])))).toMatch('10')
  })

  it('库存为零、超库存、超过 999 或非正整数均不可加购', () => {
    expect([0, 1, 998, 999, 1000, null].map(maxQty)).toEqual([0, 1, 998, 999, 999, 999])
    for (const qty of [0, -1, 1.1, 1000]) expect(cartAddition(sku, qty, { 31: '一根' })).toMatch('数量')
    expect(cartAddition({ ...sku, availableStock: 1 }, 2, { 31: '一根' })).toMatch('数量')
    expect(cartAddition({ ...sku, soldOut: true }, 1, {})).toMatch('不可售')
  })
})

function line(id: string, fulfillmentType: FulfillmentType): CartItem {
  return {
    id, hqProductId: '200', hqSkuId: '300', title: '蛋糕', price: 2800, availableStock: 2,
    selected: true, qty: 1, mainImageUrl: null, specText: null, invalidReason: null, options: [], fulfillmentType,
  }
}

function fixture(): Cart {
  const selected = [line('10', 'EXPRESS_ONLY'), line('20', 'PICKUP_ONLY'), line('30', 'BOTH')]
  return {
    storeId: '11', selectedQty: 3, selectedAmount: 8400, allSelected: false, fulfillmentConflict: true,
    validItems: [...selected, { ...line('40', 'BOTH'), selected: false }],
    invalidItems: [{ ...line('50', 'BOTH'), title: null, price: null, invalidReason: 'NOT_AVAILABLE' }],
    groups: selected.map(item => ({
      fulfillmentType: item.fulfillmentType!, itemIds: [item.id], selectedQty: 1, selectedAmount: 2800,
    })),
  }
}

describe('结算选择', () => {
  it('无冲突只输出勾选有效行，库存不足时仍可见但不能结算', () => {
    const cart = fixture()
    cart.validItems[1].selected = false
    Object.assign(cart, { fulfillmentConflict: false, groups: [], selectedQty: 2, selectedAmount: 5600 })
    const choices = checkoutChoices(cart)
    expect(choices).toHaveLength(1)
    expect(checkoutSelection('cake', cart.storeId, choices[0])).toEqual({
      shopCode: 'cake', storeId: '11', itemIds: ['10', '30'], fulfillmentType: null,
    })
    cart.validItems[0].qty = 3
    expect(checkoutSelection('cake', cart.storeId, checkoutChoices(cart)[0])).toBeNull()
    cart.validItems = []
    expect(checkoutChoices(cart)).toEqual([])
    expect(Object.keys(reasons).sort()).toEqual(['NOT_AVAILABLE', 'OFF_SHELF', 'OPTIONS_CHANGED', 'OUT_OF_STOCK'])
  })

  it('严格沿用服务端组顺序、件数、金额和行 ID，BOTH 仅一次', () => {
    const cart = fixture()
    cart.groups.reverse()
    const choices = checkoutChoices(cart)
    expect(choices.map(group => group.items.map(item => item.id))).toEqual([['30'], ['20'], ['10']])
    expect(choices.map(({ fulfillmentType, selectedQty, selectedAmount }) =>
      ({ fulfillmentType, selectedQty, selectedAmount }))).toMatchObject(cart.groups.map(group => ({
      fulfillmentType: group.fulfillmentType, selectedQty: group.selectedQty, selectedAmount: group.selectedAmount,
    })))
    expect(checkoutSelection('cake', '11', choices[0])).toEqual({
      shopCode: 'cake', storeId: '11', itemIds: ['30'], fulfillmentType: 'BOTH',
    })
  })

  it.each([[], ['10', '30'], ['10', '10'], ['20'], ['40'], ['50'], ['99']])('拒绝缺失、重复、错组、未选及失效行 %j', (...ids) => {
    const cart = fixture()
    cart.groups[0].itemIds = ids
    expect(checkoutChoices(cart)).toEqual([])
  })
})
