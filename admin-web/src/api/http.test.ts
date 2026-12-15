import type { AxiosAdapter, AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { AxiosError } from 'axios'
import { describe, expect, it, vi } from 'vitest'
import { ApiError, createHttp } from './http'

interface Fake {
  status: number
  body: unknown
}

function setup(fake: Fake, token: string | null = 'tok') {
  const toast = vi.fn()
  const onUnauthorized = vi.fn()
  const seen: InternalAxiosRequestConfig[] = []
  const http = createHttp({ baseURL: '/api/x/v1', getToken: () => token, onUnauthorized, toast })
  const adapter: AxiosAdapter = (config) => {
    seen.push(config)
    const response: AxiosResponse = { data: fake.body, status: fake.status, statusText: '', headers: {}, config }
    if (fake.status >= 200 && fake.status < 300) {
      return Promise.resolve(response)
    }
    return Promise.reject(new AxiosError('failed', 'ERR_BAD_RESPONSE', config, null, response))
  }
  http.axios.defaults.adapter = adapter
  return { http, toast, onUnauthorized, seen }
}

const ok = (data: unknown): Fake => ({ status: 200, body: { code: 0, msg: 'ok', data, traceId: 't1' } })

describe('请求层', () => {
  it('成功时直接返回 data，不 toast', async () => {
    const { http, toast } = setup(ok({ id: '9007199254740993' }))

    await expect(http.get('/things/1')).resolves.toEqual({ id: '9007199254740993' })
    expect(toast).not.toHaveBeenCalled()
  })

  it('data 为 null 的成功响应返回 null', async () => {
    const { http } = setup(ok(null))

    await expect(http.delete('/things/1')).resolves.toBeNull()
  })

  it('带上 Authorization；未登录时不带', async () => {
    const withToken = setup(ok(1))
    await withToken.http.get('/a')
    expect(withToken.seen[0].headers.get('Authorization')).toBe('Bearer tok')

    const guest = setup(ok(1), null)
    await guest.http.get('/a')
    expect(guest.seen[0].headers.has('Authorization')).toBe(false)
  })

  it('code≠0（HTTP 200）时 toast msg 并抛出 ApiError', async () => {
    const { http, toast, onUnauthorized } = setup({
      status: 200,
      body: { code: 152001, msg: '库存不足', data: null, traceId: 't2' },
    })

    const error = await http.post('/orders', {}).catch((e: unknown) => e)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ code: 152001, message: '库存不足', httpStatus: 200, traceId: 't2' })
    expect(toast).toHaveBeenCalledExactlyOnceWith('库存不足')
    expect(onUnauthorized).not.toHaveBeenCalled()
  })

  it('参数校验失败时 ApiError 带上 errors', async () => {
    const { http } = setup({
      status: 200,
      body: { code: 100001, msg: '参数校验失败', data: { errors: [{ field: 'title', message: '不能为空' }] }, traceId: 't' },
    })

    const error = (await http.post('/things', {}, { silent: true }).catch((e: unknown) => e)) as ApiError

    expect(error.data).toEqual({ errors: [{ field: 'title', message: '不能为空' }] })
  })

  it('silent 时不 toast，但仍然抛出', async () => {
    const { http, toast } = setup({ status: 200, body: { code: 100001, msg: '参数校验失败', data: null, traceId: 't' } })

    await expect(http.post('/things', {}, { silent: true })).rejects.toBeInstanceOf(ApiError)
    expect(toast).not.toHaveBeenCalled()
  })

  it('HTTP 401 跳登录，不 toast', async () => {
    const { http, toast, onUnauthorized } = setup({
      status: 401,
      body: { code: 101001, msg: '未登录或登录已失效', data: null, traceId: 't3' },
    })

    const error = await http.get('/me').catch((e: unknown) => e)

    expect(onUnauthorized).toHaveBeenCalledOnce()
    expect(toast).not.toHaveBeenCalled()
    expect(error).toMatchObject({ httpStatus: 401, code: 101001 })
  })

  it('HTTP 403 / 500 带统一响应体时 toast 其中的 msg，不跳登录', async () => {
    const forbidden = setup({ status: 403, body: { code: 101002, msg: '无权限访问', data: null, traceId: 't' } })
    await expect(forbidden.http.get('/x')).rejects.toMatchObject({ httpStatus: 403, code: 101002 })
    expect(forbidden.toast).toHaveBeenCalledExactlyOnceWith('无权限访问')
    expect(forbidden.onUnauthorized).not.toHaveBeenCalled()

    const crashed = setup({ status: 500, body: { code: 109001, msg: '系统繁忙，请稍后再试', data: null, traceId: 't' } })
    await expect(crashed.http.get('/x')).rejects.toMatchObject({ httpStatus: 500 })
    expect(crashed.toast).toHaveBeenCalledExactlyOnceWith('系统繁忙，请稍后再试')
  })

  it('响应不是统一响应体（网关错误页等）时给出通用提示', async () => {
    const gateway = setup({ status: 502, body: '<html>Bad Gateway</html>' })
    await expect(gateway.http.get('/x')).rejects.toMatchObject({ httpStatus: 502, code: -1 })
    expect(gateway.toast).toHaveBeenCalledExactlyOnceWith('网络异常，请稍后再试')

    const html200 = setup({ status: 200, body: '<html>captive portal</html>' })
    await expect(html200.http.get('/x')).rejects.toBeInstanceOf(ApiError)
    expect(html200.toast).toHaveBeenCalledExactlyOnceWith('网络异常，请稍后再试')
  })

  it('idempotent 请求自动带 Idempotency-Key，每次不同；可指定 key', async () => {
    const { http, seen } = setup(ok(1))

    await http.post('/orders', {}, { idempotent: true })
    await http.post('/orders', {}, { idempotent: true })
    await http.post('/orders', {}, { idempotencyKey: 'my-key-0001' })
    await http.post('/things', {})

    const keys = seen.map((c) => c.headers.get('Idempotency-Key'))
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}$/)
    expect(keys[1]).toMatch(/^[0-9a-f-]{36}$/)
    expect(keys[0]).not.toBe(keys[1])
    expect(keys[2]).toBe('my-key-0001')
    expect(seen[3].headers.has('Idempotency-Key')).toBe(false)
  })
})
