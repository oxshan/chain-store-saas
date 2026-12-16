import { AxiosError, type AxiosAdapter, type InternalAxiosRequestConfig } from 'axios'
import { effectScope, ref, type EffectScope } from 'vue'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { mallHttp } from '@/api'
import { type CartChange } from '@/api/cart'
import { clearToken, setToken } from '@/api/session'
import { useCart } from './useCart'

vi.mock('@/router', () => ({ default: {} }))

const id = '9007199254740993'
const addition = { hqSkuId: id, qty: 2, options: [{ optionId: '31', value: '一根' }] }
const cases: [CartChange, string, string, unknown][] = [
  [{ kind: 'add', item: addition }, 'post', '/cart/items', { storeId: '11', ...addition }],
  [{ kind: 'update', id, patch: { qty: 3 } }, 'put', `/cart/items/${id}`, { storeId: '11', qty: 3 }],
  [{ kind: 'update', id, patch: { selected: false } }, 'put', `/cart/items/${id}`, { storeId: '11', selected: false }],
  [{ kind: 'selectAll', selected: true }, 'patch', '/cart/selection', { storeId: '11', selected: true }],
  [{ kind: 'delete', id }, 'delete', `/cart/items/${id}`, undefined],
  [{ kind: 'clearInvalid' }, 'post', '/cart/items/clear-invalid', { storeId: '11' }],
]

const key = (config: InternalAxiosRequestConfig) => config.headers.get('Idempotency-Key')
let active: EffectScope

function setup(answer: AxiosAdapter, product = false) {
  vi.stubGlobal('localStorage', { setItem: vi.fn(), removeItem: vi.fn() })
  setToken('customer')
  const store = ref('11')
  const shop = ref('mall')
  const seen: InternalAxiosRequestConfig[] = []
  for (const code of ['mall', 'second']) {
    mallHttp(code).axios.defaults.adapter = config => {
      seen.push(config)
      return answer(config)
    }
  }
  active = effectScope()
  const state = active.run(() => useCart(() => shop.value, () => store.value, product ? () => '21' : undefined))!
  return { ...state, shop, store, seen }
}

afterEach(() => {
  active.stop()
  clearToken()
  vi.unstubAllGlobals()
})

function result(config: InternalAxiosRequestConfig, storeId = '11', selectedQty = 1, code = 0) {
  return {
    status: 200, statusText: 'OK', config, headers: {},
    data: { code, msg: '正在处理', traceId: 'trace', data: { storeId, selectedQty } },
  }
}

describe('购物车请求与幂等', () => {
  it('按商户、门店和顾客读取，不传业务 ID 或幂等键', async () => {
    const state = setup(async config => result(config))
    await vi.waitFor(() => expect(state.cart.value?.selectedQty).toBe(1))
    state.shop.value = 'second'
    expect(state.cart.value).toBeNull()
    await vi.waitFor(() => expect(state.seen).toHaveLength(2))
    expect(state.seen.map(config => config.baseURL)).toEqual(['/api/mall/v1/mall', '/api/mall/v1/second'])
    for (const config of state.seen) {
      expect(config).toMatchObject({ method: 'get', url: '/cart', params: { storeId: '11' } })
      expect(config.data).toBeUndefined()
      expect(config.headers.get('Authorization')).toBe('Bearer customer')
      expect(key(config)).toBeUndefined()
    }
    clearToken()
    expect(state.cart.value).toBeNull()
  })

  it.each(cases)('%j 超时、103002 复用原请求，独立操作换键', async (change, method, url, body) => {
    let count = 0
    const state = setup(async config => {
      if (config.method === 'get') return result(config)
      count++
      if (count === 1) throw new AxiosError('timeout', 'ECONNABORTED', config)
      return result(config, '11', 3, count === 2 ? 103002 : 0)
    }, change.kind === 'add')
    await vi.waitFor(() => expect(state.busy.value).toBe(false))
    await state.change(change)
    expect(state.pending.value).toBeTypeOf('function')
    await state.retry()
    expect(state.error.value).toBe('正在处理')
    await state.retry()
    expect(state.pending.value).toBeNull()
    expect(state.cart.value?.selectedQty).toBe(change.kind === 'add' ? 3 : 1)
    await state.change(change)
    const writes = state.seen.filter(config => config.method !== 'get')
    expect(writes).toHaveLength(4)
    for (const config of writes) {
      expect(config).toMatchObject({ method, url })
      expect(config.data && JSON.parse(config.data)).toEqual(body)
      expect(config.params).toEqual(method === 'delete' ? { storeId: '11' } : undefined)
      expect(config.headers.get('Authorization')).toBe('Bearer customer')
      expect(key(config)).toMatch(/^[A-Za-z0-9_:.-]{8,128}$/)
    }
    expect(new Set(writes.slice(0, 3).map(key)).size).toBe(1)
    expect(key(writes[3])).not.toBe(key(writes[0]))
  })

  it('冻结加购参数，修改后重新加购、换店、业务失败均不沿用原键', async () => {
    let count = 0
    const state = setup(async config => result(config, '11', 0, ++count < 2 ? 103002 : 162002), true)
    const item = structuredClone(addition)
    await state.change({ kind: 'add', item })
    item.options[0].value = '两根'
    await state.retry()
    expect(state.seen[1].data).toEqual(state.seen[0].data)
    expect(state.pending.value).toBeNull()
    await state.change({ kind: 'add', item })
    expect(JSON.parse(state.seen[2].data).options[0].value).toBe('两根')
    state.store.value = '12'
    await state.change({ kind: 'add', item })
    expect(JSON.parse(state.seen[3].data).storeId).toBe('12')
    expect(new Set(state.seen.map(key)).size).toBe(3)
  })
})

