/** 中国大陆手机号（与后端的校验一致）。 */
const PHONE = /^1[3-9]\d{9}$/
const SMS_CODE = /^\d{6}$/

export function isValidPhone(phone: string): boolean {
  return PHONE.test(phone)
}

export function isValidSmsCode(code: string): boolean {
  return SMS_CODE.test(code)
}

/** 表单校验：返回错误提示，通过返回空串。 */
export function phoneError(phone: string): string {
  if (!phone) return '请输入手机号'
  return isValidPhone(phone) ? '' : '手机号格式不正确'
}

export function smsCodeError(code: string): string {
  if (!code) return '请输入验证码'
  return isValidSmsCode(code) ? '' : '验证码是 6 位数字'
}
