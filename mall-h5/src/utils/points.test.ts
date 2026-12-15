import { describe, expect, it } from 'vitest'
import { formatChange, formatPoints, formatTime, ledgerTitle } from './points'

describe('points utils', () => {
  it('formats balances and changes', () => {
    expect(formatPoints(1280)).toBe('1,280')
    expect(formatChange(232)).toBe('+232')
    expect(formatChange(-1600)).toBe('-1,600')
  })

  it('titles ledger entries and shows the reason of a manual adjustment', () => {
    expect(ledgerTitle({ bizType: 'EARN', remark: null })).toBe('下单获得')
    expect(ledgerTitle({ bizType: 'EARN_REVOKE', remark: null })).toBe('退款扣回')
    expect(ledgerTitle({ bizType: 'ADJUST', remark: '生日赠送' })).toBe('商家调整：生日赠送')
    expect(ledgerTitle({ bizType: 'ADJUST', remark: null })).toBe('商家调整')
  })

  it('formats ISO time in the shop time zone as written', () => {
    expect(formatTime('2026-12-15T16:18:05+08:00')).toBe('2026-12-15 16:18')
  })
})
