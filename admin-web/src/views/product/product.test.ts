import { describe, expect, it } from 'vitest'
import {
  cartesian,
  categoryOptions,
  dimsFromSpecs,
  emptyProductForm,
  presaleText,
  priceRangeText,
  rebuildRows,
  toProductForm,
  toSaveReq,
  validateProductForm,
  yuanToFen,
} from './product'
import type { HqProductRsp } from '@/types/product'

describe('金额', () => {
  it('元转分不丢精度', () => {
    expect(yuanToFen('198')).toBe(19800)
    expect(yuanToFen('0.1')).toBe(10)
    expect(yuanToFen('19.99')).toBe(1999)
    expect(yuanToFen(1.15)).toBe(115)
    expect(yuanToFen('1.234')).toBeNull()
    expect(yuanToFen('-1')).toBeNull()
    expect(yuanToFen('')).toBeNull()
  })

  it('价格区间', () => {
    expect(priceRangeText(19800, 36800)).toBe('¥198 – ¥368')
    expect(priceRangeText(7800, 7800)).toBe('¥78')
    expect(priceRangeText(1999, 2000)).toBe('¥19.99 – ¥20')
  })

  it('提前预订时长', () => {
    expect(presaleText(0)).toBe('现货')
    expect(presaleText(240)).toBe('提前 4 小时')
    expect(presaleText(2880)).toBe('提前 2 天')
    expect(presaleText(90)).toBe('提前 90 分钟')
  })
})

describe('规格与 SKU', () => {
  const dims = [
    { name: '尺寸', values: ['6寸', '8寸'] },
    { name: '口味', values: ['海盐', '红茶'] },
  ]

  it('笛卡尔积按规格项顺序', () => {
    expect(cartesian(dims).map((s) => Object.values(s).join('/'))).toEqual(['6寸/海盐', '6寸/红茶', '8寸/海盐', '8寸/红茶'])
    expect(cartesian([])).toEqual([{}])
  })

  it('重建时保留已填价格，去掉的已有 SKU 变为停用', () => {
    const first = rebuildRows(dims, [], [])
    first.rows[0].price = '198'
    first.rows[3] = { ...first.rows[3], id: '9', price: '268' }
    const second = rebuildRows([{ name: '尺寸', values: ['6寸'] }, { name: '口味', values: ['海盐', '红茶', ' 红茶 ', ''] }], first.rows, [])
    expect(second.rows).toHaveLength(2)
    expect(second.rows[0].price).toBe('198')
    expect(second.disabled).toHaveLength(1)
    expect(second.disabled[0]).toMatchObject({ id: '9', status: 'DISABLED' })

    // 再加回来就重新启用
    const third = rebuildRows(dims, second.rows, second.disabled)
    expect(third.disabled).toHaveLength(0)
    expect(third.rows.find((r) => r.id === '9')).toMatchObject({ status: 'ACTIVE', price: '268' })
  })

  it('从 SKU 还原规格项', () => {
    expect(dimsFromSpecs([{ 尺寸: '6寸', 口味: '海盐' }, { 尺寸: '8寸', 口味: '海盐' }])).toEqual([
      { name: '尺寸', values: ['6寸', '8寸'] },
      { name: '口味', values: ['海盐'] },
    ])
  })
})

describe('表单', () => {
  it('校验', () => {
    const form = emptyProductForm()
    expect(validateProductForm(form)).toBe('请填写商品标题')
    form.title = '蛋糕'
    expect(validateProductForm(form)).toBe('请选择商品分类')
    form.categoryId = '1'
    expect(validateProductForm(form)).toBe('支持快递的商品必须选择运费模板')
    form.fulfillmentType = 'PICKUP_ONLY'
    expect(validateProductForm(form)).toContain('请填写「商品」的售价')
    form.rows[0].price = '0'
    expect(validateProductForm(form)).toContain('至少 0.01 元')
    form.rows[0].price = '9.9'
    expect(validateProductForm(form)).toBe('')
    form.options.push({ name: '蜡烛', type: 'SELECT', required: true, choices: [' '] })
    expect(validateProductForm(form)).toBe('加购项「蜡烛」至少要有一个可选值')
  })

  it('编辑往返：停用的 SKU 原样提交，仅自提不带运费模板', () => {
    const product: HqProductRsp = {
      id: '1', categoryId: '2', title: '蛋糕', subtitle: '', mainImageKey: 'k1', mainImageUrl: null,
      imageKeys: ['k1'], imageUrls: [null], detailHtml: '<p>x</p>', fulfillmentType: 'PICKUP_ONLY',
      presaleLeadMinutes: 240, sevenDayReturn: false, freightTemplateId: null, status: 'ON_SALE', sort: 0,
      contentVersion: 3,
      skus: [
        { id: '11', spec: { 尺寸: '6寸' }, specText: '6寸', skuCode: 'A', originalPrice: 0, price: 19800, weightGrams: 0, status: 'ACTIVE' },
        { id: '12', spec: { 尺寸: '8寸' }, specText: '8寸', skuCode: '', originalPrice: 30000, price: 26800, weightGrams: 0, status: 'DISABLED' },
      ],
      options: [{ id: '21', name: '生日牌', type: 'TEXT', required: false, choices: [] }],
      syncTaskId: null,
      createdAt: '', updatedAt: '',
    }
    const form = toProductForm(product)
    expect(form.presaleHours).toBe(4)
    expect(form.dims).toEqual([{ name: '尺寸', values: ['6寸'] }])
    const req = toSaveReq(form)
    expect(req.presaleLeadMinutes).toBe(240)
    expect(req.freightTemplateId).toBeNull()
    expect(req.skus.map((s) => [s.id, s.price, s.status])).toEqual([['11', 19800, 'ACTIVE'], ['12', 26800, 'DISABLED']])
    expect(req.options[0]).toMatchObject({ id: '21', type: 'TEXT', choices: [] })
    expect(req.mainImageKey).toBe('k1')
  })

  it('分类级联选项', () => {
    expect(categoryOptions([
      { id: '1', parentId: '0', name: '蛋糕', sort: 0, productCount: 0, children: [{ id: '2', parentId: '1', name: '生日', sort: 0, productCount: 1, children: [] }] },
      { id: '3', parentId: '0', name: '面包', sort: 1, productCount: 0, children: [] },
    ])).toEqual([
      { value: '1', label: '蛋糕', children: [{ value: '2', label: '生日' }] },
      { value: '3', label: '面包', children: undefined },
    ])
  })
})