describe('门店切换', () => {
  it('换店清除未决重试，快速返回原店也不能重放旧操作', async () => {
    const state = setup(async config => result(config, '11', 0, 103002), true)
    await state.change({ kind: 'add', item: addition })
    expect(state.pending.value).toBeTypeOf('function')
    state.store.value = '12'
    state.store.value = '11'
    await state.retry()
    expect(state.pending.value).toBeNull()
    expect(state.error.value).toBe('')
    expect(state.seen).toHaveLength(1)
    await state.change({ kind: 'add', item: addition })
    expect(key(state.seen[1])).not.toBe(key(state.seen[0]))
  })

  it('旧门店延迟超时不清除当前写锁，不产生错误提示或重试', async () => {
    const requests: (() => void)[] = []
    const state = setup(config => new Promise((resolve, reject) => {
      const first = !requests.length
      requests.push(() => first
        ? reject(new AxiosError('timeout', 'ECONNABORTED', config))
        : resolve(result(config, '12', 5)))
    }), true)
    const old = state.change({ kind: 'add', item: addition })
    await vi.waitFor(() => expect(requests).toHaveLength(1))
    state.store.value = '12'
    const current = state.change({ kind: 'add', item: addition })
    await vi.waitFor(() => expect(requests).toHaveLength(2))
    requests[0]()
    await old
    expect(state.busy.value).toBe(true)
    expect(state.pending.value).toBeNull()
    expect(state.error.value).toBe('')
    requests[1]()
    await current
    expect(state.cart.value).toMatchObject({ storeId: '12', selectedQty: 5 })
  })

  it.each(['read', 'write', 'readError', 'writeError'])('A → B → A 忽略过期 %s，保留最新汇总', async kind => {
    const releases: (() => void)[] = []
    const state = setup(config => {
      const index = releases.length
      config.signal = undefined
      return new Promise(resolve => {
        const error = index !== 2 && kind.endsWith('Error')
        releases.push(() => resolve(result(config, config.params?.storeId ?? '11', index, error ? 103002 : 0)))
      })
    }, kind.startsWith('write'))
    async function issue(expected: number) {
      if (kind.startsWith('write')) void state.change({ kind: 'add', item: addition })
      await vi.waitFor(() => expect(releases).toHaveLength(expected))
    }
    await issue(1)
    state.store.value = '12'
    await issue(2)
    state.store.value = '11'
    await issue(3)
    releases[2]()
    await vi.waitFor(() => expect(state.cart.value?.selectedQty).toBe(2))
    releases[1]()
    releases[0]()
    await new Promise(resolve => setTimeout(resolve, 0))
    expect(state.cart.value?.selectedQty).toBe(2)
    expect(state.error.value).toBe('')
    expect(state.pending.value).toBeNull()
    expect(state.busy.value).toBe(false)
  })
})
