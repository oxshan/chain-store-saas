import { describe, expect, it } from 'vitest'
import {
  formatChangeQty,
  isPositiveId,
  resolveStockFiltersFromQuery,
  STOCK_BIZ_TYPE_LABEL,
  validateAdjustForm,
  validateBatchInitRows,
  validateWarnThreshold,
} from './inventory'

describe('inventory helpers', () => {
  it('formats change quantities with sign', () => {
    expect(formatChangeQty(15)).toBe('+15')
    expect(formatChangeQty(-3)).toBe('-3')
    expect(formatChangeQty(0)).toBe('0')
  })

  it('validates positive numeric ids', () => {
    expect(isPositiveId('10001')).toBe(true)
    expect(isPositiveId('0')).toBe(false)
    expect(isPositiveId('-1')).toBe(false)
    expect(isPositiveId('abc')).toBe(false)
  })

  it('validates manual adjust form', () => {
    expect(
      validateAdjustForm(
        { locationId: '101', skuId: '201', bizType: 'MANUAL_IN', quantity: 10, reason: '补货', bizNo: '' },
        5,
      ),
    ).toBeNull()

    expect(
      validateAdjustForm(
        { locationId: '101', skuId: '201', bizType: 'MANUAL_OUT', quantity: 6, reason: '报损', bizNo: '' },
        5,
      ),
    ).toContain('不能超过当前可售库存')

    expect(
      validateAdjustForm({ locationId: '101', skuId: '201', bizType: 'MANUAL_IN', quantity: 1, reason: '   ', bizNo: '' }),
    ).toBe('请填写变动原因')
  })

  it('validates batch init rows including duplicates and limit', () => {
    expect(validateBatchInitRows([])).toBe('请至少添加一条录入明细')
    expect(
      validateBatchInitRows([
        { locationId: '101', skuId: '201', quantity: 10, warnThreshold: 5 },
        { locationId: '101', skuId: '201', quantity: 2, warnThreshold: 0 },
      ]),
    ).toContain('重复')
    expect(
      validateBatchInitRows([
        { locationId: '101', skuId: '201', quantity: 10, warnThreshold: 5 },
        { locationId: '102', skuId: '201', quantity: 12, warnThreshold: null },
      ]),
    ).toBeNull()
  })

  it('validates warn threshold', () => {
    expect(validateWarnThreshold('101', '201', 0)).toBeNull()
    expect(validateWarnThreshold('101', '201', -1)).toContain('不小于 0')
    expect(STOCK_BIZ_TYPE_LABEL.ORDER_DEDUCT).toBe('下单扣减')
  })

  it('resolves stock filters from route query with store scope guard', () => {
    expect(resolveStockFiltersFromQuery({ lowStockOnly: 'true', locationId: '102' }, '', ['101', '102'])).toEqual({
      locationId: '102',
      skuId: '',
      lowStockOnly: true,
    })

    expect(resolveStockFiltersFromQuery({ lowStockOnly: '1', locationId: '999', skuId: '301' }, '101', ['101'])).toEqual({
      locationId: '101',
      skuId: '301',
      lowStockOnly: true,
    })

    expect(resolveStockFiltersFromQuery({}, '', ['101'])).toEqual({
      locationId: '',
      skuId: '',
      lowStockOnly: false,
    })
  })
})
