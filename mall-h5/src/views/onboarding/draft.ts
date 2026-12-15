import type { BusinessMode } from '@/api/onboarding'

/** 被驳回的申请上次填写的内容，加上驳回原因。 */
export interface RejectedDraft {
  companyName: string
  licenseNo: string
  contactName: string
  contactPhone: string
  shopName: string
  businessMode: BusinessMode
  rejectReason: string
}

// 进度查询页通过短信验证码后拿到的被驳回申请，交给申请页回填。只放在内存里：
// 不进地址栏、不进本地存储，刷新页面后需要重新验证手机号才能再带出来。
let draft: RejectedDraft | null = null

export function setRejectedDraft(value: RejectedDraft): void {
  draft = value
}

/** 取出并清空：只回填一次，之后再进申请页是空表单。 */
export function takeRejectedDraft(): RejectedDraft | null {
  const value = draft
  draft = null
  return value
}
