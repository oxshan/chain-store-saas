import { describe, expect, it } from 'vitest'
import type { FreightTemplateView } from '@/api/freight'
import { emptyForm, fenToYuan, formatFen, summaryText, takenCodes, toForm, toRequest, validateForm, yuanToFen } from './freight'

describe('金额换算', () => {
  it('元转分没有浮点误差', () => {
    expect(yuanToFen(0.1 + 0.2)).toBe(30)
    expect(yuanToFen(19.9)).toBe(1990)
    expect(yuanToFen(99)).toBe(9900)
    expect(yuanToFen(0)).toBe(0)
    expect(yuanToFen(null)).toBeNull()
    expect(yuanToFen(-1.5)).toBe(-150)
  })

  it('分转元与展示', () => {
    expect(fenToYuan(1990)).toBe(19.9)
    expect(formatFen(1990)).toBe('¥19.90')
    expect(formatFen(5)).toBe('¥0.05')
    expect(formatFen(0)).toBe('¥0.00')
  })
})

const view: FreightTemplateView = {
  id: '126413947434696704',
  name: '全国包邮',
  chargeType: 'BY_PIECE',
  freeThresholdAmount: 9900,
  createdAt: '2026-12-15T16:30:00+08:00',
  updatedAt: '2026-12-15T16:30:00+08:00',
  rules: [
    { regionCodes: [], regionNames: [], isDefault: true, firstUnit: 1, firstFeeAmount: 1000, additionalUnit: 1, additionalFeeAmount: 500, deliverable: true },
    { regionCodes: ['540000', '650000'], regionNames: ['西藏自治区', '新疆维吾尔自治区'], isDefault: false, firstUnit: 1, firstFeeAmount: 2000, additionalUnit: 2, additionalFeeAmount: 1050, deliverable: true },
    { regionCodes: ['460000'], regionNames: ['海南省'], isDefault: false, firstUnit: 0, firstFeeAmount: 0, additionalUnit: 0, additionalFeeAmount: 0, deliverable: false },
  ],
}

describe('表单与接口数据互转', () => {
  it('详情转表单：默认规则、指定地区、不配送地区分开，金额转成元', () => {
    const form = toForm(view)
    expect(form.defaultRule).toEqual({ firstUnit: 1, firstFee: 10, additionalUnit: 1, additionalFee: 5, deliverable: true })
    expect(form.regionRules).toHaveLength(1)
    expect(form.regionRules[0]).toMatchObject({ regionCodes: ['540000', '650000'], firstFee: 20, additionalUnit: 2, additionalFee: 10.5 })
    expect(form.undeliverableCodes).toEqual(['460000'])
    expect(form.freeShippingEnabled).toBe(true)
    expect(form.freeThreshold).toBe(99)
  })

  it('表单转请求：金额回到分，往返不变', () => {
    const request = toRequest(toForm(view))
    expect(request.freeThresholdAmount).toBe(9900)
    expect(request.rules).toEqual([
      { regionCodes: [], isDefault: true, deliverable: true, firstUnit: 1, firstFeeAmount: 1000, additionalUnit: 1, additionalFeeAmount: 500 },
      { regionCodes: ['540000', '650000'], isDefault: false, deliverable: true, firstUnit: 1, firstFeeAmount: 2000, additionalUnit: 2, additionalFeeAmount: 1050 },
      { regionCodes: ['460000'], isDefault: false, deliverable: false, firstUnit: null, firstFeeAmount: null, additionalUnit: null, additionalFeeAmount: null },
    ])
  })

  it('关闭包邮时门槛为 0，没有不配送地区时不提交那条规则', () => {
    const form = emptyForm()
    form.name = ' 新模板 '
    form.freeThreshold = 50
    const request = toRequest(form)
    expect(request.name).toBe('新模板')
    expect(request.freeThresholdAmount).toBe(0)
    expect(request.rules).toHaveLength(1)
  })

  it('默认规则不配送时不提交单位和运费', () => {
    const form = emptyForm()
    form.defaultRule.deliverable = false
    expect(toRequest(form).rules[0]).toMatchObject({ deliverable: false, firstUnit: null, firstFeeAmount: null })
  })
})

describe('本地校验', () => {
  it('依次检查名称、单位、地区、包邮门槛', () => {
    const form = emptyForm()
    expect(validateForm(form)).toBe('请输入模板名称')
    form.name = '模板'
    expect(validateForm(form)).toBeNull()
    form.defaultRule.firstUnit = 0
    expect(validateForm(form)).toBe('默认运费：首件和续件必须大于 0')
    form.chargeType = 'BY_WEIGHT'
    expect(validateForm(form)).toBe('默认运费：首重和续重必须大于 0')
    form.defaultRule.firstUnit = 1000
    form.regionRules.push({ key: 1, regionCodes: [], firstUnit: 1, firstFee: 1, additionalUnit: 1, additionalFee: 1 })
    expect(validateForm(form)).toBe('指定地区运费至少要选择一个省份')
    form.regionRules[0].regionCodes = ['330000']
    form.freeShippingEnabled = true
    expect(validateForm(form)).toBe('请填写包邮门槛')
    form.freeThreshold = 99
    expect(validateForm(form)).toBeNull()
  })

  it('不配送的默认规则不要求单位', () => {
    const form = emptyForm()
    form.name = '只配送江浙沪'
    form.defaultRule = { firstUnit: null, firstFee: null, additionalUnit: null, additionalFee: null, deliverable: false }
    expect(validateForm(form)).toBeNull()
  })
})

describe('省份占用', () => {
  it('同一省只能出现在一条规则里', () => {
    const form = toForm(view)
    const key = form.regionRules[0].key
    expect([...takenCodes(form, key)]).toEqual(['460000'])
    expect([...takenCodes(form, 'undeliverable')]).toEqual(['540000', '650000'])
    expect([...takenCodes(form, -1)].sort()).toEqual(['460000', '540000', '650000'])
  })
})

describe('列表说明', () => {
  it('拼出计费方式、包邮、地区信息', () => {
    expect(summaryText({ id: '1', name: 'x', chargeType: 'BY_PIECE', freeThresholdAmount: 9900, regionRuleCount: 2, undeliverableProvinceCount: 3, updatedAt: '' }))
      .toBe('按件计费 · 满 ¥99.00 包邮 · 2 组地区另计 · 3 个省不配送')
    expect(summaryText({ id: '1', name: 'x', chargeType: 'BY_WEIGHT', freeThresholdAmount: 0, regionRuleCount: 0, undeliverableProvinceCount: 0, updatedAt: '' }))
      .toBe('按重量计费')
  })
})
