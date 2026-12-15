import { describe, expect, it } from 'vitest'
import {
  createEmptyFullReductionForm,
  formatShortDateTime,
  formatTierTag,
  validateAndBuildFullReductionPayload,
} from './fullReduction'

describe('fullReduction helpers', () => {
  it('formats tier tags and short date times', () => {
    expect(formatTierTag({ thresholdAmount: 20000, reduceAmount: 3500 })).toBe('满 200 减 35')
    expect(formatShortDateTime('2026-12-10T00:00:00+08:00')).toBe('12-10 00:00')
  })

  it('validates tiers, rejects duplicate or invalid reduce, and sorts ascending', () => {
    const form = createEmptyFullReductionForm()
    form.name = '圣诞满额立减'
    form.tiers = [
      { thresholdYuan: 200, reduceYuan: 35 },
      { thresholdYuan: 100, reduceYuan: 15 },
    ]
    form.timeRange = ['2026-12-16T00:00:00+08:00', '2026-12-31T23:59:59+08:00']

    const ok = validateAndBuildFullReductionPayload(form)
    expect(ok.error).toBeUndefined()
    expect(ok.payload?.tiers).toEqual([
      { thresholdAmount: 10000, reduceAmount: 1500 },
      { thresholdAmount: 20000, reduceAmount: 3500 },
    ])

    // 重复门槛
    form.tiers = [
      { thresholdYuan: 100, reduceYuan: 10 },
      { thresholdYuan: 100, reduceYuan: 20 },
    ]
    expect(validateAndBuildFullReductionPayload(form).error).toContain('重复')

    // 减额 >= 门槛
    form.tiers = [{ thresholdYuan: 100, reduceYuan: 100 }]
    expect(validateAndBuildFullReductionPayload(form).error).toContain('小于门槛')
  })
})
