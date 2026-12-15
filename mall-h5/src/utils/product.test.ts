import { describe, expect, it } from 'vitest'
import type { MallSku } from '@/types/product'
import { defaultSelection, findSku, presaleNotice, priceText, valueAvailable } from './product'

const sku = (id: string, size: string, flavor: string, price: number, onSale = true): MallSku => ({
  hqSkuId: id, skuId: id, spec: { 尺寸: size, 口味: flavor }, specText: `${size} / ${flavor}`, price, originalPrice: 0, onSale,
})

const skus = [sku('1', '6寸', '海盐', 19800), sku('2', '6寸', '红茶', 20800), sku('3', '8寸', '海盐', 26800, false)]
const names = ['尺寸', '口味']

describe('商品展示', () => {
  it('价格', () => {
    expect(priceText(19800)).toBe('198')
    expect(priceText(1990)).toBe('19.9')
    expect(priceText(1999)).toBe('19.99')
    expect(priceText(1)).toBe('0.01')
  })

  it('提前预订提示', () => {
    expect(presaleNotice(0)).toBe('')
    expect(presaleNotice(240)).toBe('需提前 4 小时预订')
    expect(presaleNotice(1440)).toBe('需提前 1 天预订')
  })

  it('按规格找 SKU', () => {
    expect(findSku(skus, { 尺寸: '6寸', 口味: '红茶' }, names)?.hqSkuId).toBe('2')
    expect(findSku(skus, { 尺寸: '6寸' }, names)).toBeNull()
    expect(findSku([sku('9', '', '', 100)].map((s) => ({ ...s, spec: {} })), {}, [])?.hqSkuId).toBe('9')
  })

  it('选不了的规格值置灰', () => {
    expect(valueAvailable(skus, { 尺寸: '6寸', 口味: '海盐' }, '尺寸', '8寸')).toBe(false)
    expect(valueAvailable(skus, { 尺寸: '6寸' }, '口味', '红茶')).toBe(true)
    expect(valueAvailable(skus, { 尺寸: '8寸' }, '口味', '海盐')).toBe(false)
  })

  it('默认选中最便宜的在售规格', () => {
    expect(defaultSelection(skus)).toEqual({ 尺寸: '6寸', 口味: '海盐' })
    expect(defaultSelection([sku('3', '8寸', '海盐', 100, false)])).toEqual({})
  })
})
