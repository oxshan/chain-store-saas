import { describe, expect, it } from 'vitest'
import type { ApplicationInput } from '@/api/onboarding'
import { isPhone, licenseFileError, normalizeLicenseNo, normalizePhone, validateApplication } from './validate'

const valid: ApplicationInput = {
  companyName: '上海橘子烘焙食品有限公司',
  licenseNo: '91310106MA1FY8829X',
  licenseFileKey: 'license/202612/0123456789abcdef0123456789abcdef.jpg',
  contactName: '陈思远',
  contactPhone: '13800138000',
  shopName: '橘子蛋糕',
  businessMode: 'CHAIN',
}

describe('入驻申请表单校验', () => {
  it('填写完整时没有错误', () => {
    expect(validateApplication(valid, true)).toEqual({})
  })

  it('必填项为空或只有空格时逐项提示', () => {
    const errors = validateApplication(
      { ...valid, companyName: ' ', shopName: '', contactName: '', licenseNo: '', contactPhone: '', licenseFileKey: null },
      true,
    )
    expect(Object.keys(errors).sort()).toEqual(
      ['companyName', 'contactName', 'contactPhone', 'licenseFileKey', 'licenseNo', 'shopName'].sort(),
    )
    expect(errors.licenseFileKey).toBe('请上传营业执照')
  })

  it('文件服务不可用时不要求营业执照', () => {
    expect(validateApplication({ ...valid, licenseFileKey: null }, false)).toEqual({})
  })

  it('信用代码必须是 18 位数字或大写字母', () => {
    expect(validateApplication({ ...valid, licenseNo: '91310106MA1FY8829' }, true).licenseNo).toBeDefined()
    expect(validateApplication({ ...valid, licenseNo: '91310106ma1fy8829x' }, true).licenseNo).toBeDefined()
    expect(normalizeLicenseNo(' 91310106ma1fy8829x ')).toBe('91310106MA1FY8829X')
  })

  it('超长的名称被拒绝', () => {
    expect(validateApplication({ ...valid, shopName: '店'.repeat(65) }, true).shopName).toBe('最长 64 个字符')
    expect(validateApplication({ ...valid, shopName: '店'.repeat(64) }, true).shopName).toBeUndefined()
    expect(validateApplication({ ...valid, companyName: '司'.repeat(129) }, true).companyName).toBe('最长 128 个字符')
  })

  it('手机号允许带空格输入，其他格式不接受', () => {
    expect(isPhone('138 0013 8000')).toBe(true)
    expect(normalizePhone('138 0013 8000')).toBe('13800138000')
    expect(isPhone('12800138000')).toBe(false)
    expect(isPhone('1380013800')).toBe(false)
    expect(isPhone('138001380000')).toBe(false)
    expect(isPhone('')).toBe(false)
  })

  it('营业执照只收 JPG / PNG / PDF，且不超过 5MB', () => {
    expect(licenseFileError({ type: 'image/jpeg', size: 1024 })).toBe('')
    expect(licenseFileError({ type: 'application/pdf', size: 5 * 1024 * 1024 })).toBe('')
    expect(licenseFileError({ type: 'image/png', size: 5 * 1024 * 1024 + 1 })).toBe('文件不能超过 5MB')
    expect(licenseFileError({ type: 'image/gif', size: 10 })).toBe('营业执照只支持 JPG、PNG、PDF')
    expect(licenseFileError({ type: '', size: 10 })).toBe('营业执照只支持 JPG、PNG、PDF')
  })
})
