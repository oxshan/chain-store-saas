import { describe, expect, it } from 'vitest'
import { setRejectedDraft, takeRejectedDraft, type RejectedDraft } from './draft'

const draft: RejectedDraft = {
  companyName: '上海橘子烘焙食品有限公司',
  licenseNo: '91310106MA1FY8829X',
  contactName: '陈思远',
  contactPhone: '13800138000',
  shopName: '橘子蛋糕',
  businessMode: 'CHAIN',
  rejectReason: '营业执照扫描件边缘模糊',
}

describe('被驳回申请的回填', () => {
  it('没有验证过手机号时没有可回填的内容', () => {
    expect(takeRejectedDraft()).toBeNull()
  })

  it('只回填一次：取出后即清空', () => {
    setRejectedDraft(draft)
    expect(takeRejectedDraft()).toEqual(draft)
    expect(takeRejectedDraft()).toBeNull()
  })
})
