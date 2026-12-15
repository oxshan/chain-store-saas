import { describe, expect, it } from 'vitest'
import { isValidPhone, isValidSmsCode, phoneError, smsCodeError } from './validators'

describe('手机号与验证码校验', () => {
  it('只接受 11 位大陆手机号', () => {
    expect(isValidPhone('13800138000')).toBe(true)
    expect(isValidPhone('19999999999')).toBe(true)
    for (const bad of ['', '1380013800', '138001380000', '12800138000', '23800138000', '1380013800a', ' 13800138000', '+8613800138000']) {
      expect(isValidPhone(bad), bad).toBe(false)
    }
  })

  it('验证码是 6 位数字', () => {
    expect(isValidSmsCode('000000')).toBe(true)
    for (const bad of ['', '12345', '1234567', '12345a', '12 456']) {
      expect(isValidSmsCode(bad), bad).toBe(false)
    }
  })

  it('错误提示区分"没填"和"格式不对"', () => {
    expect(phoneError('')).toBe('请输入手机号')
    expect(phoneError('123')).toBe('手机号格式不正确')
    expect(phoneError('13800138000')).toBe('')
    expect(smsCodeError('')).toBe('请输入验证码')
    expect(smsCodeError('123')).toBe('验证码是 6 位数字')
    expect(smsCodeError('123456')).toBe('')
  })
})
