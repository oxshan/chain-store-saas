import { describe, expect, it } from 'vitest'
import {
  auditActionLabel,
  auditDetailText,
  dateAfterYears,
  defaultExpireDate,
  endOfDay,
  merchantStateLabel,
  merchantStateType,
  planExpiredNotice,
 formatDate, formatDateTime, maskPhone, today } from './format'

describe('格式化', () => {
  it('时间按业务时区的字面值展示，空值显示占位符', () => {
    expect(formatDateTime('2026-12-15T16:30:45+08:00')).toBe('2026-12-15 16:30')
    expect(formatDate('2027-12-15T23:59:59+08:00')).toBe('2027-12-15')
    expect(formatDateTime(null)).toBe('—')
    expect(formatDate(undefined)).toBe('—')
  })

  it('手机号脱敏，格式不对的原样返回', () => {
    expect(maskPhone('13988206620')).toBe('139****6620')
    expect(maskPhone('12345')).toBe('12345')
    expect(maskPhone('')).toBe('')
  })

  it('有效期取所选日期当天的最后一秒（+08:00）', () => {
    expect(endOfDay('2027-12-15')).toBe('2027-12-15T23:59:59+08:00')
  })

  it('默认有效期按上海时区的今天计算，不受浏览器时区影响', () => {
    // UTC 12-15 16:30 = 上海 12-16 00:30
    const lateEvening = new Date('2026-12-15T16:30:00Z')
    expect(today(lateEvening)).toBe('2026-12-16')
    expect(dateAfterYears(1, lateEvening)).toBe('2027-12-16')
    // UTC 12-15 15:59 = 上海 12-15 23:59
    expect(today(new Date('2026-12-15T15:59:00Z'))).toBe('2026-12-15')
  })

  it('闰年 2 月 29 日加一年是 2 月 28 日', () => {
    expect(dateAfterYears(1, new Date('2028-02-29T04:00:00Z'))).toBe('2029-02-28')
    expect(dateAfterYears(4, new Date('2028-02-29T04:00:00Z'))).toBe('2032-02-29')
  })

  it('有效期默认一年后；没有当前有效期（新开通）时也是一年后，不会是空值', () => {
    const now = new Date('2026-12-15T04:00:00Z')
    expect(defaultExpireDate(null, now)).toBe('2027-12-15')
    expect(defaultExpireDate(undefined, now)).toBe('2027-12-15')
    expect(defaultExpireDate('2027-06-30T23:59:59+08:00', now)).toBe('2027-12-15')
    // 当前有效期更晚：续期时不把它往回改
    expect(defaultExpireDate('2028-03-01T23:59:59+08:00', now)).toBe('2028-03-01')
  })

  it('商户状态：停用优先于到期；到期但没停用显示「已到期」', () => {
    expect(merchantStateLabel({ status: 'ACTIVE', planExpired: false })).toBe('正常')
    expect(merchantStateLabel({ status: 'ACTIVE', planExpired: true })).toBe('已到期')
    expect(merchantStateLabel({ status: 'SUSPENDED', planExpired: false })).toBe('已停用')
    expect(merchantStateLabel({ status: 'SUSPENDED', planExpired: true })).toBe('已停用')
    expect(merchantStateType({ status: 'ACTIVE', planExpired: true })).toBe('warning')
    expect(merchantStateType({ status: 'SUSPENDED', planExpired: true })).toBe('danger')
    expect(merchantStateType({ status: 'ACTIVE', planExpired: false })).toBe('success')
  })

  it('审计动作有中文名，未知动作显示原值', () => {
    expect(auditActionLabel('MERCHANT_SUSPEND')).toBe('停用商户')
    expect(auditActionLabel('SOMETHING_NEW')).toBe('SOMETHING_NEW')
  })

  it('审计详情转成说明文字', () => {
    expect(
      auditDetailText(
        'MERCHANT_CHANGE_PLAN',
        JSON.stringify({
          fromPlanName: '连锁旗舰版',
          fromPlanExpireAt: '2027-06-30T23:59:59',
          toPlanName: '连锁入门版',
          toPlanExpireAt: '2027-12-15T23:59:59',
          toMaxStores: 3,
          toMaxProducts: 200,
        }),
      ),
    ).toBe('由「连锁旗舰版」（至 2027-06-30）调整为「连锁入门版」（至 2027-12-15，上限 3 店 / 200 商品）')
    expect(auditDetailText('MERCHANT_SUSPEND', '{"reason":null}')).toBe('未填写原因')
    expect(auditDetailText('MERCHANT_SUSPEND', '{"reason":"违规经营"}')).toBe('原因：违规经营')
    expect(auditDetailText('MERCHANT_RESUME', null)).toBe('')
    // detail 不是合法 JSON 时原样显示，不报错
    expect(auditDetailText('MERCHANT_SUSPEND', 'not json')).toBe('not json')
  })
})

describe('套餐到期提示', () => {
  it('没到期不提示', () => {
    expect(planExpiredNotice({ planExpired: false, planExpireAt: '2027-12-15T23:59:59+08:00', planName: '连锁标准版' })).toBe('')
  })

  it('到期后提示套餐名、到期日和续期', () => {
    expect(planExpiredNotice({ planExpired: true, planExpireAt: '2026-12-01T23:59:59+08:00', planName: '单店基础版' })).toBe(
      '套餐「单店基础版」已于 2026-12-01 到期，商城已暂停营业，请联系平台续期。续期后立即恢复。',
    )
  })

  it('套餐名或到期日缺失时提示仍然通顺', () => {
    expect(planExpiredNotice({ planExpired: true, planExpireAt: null, planName: null })).toBe(
      '套餐已到期，商城已暂停营业，请联系平台续期。续期后立即恢复。',
    )
  })
})
