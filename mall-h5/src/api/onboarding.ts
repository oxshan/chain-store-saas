import { showFailToast } from 'vant'
import { ApiError, createHttp } from './http'

// 商户入驻申请（免登录）：/api/mall/v1/merchant-applications。申请时还没有店铺，所以不走 mallHttp(shopCode)。
// 类型按后端 OpenAPI 的 mall 分组手写，生成脚本加入后替换。

const http = createHttp({
  baseURL: '/api/mall/v1/merchant-applications',
  getToken: () => null,
  onUnauthorized: () => undefined,
  toast: (message) => showFailToast(message),
})

export type BusinessMode = 'SINGLE' | 'CHAIN'
export type ApplicationStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

export interface ApplicationInput {
  companyName: string
  licenseNo: string
  licenseFileKey: string | null
  contactName: string
  contactPhone: string
  shopName: string
  businessMode: BusinessMode
}

export interface SubmitResult {
  id: string
  status: ApplicationStatus
  resubmitted: boolean
}

/** 被驳回的申请上次填写的内容（营业执照不带出，需要重新上传）。 */
export interface RejectedForm {
  companyName: string
  licenseNo: string
  contactName: string
  contactPhone: string
  shopName: string
  businessMode: BusinessMode
}

export interface ApplicationProgress {
  status: ApplicationStatus
  shopName: string
  businessMode: BusinessMode
  rejectReason: string | null
  submittedAt: string
  reviewedAt: string | null
  shopCode: string | null
  planName: string | null
  planExpireAt: string | null
  /** 只有被驳回时有值 */
  rejectedForm: RejectedForm | null
}

interface PresignedUpload {
  key: string
  url: string
  contentType: string
  /** 签名里写死的大小：上传的内容必须正好是这么多字节（浏览器自动带 Content-Length） */
  contentLength: number
  expiresInSeconds: number
}

/** 后端错误码：文件服务未配置（本地开发环境），此时不收营业执照文件。 */
export const STORAGE_UNAVAILABLE = 119001
/** 后端错误码：没有上传营业执照（文件服务可用时必传）。 */
export const LICENSE_FILE_REQUIRED = 112008
/** 后端错误码：获取验证码太频繁（60 秒 1 次）。 */
export const SMS_CODE_TOO_FREQUENT = 122001
/** 后端错误码：验证码错误或已过期。 */
export const SMS_CODE_INVALID = 122004
/** 后端错误码：该手机号没有入驻申请。 */
export const APPLICATION_NOT_FOUND = 113005

export const LICENSE_TYPES = ['image/jpeg', 'image/png', 'application/pdf']
export const LICENSE_MAX_BYTES = 5 * 1024 * 1024

export const onboardingApi = {
  submit: (input: ApplicationInput) => http.post<SubmitResult>('', input, { silent: true }),

  /** 获取查询进度用的短信验证码。超频时 ApiError.code 为 {@link SMS_CODE_TOO_FREQUENT}，data.retryAfterSeconds 是还要等的秒数。 */
  sendProgressCode: (contactPhone: string) =>
    http.post<{ retryAfterSeconds: number }>('/sms-code', { contactPhone }, { silent: true }),

  /** 查询进度：必须带短信验证码；验证码不对时 ApiError.code 为 {@link SMS_CODE_INVALID}。 */
  progress: (contactPhone: string, code: string) =>
    http.post<ApplicationProgress>('/status-query', { contactPhone, code }, { silent: true }),

  /**
   * 上传营业执照：先向后端要一个直传地址，再把文件直接 PUT 到对象存储（文件不经过后端）。
   *
   * @returns 对象 key，提交申请时作为 licenseFileKey
   * @throws ApiError 文件服务未配置时 code 为 {@link STORAGE_UNAVAILABLE}
   */
  async uploadLicense(file: File): Promise<string> {
    const upload = await http.post<PresignedUpload>('/license-upload-url', { contentType: file.type, size: file.size }, { silent: true })
    const response = await fetch(upload.url, { method: 'PUT', headers: { 'Content-Type': upload.contentType }, body: file })
    if (!response.ok) {
      throw new ApiError(-1, '营业执照上传失败，请重试', response.status, null, null)
    }
    return upload.key
  },
}
