import type {
  FreightChargeType,
  FreightRuleView,
  FreightTemplateRequest,
  FreightTemplateSummary,
  FreightTemplateView,
} from '@/api/freight'

/**
 * 运费模板编辑表单与接口数据之间的转换。表单里金额是「元」（输入框用），接口里是整数「分」；
 * 重量表单里也直接用克，避免千克换算出小数。
 */

/** 表单里的一条指定地区运费。 */
export interface RegionRuleForm {
  key: number
  regionCodes: string[]
  firstUnit: number | null
  firstFee: number | null
  additionalUnit: number | null
  additionalFee: number | null
}

export interface TemplateForm {
  name: string
  chargeType: FreightChargeType
  /** 默认运费（适用其余地区）；deliverable=false 表示只配送指定地区 */
  defaultRule: Omit<RegionRuleForm, 'key' | 'regionCodes'> & { deliverable: boolean }
  regionRules: RegionRuleForm[]
  freeShippingEnabled: boolean
  /** 包邮门槛（元） */
  freeThreshold: number | null
  undeliverableCodes: string[]
}

let keySeq = 0
export const nextKey = () => ++keySeq

/** 元 → 分。按字符串处理，避免 0.1 + 0.2 这类浮点误差；最多两位小数。 */
export function yuanToFen(yuan: number | null | undefined): number | null {
  if (yuan === null || yuan === undefined || Number.isNaN(yuan)) {
    return null
  }
  const negative = yuan < 0
  const [intPart, decPart = ''] = Math.abs(yuan).toFixed(2).split('.')
  const fen = Number(intPart) * 100 + Number(decPart.padEnd(2, '0'))
  return negative ? -fen : fen
}

/** 分 → 元（数字，用于输入框）。 */
export function fenToYuan(fen: number): number {
  return Math.round(fen) / 100
}

/** 分 → 「¥12.50」展示文本。 */
export function formatFen(fen: number): string {
  const negative = fen < 0
  const abs = Math.abs(Math.round(fen))
  const text = `${Math.floor(abs / 100)}.${String(abs % 100).padStart(2, '0')}`
  return `${negative ? '-' : ''}¥${text}`
}

export function unitLabel(type: FreightChargeType): { first: string; additional: string; unit: string } {
  return type === 'BY_WEIGHT' ? { first: '首重', additional: '续重', unit: '克' } : { first: '首件', additional: '续件', unit: '件' }
}

export function emptyForm(): TemplateForm {
  return {
    name: '',
    chargeType: 'BY_PIECE',
    defaultRule: { firstUnit: 1, firstFee: 0, additionalUnit: 1, additionalFee: 0, deliverable: true },
    regionRules: [],
    freeShippingEnabled: false,
    freeThreshold: null,
    undeliverableCodes: [],
  }
}

export function toForm(view: FreightTemplateView): TemplateForm {
  const form = emptyForm()
  form.name = view.name
  form.chargeType = view.chargeType
  form.freeShippingEnabled = view.freeThresholdAmount > 0
  form.freeThreshold = view.freeThresholdAmount > 0 ? fenToYuan(view.freeThresholdAmount) : null
  for (const rule of view.rules) {
    if (rule.isDefault) {
      form.defaultRule = { ...ruleToForm(rule), deliverable: rule.deliverable }
    } else if (rule.deliverable) {
      form.regionRules.push({ key: nextKey(), regionCodes: [...rule.regionCodes], ...ruleToForm(rule) })
    } else {
      form.undeliverableCodes.push(...rule.regionCodes)
    }
  }
  return form
}

function ruleToForm(rule: FreightRuleView) {
  return {
    firstUnit: rule.deliverable ? rule.firstUnit : null,
    firstFee: rule.deliverable ? fenToYuan(rule.firstFeeAmount) : null,
    additionalUnit: rule.deliverable ? rule.additionalUnit : null,
    additionalFee: rule.deliverable ? fenToYuan(rule.additionalFeeAmount) : null,
  }
}

