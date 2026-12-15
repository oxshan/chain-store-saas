import { LICENSE_MAX_BYTES, LICENSE_TYPES, type ApplicationInput } from '@/api/onboarding'

// 入驻申请表单的前端校验（规则与后端一致；后端仍会再校验一次）。

export type FormErrors = Partial<Record<keyof ApplicationInput, string>>

/** 用户常带空格输入手机号（138 0013 8000），提交前去掉。 */
export function normalizePhone(value: string): string {
  return value.replace(/\s+/g, '')
}

export function isPhone(value: string): boolean {
  return /^1[3-9]\d{9}$/.test(normalizePhone(value))
}

/** 统一社会信用代码：18 位数字或大写字母；输入的小写字母转成大写。 */
export function normalizeLicenseNo(value: string): string {
  return value.replace(/\s+/g, '').toUpperCase()
}

/**
 * @param licenseRequired 文件服务可用时营业执照必传
 * @returns 字段 → 错误提示；没有错误时为空对象
 */
export function validateApplication(input: ApplicationInput, licenseRequired: boolean): FormErrors {
  const errors: FormErrors = {}
  if (!input.shopName.trim()) {
    errors.shopName = '请填写品牌 / 店铺名称'
  } else if (input.shopName.trim().length > 64) {
    errors.shopName = '最长 64 个字符'
  }
  if (!input.companyName.trim()) {
    errors.companyName = '请填写企业主体全称'
  } else if (input.companyName.trim().length > 128) {
    errors.companyName = '最长 128 个字符'
  }
  if (!/^[0-9A-Z]{18}$/.test(input.licenseNo)) {
    errors.licenseNo = '统一社会信用代码应为 18 位数字或大写字母'
  }
  if (licenseRequired && !input.licenseFileKey) {
    errors.licenseFileKey = '请上传营业执照'
  }
  if (!input.contactName.trim()) {
    errors.contactName = '请填写联系人姓名'
  } else if (input.contactName.trim().length > 64) {
    errors.contactName = '最长 64 个字符'
  }
  if (!isPhone(input.contactPhone)) {
    errors.contactPhone = '请填写正确的手机号'
  }
  return errors
}

/** 营业执照文件检查；通过返回空字符串。 */
export function licenseFileError(file: { type: string; size: number }): string {
  if (!LICENSE_TYPES.includes(file.type)) {
    return '营业执照只支持 JPG、PNG、PDF'
  }
  if (file.size > LICENSE_MAX_BYTES) {
    return '文件不能超过 5MB'
  }
  return ''
}
