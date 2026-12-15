import { describe, expect, it } from 'vitest'
import { isSafeBannerUrl, moveItem, parseProductIds, validateDecorationForm } from './decoration'

describe('decoration helpers', () => {
  it('accepts safe http/https/relative URLs and rejects javascript/protocol-relative URLs', () => {
    expect(isSafeBannerUrl('https://example.com/promo')).toBe(true)
    expect(isSafeBannerUrl('http://example.com/a')).toBe(true)
    expect(isSafeBannerUrl('/s/demo/products/1001')).toBe(true)
    expect(isSafeBannerUrl('javascript:alert(1)')).toBe(false)
    expect(isSafeBannerUrl('JAVASCRIPT:void(0)')).toBe(false)
    expect(isSafeBannerUrl('data:text/html,<svg>')).toBe(false)
    expect(isSafeBannerUrl('//evil.example.com')).toBe(false)
    expect(isSafeBannerUrl('')).toBe(false)
  })

  it('reorders items without mutating the source array', () => {
    const list = ['a', 'b', 'c']
    expect(moveItem(list, 1, -1)).toEqual(['b', 'a', 'c'])
    expect(moveItem(list, 1, 1)).toEqual(['a', 'c', 'b'])
    expect(moveItem(list, 0, -1)).toEqual(['a', 'b', 'c'])
    expect(list).toEqual(['a', 'b', 'c'])
  })

  it('parses and deduplicates product IDs from mixed separators', () => {
    expect(parseProductIds('5001, 5002，5001\n5003 5004')).toEqual(['5001', '5002', '5003', '5004'])
  })

  it('validates decoration form rules', () => {
    expect(
      validateDecorationForm({
        banners: [
          {
            imageKey: 'https://cdn.example.com/b.jpg',
            title: '冬日活动',
            link: { type: 'URL', url: 'javascript:alert(1)' },
          },
        ],
        categoryEntries: [],
        notice: null,
        productGroups: [],
      }),
    ).toContain('跳转链接不合法')

    expect(
      validateDecorationForm({
        banners: [
          {
            imageKey: 'https://cdn.example.com/b.jpg',
            title: '冬日活动',
            link: { type: 'PRODUCT', id: '5001' },
          },
        ],
        categoryEntries: [{ categoryId: '101', name: '生日蛋糕' }],
        notice: '满 200 减 20',
        productGroups: [{ title: '本店热卖', hqProductIds: ['5001', '5002'] }],
      }),
    ).toBeNull()
  })
})
