import { describe, expect, it } from 'vitest'
import {
  buildPayResultPath,
  calcRemainingSeconds,
  formatCountdownMmSs,
  formatExpectedShipDate,
  formatFenFixed,
  formatPickupSchedule,
  isSafePayUrl,
  isValidShopCode,
  resolvePayUrlRedirect,
} from './payment'

describe('payment utils', () => {
  it('校验安全支付跳转 URL：允许 http/https 与站内相对路径，拦截危险协议', () => {
    expect(isSafePayUrl('https://wxpay.mock.local/cashier?payNo=PAY001')).toBe(true)
    expect(isSafePayUrl('http://localhost:8091/pay/cashier?payNo=PAY001')).toBe(true)
    expect(isSafePayUrl('/s/demo/orders/123456/pay-result')).toBe(true)

    for (const bad of [
      '',
      '   ',
      null,
      undefined,
      123,
      'javascript:alert(1)',
      'JAVASCRIPT:alert(1)',
      'data:text/html,<script>alert(1)</script>',
      'vbscript:msgbox(1)',
      'file:///etc/passwd',
      'blob:https://example.com/abc',
      '//evil.example/phish',
      '/\\evil.example',
      'https://wxpay.example/pay\nLocation: evil',
      'https://wxpay.example/pay with space',
    ]) {
      expect(isSafePayUrl(bad), String(bad)).toBe(false)
    }
  })

  it('校验 shopCode 合法性，防止跨店与路径遍历参数', () => {
    expect(isValidShopCode('tea-shop')).toBe(true)
    expect(isValidShopCode('orange_cake_01')).toBe(true)
    for (const bad of ['', '../other', 'a/b', 'shop?x=1', 'shop#hash', 'shop name', null, undefined]) {
      expect(isValidShopCode(bad), String(bad)).toBe(false)
    }
  })

  it('构造本店铺支付结果页路径', () => {
    expect(buildPayResultPath('orange-cake', '9007199254741001')).toBe('/s/orange-cake/orders/9007199254741001/pay-result')
  })

  it('将本店铺相对 redirect_url 补全为绝对 URL，且不改写跨店或非相对回跳地址', () => {
    expect(
      resolvePayUrlRedirect(
        'http://localhost:8091/cashier?prepay_id=p1&redirect_url=%2Fs%2Forange-cake%2Forders%2F1001%2Fpay-result',
        'orange-cake',
        'http://localhost:5174',
      ),
    ).toBe(
      'http://localhost:8091/cashier?prepay_id=p1&redirect_url=http%3A%2F%2Flocalhost%3A5174%2Fs%2Forange-cake%2Forders%2F1001%2Fpay-result',
    )

    // 无 redirect_url 或已是绝对地址或跨店路径时保持不变
    expect(
      resolvePayUrlRedirect('https://wxpay.mock.local/cashier?prepay_id=p1', 'orange-cake', 'http://localhost:5174'),
    ).toBe('https://wxpay.mock.local/cashier?prepay_id=p1')
    expect(
      resolvePayUrlRedirect(
        'http://localhost:8091/cashier?prepay_id=p1&redirect_url=%2Fs%2Fother-shop%2Forders%2F1001%2Fpay-result',
        'orange-cake',
        'http://localhost:5174',
      ),
    ).toBe('http://localhost:8091/cashier?prepay_id=p1&redirect_url=%2Fs%2Fother-shop%2Forders%2F1001%2Fpay-result')
    expect(
      resolvePayUrlRedirect(
        'http://localhost:8091/cashier?prepay_id=p1&redirect_url=https%3A%2F%2Fevil.example%2Fx',
        'orange-cake',
        'http://localhost:5174',
      ),
    ).toBe('http://localhost:8091/cashier?prepay_id=p1&redirect_url=https%3A%2F%2Fevil.example%2Fx')
  })

  it('金额、倒计时与履约文案格式化', () => {
    expect(formatFenFixed(18800)).toBe('188.00')
    expect(formatFenFixed(0)).toBe('0.00')
    expect(formatFenFixed(15)).toBe('0.15')

    const now = Date.parse('2026-12-16T20:00:00+08:00')
    expect(calcRemainingSeconds('2026-12-16T20:14:58+08:00', now)).toBe(898)
    expect(calcRemainingSeconds('2026-12-16T19:59:59+08:00', now)).toBe(0)
    expect(calcRemainingSeconds(null, now)).toBe(0)

    expect(formatCountdownMmSs(898)).toBe('14:58')
    expect(formatCountdownMmSs(59)).toBe('00:59')
    expect(formatCountdownMmSs(3661)).toBe('01:01:01')
    expect(formatCountdownMmSs(-5)).toBe('00:00')

    expect(formatPickupSchedule('2026-12-15', '14:00:00', '16:00:00')).toBe('2026-12-15 14:00–16:00')
    expect(formatPickupSchedule(null, null, null)).toBe('待门店确认')

    expect(formatExpectedShipDate('2026-12-16')).toBe('预计 2026-12-16 起陆续发货')
    expect(formatExpectedShipDate(null)).toBe('商家将尽快为您安排发货')
  })
})
