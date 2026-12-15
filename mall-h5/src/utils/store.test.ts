import { describe, expect, it } from 'vitest'
import { buildAmapNavUrl, formatBusinessHours, formatDistance, formatFullAddress } from './store'

describe('mall store utils', () => {
  it('formats distance in meters and kilometers', () => {
    expect(formatDistance(null)).toBe('')
    expect(formatDistance(680)).toBe('680m')
    expect(formatDistance(1640)).toBe('1.6km')
  })

  it('builds amap uri only when coordinates exist', () => {
    expect(buildAmapNavUrl({ lat: null, lng: 121.45, name: '静安店' })).toBeNull()
    expect(buildAmapNavUrl({ lat: 31.2236, lng: 121.4453, name: '静安店' })).toBe(
      'https://uri.amap.com/marker?position=121.4453%2C31.2236&name=%E9%9D%99%E5%AE%89%E5%BA%97',
    )
  })

  it('formats address and business hours', () => {
    expect(
      formatFullAddress({
        provinceName: '上海市',
        cityName: '市辖区',
        districtName: '静安区',
        address: '愚园路 188 号',
      }),
    ).toBe('上海市市辖区静安区愚园路 188 号')
    expect(formatBusinessHours([{ weekday: 1, open: '09:00:00', close: '21:30:00' }])).toBe('09:00 - 21:30')
    expect(formatBusinessHours([])).toBe('营业时间待补充')
  })
})
