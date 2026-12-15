import type { Address, AddressInput, Region } from '@/api/customer'

/** 省市区连起来；直辖市下的"市辖区"不重复显示（上海市 静安区）。 */
export function regionText(address: Pick<Address, 'provinceName' | 'cityName' | 'districtName'>): string {
  const parts = [address.provinceName, address.cityName === '市辖区' ? null : address.cityName, address.districtName]
  return parts.filter((part): part is string => !!part).join(' ')
}

export function fullAddressText(address: Address): string {
  return [regionText(address), address.detail].filter(Boolean).join(' ')
}

/** 级联选择器的选项。children 为空数组表示"有下级，还没加载"；没有 children 表示末级。 */
export interface RegionOption {
  text: string
  value: string
  children?: RegionOption[]
}

export function toRegionOptions(regions: Region[]): RegionOption[] {
  return regions.map((region) => (region.leaf ? { text: region.name, value: region.code } : { text: region.name, value: region.code, children: [] }))
}

/** 选完的省 / 市 / 区（不设区的市没有第三级）。 */
export interface RegionSelection {
  provinceCode: string
  provinceName: string
  cityCode: string
  cityName: string
  districtCode: string | null
  districtName: string | null
}

/** 把级联选择器选中的各级选项转成地址里的省市区；不足两级返回 null。 */
export function toRegionSelection(selected: Pick<RegionOption, 'text' | 'value'>[]): RegionSelection | null {
  if (selected.length < 2) return null
  const [province, city, district] = selected
  return {
    provinceCode: province.value,
    provinceName: province.text,
    cityCode: city.value,
    cityName: city.text,
    districtCode: district?.value ?? null,
    districtName: district?.text ?? null,
  }
}

export interface AddressForm {
  receiverName: string
  receiverPhone: string
  region: RegionSelection | null
  detail: string
  isDefault: boolean
}

export function emptyAddressForm(): AddressForm {
  return { receiverName: '', receiverPhone: '', region: null, detail: '', isDefault: false }
}

export function toAddressForm(address: Address): AddressForm {
  return {
    receiverName: address.receiverName,
    receiverPhone: address.receiverPhone,
    region: {
      provinceCode: address.provinceCode,
      provinceName: address.provinceName ?? '',
      cityCode: address.cityCode,
      cityName: address.cityName ?? '',
      districtCode: address.districtCode,
      districtName: address.districtName,
    },
    detail: address.detail,
    isDefault: address.isDefault,
  }
}

/** 表单 → 接口入参；地区没选时返回 null。 */
export function toAddressInput(form: AddressForm): AddressInput | null {
  if (!form.region) return null
  return {
    receiverName: form.receiverName.trim(),
    receiverPhone: form.receiverPhone,
    provinceCode: form.region.provinceCode,
    cityCode: form.region.cityCode,
    districtCode: form.region.districtCode,
    detail: form.detail.trim(),
    isDefault: form.isDefault,
  }
}
