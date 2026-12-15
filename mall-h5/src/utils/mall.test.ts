import { describe, expect, it } from 'vitest'
import { buildAmapUrl, formatBusinessHours, formatDistance, formatFen, resolveBannerAction } from './mall'

describe('mall browse utils', () => {
  it('formats fen amounts cleanly', () => {
    expect(formatFen(19800)).toBe('198')
    expect(formatFen(19850)).toBe('198.50')
    expect(formatFen(0)).toBe('0')
  })

  it('formats distances in meters and kilometers', () => {
    expect(formatDistance(680)).toBe('680m')
    expect(formatDistance(1640)).toBe('1.6km')
    expect(formatDistance(null)).toBe('')
  })

  it('formats business hours for given weekday', () => {
    const hours = [
      { weekday: 1, open: '09:00', close: '21:30' },
      { weekday: 6, open: '10:00', close: '22:00' },
    ]
    expect(formatBusinessHours(hours, 6)).toBe('10:00 - 22:00')
    expect(formatBusinessHours([{ weekday: 6, open: '10:00:00', close: '22:00:00' }], 6)).toBe('10:00 - 22:00')
    expect(formatBusinessHours([], 1)).toBe('营业时间以门店公告为准')
  })

  it('builds Amap marker links when coordinates exist', () => {
    expect(buildAmapUrl({ lat: 31.224, lng: 121.446, name: '静安寺烘焙坊' })).toContain(
      'https://uri.amap.com/marker?position=121.446,31.224',
    )
    expect(buildAmapUrl({ lat: null, lng: null, name: '无坐标店' })).toBeNull()
  })

  it('resolves safe banner actions and drops javascript URLs', () => {
    expect(resolveBannerAction({ type: 'PRODUCT', id: '5001' })).toEqual({ kind: 'product', hqProductId: '5001' })
    expect(resolveBannerAction({ type: 'CATEGORY', id: '101' })).toEqual({ kind: 'category', categoryId: '101' })
    expect(resolveBannerAction({ type: 'URL', url: 'https://example.com' })).toEqual({
      kind: 'external',
      url: 'https://example.com',
    })
    expect(resolveBannerAction({ type: 'URL', url: '/s/demo/stores' })).toEqual({
      kind: 'internal',
      path: '/s/demo/stores',
    })
    expect(resolveBannerAction({ type: 'URL', url: 'javascript:alert(1)' })).toEqual({ kind: 'none' })
    expect(resolveBannerAction({ type: 'URL', url: '/\\other.example' })).toEqual({ kind: 'none' })
    expect(resolveBannerAction({ type: 'URL', url: '/\n/other.example' })).toEqual({ kind: 'none' })
  })
})
