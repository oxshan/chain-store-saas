import { describe, expect, it } from 'vitest'
import type { Address } from '@/api/customer'
import {
  emptyAddressForm,
  fullAddressText,
  regionText,
  toAddressForm,
  toAddressInput,
  toRegionOptions,
  toRegionSelection,
} from './address'

const shanghai: Address = {
  id: '9007199254740993',
  receiverName: '林知夏',
  receiverPhone: '13800138000',
  provinceCode: '310000',
  provinceName: '上海市',
  cityCode: '310100',
  cityName: '市辖区',
  districtCode: '310106',
  districtName: '静安区',
  detail: '南京西路 1 号',
  isDefault: true,
}

const dongguan: Address = {
  ...shanghai,
  provinceCode: '440000',
  provinceName: '广东省',
  cityCode: '441900',
  cityName: '东莞市',
  districtCode: null,
  districtName: null,
}

describe('地址展示', () => {
  it('直辖市不重复显示"市辖区"', () => {
    expect(regionText(shanghai)).toBe('上海市 静安区')
    expect(fullAddressText(shanghai)).toBe('上海市 静安区 南京西路 1 号')
  })

  it('不设区的市只到市；名称缺失时不出现多余空格', () => {
    expect(regionText(dongguan)).toBe('广东省 东莞市')
    expect(regionText({ provinceName: null, cityName: null, districtName: null })).toBe('')
    expect(fullAddressText({ ...shanghai, provinceName: null, cityName: null, districtName: null })).toBe('南京西路 1 号')
  })
})

describe('省市区级联', () => {
  it('有下级的选项带空 children（待加载），末级没有 children', () => {
    expect(
      toRegionOptions([
        { code: '440100', name: '广州市', level: 2, leaf: false },
        { code: '441900', name: '东莞市', level: 2, leaf: true },
      ]),
    ).toEqual([
      { text: '广州市', value: '440100', children: [] },
      { text: '东莞市', value: '441900' },
    ])
    expect(toRegionOptions([])).toEqual([])
  })

  it('三级选完得到省市区；两级（不设区的市）区为 null；不足两级无效', () => {
    expect(
      toRegionSelection([
        { text: '上海市', value: '310000' },
        { text: '市辖区', value: '310100' },
        { text: '静安区', value: '310106' },
      ]),
    ).toEqual({
      provinceCode: '310000',
      provinceName: '上海市',
      cityCode: '310100',
      cityName: '市辖区',
      districtCode: '310106',
      districtName: '静安区',
    })
    expect(
      toRegionSelection([
        { text: '广东省', value: '440000' },
        { text: '东莞市', value: '441900' },
      ]),
    ).toMatchObject({ cityCode: '441900', districtCode: null, districtName: null })
    expect(toRegionSelection([{ text: '广东省', value: '440000' }])).toBeNull()
    expect(toRegionSelection([])).toBeNull()
  })
})

describe('地址表单', () => {
  it('编辑时回填，提交时去掉首尾空格并保持 ID / 编码为字符串', () => {
    const form = toAddressForm(shanghai)
    expect(form.region?.districtCode).toBe('310106')
    form.receiverName = '  王五 '
    form.detail = ' 天河路 2 号  '
    form.isDefault = false

    expect(toAddressInput(form)).toEqual({
      receiverName: '王五',
      receiverPhone: '13800138000',
      provinceCode: '310000',
      cityCode: '310100',
      districtCode: '310106',
      detail: '天河路 2 号',
      isDefault: false,
    })
  })

  it('不设区的市提交时 districtCode 为 null', () => {
    expect(toAddressInput(toAddressForm(dongguan))?.districtCode).toBeNull()
  })

  it('没选地区时不能提交', () => {
    const form = emptyAddressForm()
    expect(form).toEqual({ receiverName: '', receiverPhone: '', region: null, detail: '', isDefault: false })
    expect(toAddressInput(form)).toBeNull()
  })
})
