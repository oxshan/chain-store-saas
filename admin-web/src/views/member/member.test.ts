import { describe, expect, it } from 'vitest'
import { canAdjustPoints, formatPointsChange, formatYuan, phoneFilterError, rolesFromToken, validateAdjust } from './member'

function jwt(claims: object): string {
  const encode = (o: object) => btoa(JSON.stringify(o)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
  return `${encode({ alg: 'HS256' })}.${encode(claims)}.signature`
}

describe('formatting', () => {
  it('formats point changes with sign and thousands separators', () => {
    expect(formatPointsChange(1280)).toBe('+1,280')
    expect(formatPointsChange(-600)).toBe('-600')
    expect(formatPointsChange(0)).toBe('0')
  })

  it('formats fen as yuan', () => {
    expect(formatYuan(184_200)).toBe('¥1,842.00')
    expect(formatYuan(5)).toBe('¥0.05')
  })
})

describe('phoneFilterError', () => {
  it('accepts empty, last four digits and a full phone number', () => {
    expect(phoneFilterError('')).toBe('')
    expect(phoneFilterError(' 8821 ')).toBe('')
    expect(phoneFilterError('13800008821')).toBe('')
  })

  it('rejects anything else', () => {
    expect(phoneFilterError('882')).not.toBe('')
    expect(phoneFilterError('138000088')).not.toBe('')
    expect(phoneFilterError('abcd')).not.toBe('')
  })
})

describe('roles', () => {
  it('reads roles from the token payload', () => {
    expect(rolesFromToken(jwt({ sub: '1', roles: ['STORE_MANAGER'] }))).toEqual(['STORE_MANAGER'])
    expect(rolesFromToken(jwt({ sub: '1', roles: ['OWNER', 42] }))).toEqual(['OWNER'])
  })

  it('returns no roles for missing or malformed tokens', () => {
    expect(rolesFromToken(null)).toEqual([])
    expect(rolesFromToken('not-a-jwt')).toEqual([])
    expect(rolesFromToken('a.%%%.c')).toEqual([])
    expect(rolesFromToken(jwt({ sub: '1' }))).toEqual([])
  })

  it('only owners and admins can adjust points', () => {
    expect(canAdjustPoints(['OWNER'])).toBe(true)
    expect(canAdjustPoints(['ADMIN'])).toBe(true)
    expect(canAdjustPoints(['STORE_MANAGER'])).toBe(false)
    expect(canAdjustPoints(['CLERK'])).toBe(false)
    expect(canAdjustPoints([])).toBe(false)
  })
})

describe('validateAdjust', () => {
  it('returns signed points', () => {
    expect(validateAdjust({ direction: 'INCREASE', points: 200, remark: '生日赠送' }, 0)).toEqual({ points: 200 })
    expect(validateAdjust({ direction: 'DECREASE', points: 100, remark: '误发扣回' }, 100)).toEqual({ points: -100 })
  })

  it('rejects invalid input', () => {
    expect(validateAdjust({ direction: 'INCREASE', points: null, remark: 'x' }, 0)).toHaveProperty('error')
    expect(validateAdjust({ direction: 'INCREASE', points: 0, remark: 'x' }, 0)).toHaveProperty('error')
    expect(validateAdjust({ direction: 'INCREASE', points: 1.5, remark: 'x' }, 0)).toHaveProperty('error')
    expect(validateAdjust({ direction: 'INCREASE', points: 1_000_001, remark: 'x' }, 0)).toHaveProperty('error')
    expect(validateAdjust({ direction: 'DECREASE', points: 101, remark: 'x' }, 100)).toEqual({
      error: '扣减不能超过当前余额 100 积分',
    })
    expect(validateAdjust({ direction: 'INCREASE', points: 10, remark: '   ' }, 0)).toEqual({ error: '请填写调整原因' })
    expect(validateAdjust({ direction: 'INCREASE', points: 10, remark: '字'.repeat(201) }, 0)).toHaveProperty('error')
  })
})
