import type {
  CategoryRsp,
  FulfillmentType,
  HqProductOptionReq,
  HqProductRsp,
  HqProductSaveReq,
  HqProductSkuReq,
  OptionType,
  ProductStatus,
  SkuStatus,
} from '@/types/product'

// 商品页面用到的纯函数（便于单测）。金额在表单里按「元」编辑，提交时转成整数分。

export const FULFILLMENT_LABEL: Record<FulfillmentType, string> = {
  EXPRESS_ONLY: '仅快递',
  PICKUP_ONLY: '仅自提',
  BOTH: '快递 / 自提',
}

export const STATUS_LABEL: Record<ProductStatus, string> = { ON_SALE: '出售中', OFF_SHELF: '已下架' }

/** 规格值之间的分隔符（与后端 spec_text 一致） */
export const SPEC_SEPARATOR = ' / '
export const MAX_SPEC_DIMS = 3
export const MAX_SKUS = 100

/** 分 → 元的展示文字：`19800` → `198.00` */
export function fenToYuanText(fen: number): string {
  return (fen / 100).toFixed(2)
}

/** 价格区间：`¥198 – ¥368`；相同时只显示一个。 */
export function priceRangeText(minFen: number, maxFen: number): string {
  const fmt = (fen: number) => `¥${fen % 100 === 0 ? String(fen / 100) : fenToYuanText(fen)}`
  return minFen === maxFen ? fmt(minFen) : `${fmt(minFen)} – ${fmt(maxFen)}`
}

/** 元（最多两位小数）→ 分；不合法返回 null。 */
export function yuanToFen(yuan: number | string | null | undefined): number | null {
  if (yuan === null || yuan === undefined || yuan === '') {
    return null
  }
  const text = String(yuan).trim()
  if (!/^\d+(\.\d{1,2})?$/.test(text)) {
    return null
  }
  const [int, dec = ''] = text.split('.')
  return Number(int) * 100 + Number(dec.padEnd(2, '0'))
}

/** 提前预订时长：分钟 → 便于阅读的文字。 */
export function presaleText(minutes: number): string {
  if (minutes <= 0) {
    return '现货'
  }
  if (minutes % 1440 === 0) {
    return `提前 ${minutes / 1440} 天`
  }
  if (minutes % 60 === 0) {
    return `提前 ${minutes / 60} 小时`
  }
  return `提前 ${minutes} 分钟`
}

export interface SpecDim {
  name: string
  values: string[]
}

export interface SkuRow {
  /** 已有 SKU 的 ID */
  id?: string
  spec: Record<string, string>
  price: string
  originalPrice: string
  skuCode: string
  weightGrams: number
  status: SkuStatus
}

export interface OptionForm {
  id?: string
  name: string
  type: OptionType
  required: boolean
  choices: string[]
}

export interface ProductForm {
  categoryId: string
  title: string
  subtitle: string
  imageKeys: string[]
  imageUrls: (string | null)[]
  detailHtml: string
  fulfillmentType: FulfillmentType
  presaleHours: number
  sevenDayReturn: boolean
  freightTemplateId: string
  sort: number
  dims: SpecDim[]
  rows: SkuRow[]
  /** 编辑时保留的已停用 SKU（不在表格里展示，提交时原样带上） */
  disabledRows: SkuRow[]
  options: OptionForm[]
}

export function specText(spec: Record<string, string>): string {
  return Object.values(spec).join(SPEC_SEPARATOR)
}

/** 有效的规格项：名称和值都去掉空白、去重，空的规格项忽略。 */
export function cleanDims(dims: SpecDim[]): SpecDim[] {
  return dims
    .map((d) => ({ name: d.name.trim(), values: [...new Set(d.values.map((v) => v.trim()).filter((v) => v))] }))
    .filter((d) => d.name && d.values.length > 0)
}

/** 规格项的笛卡尔积；没有规格项时是一个空规格（单规格商品）。 */
export function cartesian(dims: SpecDim[]): Record<string, string>[] {
  let result: Record<string, string>[] = [{}]
  for (const dim of dims) {
    const next: Record<string, string>[] = []
    for (const base of result) {
      for (const value of dim.values) {
        next.push({ ...base, [dim.name]: value })
      }
    }
    result = next
  }
  return result
}

function emptyRow(spec: Record<string, string>): SkuRow {
  return { spec, price: '', originalPrice: '', skuCode: '', weightGrams: 0, status: 'ACTIVE' }
}

/**
 * 规格项变化后重建 SKU 表：组合相同的行保留已填的价格（和 ID）；之前停用、现在又出现的组合重新启用。
 * 去掉的组合如果是已有 SKU，放进 disabled（提交时停用）。
 */
export function rebuildRows(dims: SpecDim[], rows: SkuRow[], disabled: SkuRow[]): { rows: SkuRow[]; disabled: SkuRow[] } {
  const byText = new Map<string, SkuRow>()
  for (const row of [...disabled, ...rows]) {
    byText.set(specText(row.spec), row)
  }
  const nextRows = cartesian(cleanDims(dims)).map((spec) => {
    const old = byText.get(specText(spec))
    byText.delete(specText(spec))
    return old ? { ...old, spec, status: 'ACTIVE' as SkuStatus } : emptyRow(spec)
  })
  const nextDisabled = [...byText.values()].filter((r) => r.id).map((r) => ({ ...r, status: 'DISABLED' as SkuStatus }))
  return { rows: nextRows, disabled: nextDisabled }
}

