import axios, { AxiosError, type AxiosInstance, type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'

/** 后端统一响应体（docs/architecture/api-conventions.md 第 2 节）。 */
export interface ApiEnvelope<T = unknown> {
  code: number
  msg: string
  data: T
  traceId: string | null
}

/** 页码分页响应。 */
export interface PageResult<T> {
  list: T[]
  pageNo: number
  pageSize: number
  total: number
}

/** 游标分页响应。 */
export interface CursorPageResult<T> {
  list: T[]
  nextCursor: string | null
  hasMore: boolean
}

/** 参数校验失败（code 100001）时的 data。 */
export interface ValidationErrors {
  errors: { field: string | null; message: string }[]
}

/** 接口返回了错误：业务错误（HTTP 200、code≠0）或带统一响应体的 HTTP 错误。 */
export class ApiError<T = unknown> extends Error {
  readonly code: number
  readonly httpStatus: number
  readonly data: T | null
  readonly traceId: string | null

  constructor(code: number, msg: string, httpStatus: number, data: T | null, traceId: string | null) {
    super(msg)
    this.name = 'ApiError'
    this.code = code
    this.httpStatus = httpStatus
    this.data = data
    this.traceId = traceId
  }
}

export interface RequestOptions {
  /** 不自动 toast 错误提示，由调用方自己处理（例如表单里就地展示校验错误）。 */
  silent?: boolean
  /** 写操作防重：自动带上 Idempotency-Key 请求头。创建订单、支付、退款、核销等接口必须为 true。 */
  idempotent?: boolean
  /** 自己指定 Idempotency-Key（用户重试同一次操作时复用同一个 key）。 */
  idempotencyKey?: string
}

type Config = AxiosRequestConfig & RequestOptions

export interface HttpDeps {
  baseURL: string
  /** 当前登录 token；未登录返回 null。 */
  getToken: () => string | null
  /** HTTP 401：清理登录态并跳转登录页。 */
  onUnauthorized: () => void
  /** 展示错误提示。 */
  toast: (message: string) => void
  timeoutMs?: number
}

export interface Http {
  get<T>(url: string, config?: Config): Promise<T>
  post<T>(url: string, body?: unknown, config?: Config): Promise<T>
  put<T>(url: string, body?: unknown, config?: Config): Promise<T>
  patch<T>(url: string, body?: unknown, config?: Config): Promise<T>
  delete<T>(url: string, config?: Config): Promise<T>
  readonly axios: AxiosInstance
}

const NETWORK_ERROR = '网络异常，请稍后再试'

function isEnvelope(body: unknown): body is ApiEnvelope {
  return typeof body === 'object' && body !== null && typeof (body as ApiEnvelope).code === 'number' && 'msg' in body
}

/**
 * 创建请求实例。拦截顺序与后端约定一致：先看 HTTP 状态（401 跳登录），再看 code（非 0 toast msg）。
 * 成功时直接返回 data，调用方不用再拆一层。
 */
export function createHttp(deps: HttpDeps): Http {
  const instance = axios.create({ baseURL: deps.baseURL, timeout: deps.timeoutMs ?? 15000 })

  instance.interceptors.request.use((config: InternalAxiosRequestConfig & RequestOptions) => {
    const token = deps.getToken()
    if (token) {
      config.headers.set('Authorization', `Bearer ${token}`)
    }
    if (config.idempotent || config.idempotencyKey) {
      config.headers.set('Idempotency-Key', config.idempotencyKey ?? crypto.randomUUID())
    }
    return config
  })

  instance.interceptors.response.use(
    (response) => {
      const body: unknown = response.data
      if (!isEnvelope(body)) {
        // 不是统一响应体（例如被网关拦下返回了 HTML），按错误处理
        const options = response.config as Config
        if (!options.silent) {
          deps.toast(NETWORK_ERROR)
        }
        return Promise.reject(new ApiError(-1, NETWORK_ERROR, response.status, null, null))
      }
      if (body.code !== 0) {
        const options = response.config as Config
        if (!options.silent) {
          deps.toast(body.msg)
        }
        return Promise.reject(new ApiError(body.code, body.msg, response.status, body.data, body.traceId))
      }
      // 把 data 放回 response.data，下面的包装方法统一取它
      response.data = body.data
      return response
    },
    (error: AxiosError) => {
      const options = (error.config ?? {}) as Config
      const status = error.response?.status ?? 0
      const body = error.response?.data
      if (status === 401) {
        deps.onUnauthorized()
        const msg = isEnvelope(body) ? body.msg : '登录已失效，请重新登录'
        return Promise.reject(new ApiError(isEnvelope(body) ? body.code : -1, msg, 401, null, isEnvelope(body) ? body.traceId : null))
      }
      const msg = isEnvelope(body) ? body.msg : NETWORK_ERROR
      if (!options.silent && !axios.isCancel(error)) {
        deps.toast(msg)
      }
      return Promise.reject(
        new ApiError(isEnvelope(body) ? body.code : -1, msg, status, isEnvelope(body) ? body.data : null, isEnvelope(body) ? body.traceId : null),
      )
    },
  )

  return {
    axios: instance,
    get: <T>(url: string, config?: Config) => instance.get<T>(url, config).then((r) => r.data),
    post: <T>(url: string, body?: unknown, config?: Config) => instance.post<T>(url, body, config).then((r) => r.data),
    put: <T>(url: string, body?: unknown, config?: Config) => instance.put<T>(url, body, config).then((r) => r.data),
    patch: <T>(url: string, body?: unknown, config?: Config) => instance.patch<T>(url, body, config).then((r) => r.data),
    delete: <T>(url: string, config?: Config) => instance.delete<T>(url, config).then((r) => r.data),
  }
}