/** 表单 → 接口请求。空的指定地区行（没选省）会被后端拒绝，这里原样提交，由 validateForm 先拦。 */
export function toRequest(form: TemplateForm): FreightTemplateRequest {
  const d = form.defaultRule
  const rules: FreightTemplateRequest['rules'] = [
    {
      regionCodes: [],
      isDefault: true,
      deliverable: d.deliverable,
      firstUnit: d.deliverable ? d.firstUnit : null,
      firstFeeAmount: d.deliverable ? yuanToFen(d.firstFee) : null,
      additionalUnit: d.deliverable ? d.additionalUnit : null,
      additionalFeeAmount: d.deliverable ? yuanToFen(d.additionalFee) : null,
    },
    ...form.regionRules.map((r) => ({
      regionCodes: [...r.regionCodes],
      isDefault: false,
      deliverable: true,
      firstUnit: r.firstUnit,
      firstFeeAmount: yuanToFen(r.firstFee),
      additionalUnit: r.additionalUnit,
      additionalFeeAmount: yuanToFen(r.additionalFee),
    })),
  ]
  if (form.undeliverableCodes.length > 0) {
    rules.push({
      regionCodes: [...form.undeliverableCodes],
      isDefault: false,
      deliverable: false,
      firstUnit: null,
      firstFeeAmount: null,
      additionalUnit: null,
      additionalFeeAmount: null,
    })
  }
  return {
    name: form.name.trim(),
    chargeType: form.chargeType,
    freeThresholdAmount: form.freeShippingEnabled ? (yuanToFen(form.freeThreshold) ?? 0) : 0,
    rules,
  }
}

/** 提交前的本地校验，返回第一条错误；通过返回 null。后端会再校验一遍。 */
export function validateForm(form: TemplateForm): string | null {
  const label = unitLabel(form.chargeType)
  if (!form.name.trim()) {
    return '请输入模板名称'
  }
  const priced = [
    ...(form.defaultRule.deliverable ? [{ ...form.defaultRule, name: '默认运费' }] : []),
    ...form.regionRules.map((r, i) => ({ ...r, name: `第 ${i + 1} 条指定地区运费` })),
  ]
  for (const rule of priced) {
    if (!rule.firstUnit || rule.firstUnit < 1 || !rule.additionalUnit || rule.additionalUnit < 1) {
      return `${rule.name}：${label.first}和${label.additional}必须大于 0`
    }
    if (rule.firstFee === null || rule.additionalFee === null || rule.firstFee < 0 || rule.additionalFee < 0) {
      return `${rule.name}：请填写运费`
    }
  }
  if (form.regionRules.some((r) => r.regionCodes.length === 0)) {
    return '指定地区运费至少要选择一个省份'
  }
  if (form.freeShippingEnabled && (!form.freeThreshold || form.freeThreshold <= 0)) {
    return '请填写包邮门槛'
  }
  return null
}

/** 已被其他规则占用的省份（同一省只能出现在一条规则里）。exceptKey 为当前正在编辑的指定地区行，'undeliverable' 表示不配送地区。 */
export function takenCodes(form: TemplateForm, except: number | 'undeliverable'): Set<string> {
  const taken = new Set<string>()
  for (const rule of form.regionRules) {
    if (rule.key !== except) {
      rule.regionCodes.forEach((c) => taken.add(c))
    }
  }
  if (except !== 'undeliverable') {
    form.undeliverableCodes.forEach((c) => taken.add(c))
  }
  return taken
}

/** 列表卡片上的一行说明，例如「按件计费 · 满 ¥99.00 包邮 · 3 个省不配送」。 */
export function summaryText(t: FreightTemplateSummary): string {
  const parts = [t.chargeType === 'BY_WEIGHT' ? '按重量计费' : '按件计费']
  if (t.freeThresholdAmount > 0) {
    parts.push(`满 ${formatFen(t.freeThresholdAmount)} 包邮`)
  }
  if (t.regionRuleCount > 0) {
    parts.push(`${t.regionRuleCount} 组地区另计`)
  }
  if (t.undeliverableProvinceCount > 0) {
    parts.push(`${t.undeliverableProvinceCount} 个省不配送`)
  }
  return parts.join(' · ')
}