/** 从已启用的 SKU 还原规格项（按 SKU 顺序收集各规格项的值）。 */
export function dimsFromSpecs(specs: Record<string, string>[]): SpecDim[] {
  const dims = new Map<string, string[]>()
  for (const spec of specs) {
    for (const [name, value] of Object.entries(spec)) {
      const values = dims.get(name) ?? []
      if (!values.includes(value)) {
        values.push(value)
      }
      dims.set(name, values)
    }
  }
  return [...dims.entries()].map(([name, values]) => ({ name, values }))
}

export function emptyProductForm(): ProductForm {
  return {
    categoryId: '',
    title: '',
    subtitle: '',
    imageKeys: [],
    imageUrls: [],
    detailHtml: '',
    fulfillmentType: 'BOTH',
    presaleHours: 0,
    sevenDayReturn: false,
    freightTemplateId: '',
    sort: 0,
    dims: [],
    rows: [emptyRow({})],
    disabledRows: [],
    options: [],
  }
}

export function toProductForm(p: HqProductRsp): ProductForm {
  const toRow = (s: HqProductRsp['skus'][number]): SkuRow => ({
    id: s.id,
    spec: s.spec,
    price: fenToYuanText(s.price),
    originalPrice: s.originalPrice > 0 ? fenToYuanText(s.originalPrice) : '',
    skuCode: s.skuCode,
    weightGrams: s.weightGrams,
    status: s.status,
  })
  const active = p.skus.filter((s) => s.status === 'ACTIVE').map(toRow)
  return {
    categoryId: p.categoryId,
    title: p.title,
    subtitle: p.subtitle,
    imageKeys: [...p.imageKeys],
    imageUrls: [...p.imageUrls],
    detailHtml: p.detailHtml,
    fulfillmentType: p.fulfillmentType,
    presaleHours: p.presaleLeadMinutes / 60,
    sevenDayReturn: p.sevenDayReturn,
    freightTemplateId: p.freightTemplateId ?? '',
    sort: p.sort,
    dims: dimsFromSpecs(active.map((r) => r.spec)),
    rows: active,
    disabledRows: p.skus.filter((s) => s.status === 'DISABLED').map(toRow),
    options: p.options.map((o) => ({ id: o.id, name: o.name, type: o.type, required: o.required, choices: [...o.choices] })),
  }
}

/** 前端先做一遍校验（后端还会再校验）；返回第一条错误，没有时返回空字符串。 */
export function validateProductForm(form: ProductForm): string {
  if (!form.title.trim()) {
    return '请填写商品标题'
  }
  if (!form.categoryId) {
    return '请选择商品分类'
  }
  if (form.fulfillmentType !== 'PICKUP_ONLY' && !form.freightTemplateId) {
    return '支持快递的商品必须选择运费模板'
  }
  if (form.rows.length === 0) {
    return '请至少设置一个规格'
  }
  if (form.rows.length > MAX_SKUS) {
    return `SKU 最多 ${MAX_SKUS} 个`
  }
  for (const row of form.rows) {
    const name = specText(row.spec) || '商品'
    const price = yuanToFen(row.price)
    if (price === null || price < 1) {
      return `请填写「${name}」的售价（至少 0.01 元，最多两位小数）`
    }
    if (row.originalPrice !== '' && yuanToFen(row.originalPrice) === null) {
      return `「${name}」的划线价格式不正确`
    }
  }
  for (const option of form.options) {
    if (!option.name.trim()) {
      return '请填写加购项名称'
    }
    if (option.type === 'SELECT' && option.choices.filter((c) => c.trim()).length === 0) {
      return `加购项「${option.name}」至少要有一个可选值`
    }
  }
  return ''
}

export function toSaveReq(form: ProductForm): HqProductSaveReq {
  const toSku = (row: SkuRow): HqProductSkuReq => ({
    id: row.id,
    spec: row.spec,
    skuCode: row.skuCode.trim() || undefined,
    price: yuanToFen(row.price) ?? 0,
    originalPrice: yuanToFen(row.originalPrice) ?? 0,
    weightGrams: row.weightGrams,
    status: row.status,
  })
  const toOption = (o: OptionForm): HqProductOptionReq => ({
    id: o.id,
    name: o.name.trim(),
    type: o.type,
    required: o.required,
    choices: o.type === 'SELECT' ? o.choices.map((c) => c.trim()).filter((c) => c) : [],
  })
  return {
    categoryId: form.categoryId,
    title: form.title.trim(),
    subtitle: form.subtitle.trim(),
    mainImageKey: form.imageKeys[0] ?? '',
    imageKeys: form.imageKeys,
    detailHtml: form.detailHtml,
    fulfillmentType: form.fulfillmentType,
    presaleLeadMinutes: Math.round(form.presaleHours * 60),
    sevenDayReturn: form.sevenDayReturn,
    freightTemplateId: form.fulfillmentType === 'PICKUP_ONLY' ? null : form.freightTemplateId,
    sort: form.sort,
    skus: [...form.rows.map(toSku), ...form.disabledRows.map(toSku)],
    options: form.options.map(toOption),
  }
}

export interface CategoryOption {
  value: string
  label: string
  children?: CategoryOption[]
}

/** 分类树 → 级联选择器选项（一级分类本身也能选）。 */
export function categoryOptions(tree: CategoryRsp[]): CategoryOption[] {
  return tree.map((c) => ({
    value: c.id,
    label: c.name,
    children: c.children.length ? c.children.map((s) => ({ value: s.id, label: s.name })) : undefined,
  }))
}
