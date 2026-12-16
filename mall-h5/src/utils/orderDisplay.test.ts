import { describe, expect, it } from 'vitest'
import {
  extractPickupCodeFromScan,
  formatDateTime,
  formatMonthDay,
  formatPickupCode,
  formatTimeOnly,
  formatTodayShanghai,
  isTerminalOrderStatus,
  normalizePickupCode,
  orderStatusLabel,
} from './orderDisplay'
import { generateQrDataUrl, generateQrSvg } from './qrcode'

describe('orderDisplay 与本地二维码工具', () => {
  it('格式化与提取 12 位核销码', () => {
    expect(formatPickupCode('849261053318')).toBe('8492 6105 3318')
    expect(normalizePickupCode('8492-6105 331899')).toBe('849261053318')
    expect(extractPickupCodeFromScan('8492 6105 3318')).toBe('849261053318')
    expect(extractPickupCodeFromScan('PICKUP:849261053318')).toBe('849261053318')
    expect(extractPickupCodeFromScan('https://shop.example/p?code=849261053318')).toBe('849261053318')
    expect(extractPickupCodeFromScan('12345')).toBeNull()
  })

  it('状态文案与终态判定', () => {
    expect(orderStatusLabel('PAID', 'PICKUP')).toBe('待自提')
    expect(orderStatusLabel('PAID', 'EXPRESS')).toBe('待发货')
    expect(orderStatusLabel('SHIPPED', 'EXPRESS')).toBe('待收货')
    expect(isTerminalOrderStatus('COMPLETED')).toBe(true)
    expect(isTerminalOrderStatus('CANCELED')).toBe(true)
    expect(isTerminalOrderStatus('CLOSED')).toBe(true)
    expect(isTerminalOrderStatus('SHIPPED')).toBe(false)
  })

  it('日期时间格式化按上海时区输出', () => {
    expect(formatDateTime('2026-12-16T14:30:12+08:00')).toBe('2026-12-16 14:30:12')
    expect(formatDateTime('2026-12-16T14:30:12+08:00', false)).toBe('2026-12-16 14:30')
    expect(formatTimeOnly('2026-12-16T16:05:00+08:00')).toBe('16:05')
    expect(formatMonthDay('2026-12-16')).toBe('12-16')
    expect(formatTodayShanghai(new Date('2026-12-16T18:00:00Z'))).toBe('2026-12-17')
  })

  it('纯前端本地生成二维码 SVG 与 Data URL（无外部网络依赖）', async () => {
    const svg = await generateQrSvg('PICKUP:849261053318', 180)
    expect(svg).toContain('<svg')
    expect(svg).toContain('xmlns="http://www.w3.org/2000/svg"')
    expect(svg).not.toContain('<image')
    expect(svg).not.toContain('href=')

    const dataUrl = await generateQrDataUrl('PICKUP:849261053318', 180)
    expect(dataUrl.startsWith('data:image/svg+xml;charset=utf-8,')).toBe(true)
    expect(await generateQrDataUrl('   ')).toBe('')
  })
})
