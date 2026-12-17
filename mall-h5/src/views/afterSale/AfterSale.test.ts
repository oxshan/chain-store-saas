// @vitest-environment jsdom
import type { InternalAxiosRequestConfig } from 'axios'
import { setImmediate } from 'node:timers/promises'
import Vant from 'vant'
import { createApp, h, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mallHttp, platformMallHttp } from '@/api'
import { clearToken, setToken } from '@/api/session'
import type { components } from '@/types/after-sale'
import AfterSaleDetail from './AfterSaleDetail.vue'
import AfterSaleList from './AfterSaleList.vue'

vi.mock('@/router', () => ({ default: {} }))

const id = '9007199254740999'
const listPath = '/s/orange/after-sales'
const detailPath = `${listPath}/${id}`
const summary: components['schemas']['Summary'] = {
  id, type: 'RETURN_REFUND', status: 'PENDING_RETURN', locationId: '1', locationName: '测试店',
  shopOrderId: '2', orderNo: 'O1', afterSaleNo: 'AS1', refundAmount: 1234, refundPoints: 18,
  createdAt: '2026-12-16T10:00:00+08:00',
}
const detail: components['schemas']['Detail'] = {
  summary, reason: '破损', description: null, rejectReason: null, refundFreightAmount: 200,
  reviewedAt: null, shippedAt: null, refundedAt: null, allowedActions: ['RETURN_SHIPMENT'],
  items: [{ itemOrderId: '3', title: '礼盒', specText: null, quantity: 1, orderItemPayAmount: 1034,
    refundAmount: 1034, refundPoints: 18 }],
  returnShipment: null,
}
const shipped = {
  ...detail, summary: { ...summary, status: 'PENDING_RECEIVE' }, allowedActions: [],
  returnShipment: { companyCode: 'QA', companyName: '测试物流', waybillNo: 'TEST1', trackStateName: '运输中',
    traces: [{ id: '9', traceTime: summary.createdAt, context: '已揽收' }] },
}
const requests: InternalAxiosRequestConfig[] = []
const replies: unknown[] = []
let app: App
const root = document.createElement('div')
const settle = async () => {
  await setImmediate()
  await nextTick()
}
const fail = { code: 1, msg: '订单不存在', data: null }
const ok = (data: unknown) => ({ code: 0, data, msg: '成功' })
const companies = ok([{ name: '测试物流', code: 'QA', providerCode: 'external' }])

async function mount(path: string, ...responses: unknown[]) {
  replies.push(...responses)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/s/:shopCode/after-sales', name: 'after-sale-list', component: AfterSaleList, props: true },
      { path: '/s/:shopCode/after-sales/:id', name: 'after-sale-detail', component: AfterSaleDetail, props: true },
    ],
  })
  await router.push(path)
  app = createApp({ render: () => h(RouterView) })
  app.use(router).use(Vant).mount(root)
  await settle()
  return router
}

function submit(value: string) {
  const select = root.querySelector('select')!
  select.value = 'QA'
  select.dispatchEvent(new Event('change'))
  const input = root.querySelector('input')!
  input.value = value
  input.dispatchEvent(new Event('input'))
  root.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  setToken('fixture')
  requests.length = replies.length = 0
  for (const http of [mallHttp('orange'), mallHttp('other'), platformMallHttp()]) {
    http.axios.defaults.adapter = async config => {
      requests.push(config)
      return { config, status: 200, statusText: 'OK', headers: {}, data: await replies.shift() }
    }
  }
})
afterEach(async () => {
  try {
    app.unmount()
    clearToken()
    await settle()
    await vi.runAllTimersAsync()
    await nextTick()
    expect(vi.getTimerCount()).toBe(0)
  } finally {
    vi.useRealTimers()
  }
})

describe('顾客售后', () => {
  it('切店时取消旧详情，迟到的响应不能恢复旧店表单', async () => {
    let complete!: (response: unknown) => void
    const pending = new Promise(resolve => { complete = resolve })
    const router = await mount(detailPath, pending, fail)
    await router.push(`/s/other/after-sales/${id}`)
    await settle()
    expect(requests[0]?.signal?.aborted).toBe(true)
    complete(ok(detail))
    await settle()
    expect(root.textContent).toContain('订单不存在')
    expect(root.querySelector('form')).toBeNull()
    expect(requests).toHaveLength(2)
  })

  it.each(['REFUNDED', 'REJECTED', 'CANCELLED', 'PENDING_RECEIVE'])('状态 %s 即使动作异常也不可登记', async status => {
    await mount(detailPath, ok({ ...detail, summary: { ...summary, status } }))
    expect(root.textContent).toContain('AS1')
    expect(root.querySelector('form')).toBeNull()
    expect(requests).toHaveLength(1)
  })

  it('保留已加载列表，按原游标重试，切店清空', async () => {
    const router = await mount(listPath,
      ok({ list: [summary], nextCursor: 'opaque+', hasMore: true }), fail,
      ok({ list: [{ ...summary, id: '4', afterSaleNo: 'AS2' }], hasMore: false }),
      ok({ list: [], hasMore: false }),
    )
    expect(root.querySelector('a')?.getAttribute('href')).toContain(detailPath)
    root.querySelector('button')!.click()
    await settle()
    expect(root.textContent).toContain('AS1')
    expect(root.textContent).toContain('订单不存在')
    root.querySelector('button')!.click()
    await settle()
    expect(requests.slice(1).map(request => request.params.cursor)).toEqual(['opaque+', 'opaque+'])
    expect(root.textContent).toContain('AS2')
    await router.push('/s/other/after-sales')
    await settle()
    expect(requests.at(-1)?.baseURL).toBe('/api/mall/v1/other')
    expect(requests.at(-1)?.params.cursor).toBeUndefined()
    expect(root.textContent).toContain('暂无售后记录')
    expect(root.textContent).not.toContain('AS1')
  })

  it('无权无残留，缺少动作不加载物流公司，退出清空详情', async () => {
    const router = await mount(detailPath, ok({ ...detail, allowedActions: [] }), fail, ok(shipped))
    expect(root.querySelector('form')).toBeNull()
    expect(requests).toHaveLength(1)
    await router.push(`/s/other/after-sales/${id}`)
    await settle()
    expect(root.textContent).toContain('订单不存在')
    expect(root.textContent).not.toContain('礼盒')
    root.querySelector('button')!.click()
    await settle()
    expect(root.textContent).toContain('已揽收')
    clearToken()
    await nextTick()
    expect(root.textContent).not.toContain('TEST1')
  })

  it('校验、拦截连点、同内容复用幂等键，修改后换键并重新查询轨迹', async () => {
    await mount(detailPath, ok(detail), companies, fail, fail, ok({}), ok(shipped))
    expect(root.textContent).toContain('¥12.34')
    expect(root.textContent).toContain('¥10.34')
    expect(root.textContent).toContain('¥2.00')
    expect(requests[1]?.baseURL).toBe('/api/mall/v1')
    submit('  ')
    await nextTick()
    expect(root.textContent).toContain('请填写')
    submit(' TEST0 ')
    submit('TEST0')
    await settle()
    expect(requests).toHaveLength(3)
    expect(root.textContent).toContain('订单不存在')
    submit('TEST0')
    await settle()
    submit('TEST1')
    await settle()
    const posts = requests.filter(request => request.method === 'post')
    expect(posts).toHaveLength(3)
    expect(posts[0]?.url).toBe(`/after-sales/${id}/return-shipment`)
    expect(JSON.parse(posts[0]!.data)).toEqual({ companyCode: 'QA', waybillNo: 'TEST0' })
    const keys = posts.map(request => request.headers.get('Idempotency-Key'))
    expect(keys[0]).toBeTruthy()
    expect(keys[0]).toBe(keys[1])
    expect(keys[2]).not.toBe(keys[1])
    expect(requests.at(-1)?.url).toBe(`/after-sales/${id}`)
    expect(root.textContent).toContain('已揽收')
    expect(root.querySelector('form')).toBeNull()
  })

  it('物流字典为空时可恢复，登记成功后读失败只重试查询', async () => {
    await mount(detailPath, ok(detail), ok([]), companies, ok({}), fail, ok(shipped))
    expect(root.textContent).toContain('暂无可选物流公司')
    root.querySelector('button')!.click()
    await settle()
    submit('TEST1')
    await settle()
    expect(root.querySelector('form')).toBeNull()
    root.querySelector('button')!.click()
    await settle()
    expect(root.textContent).toContain('运输中')
    expect(requests.filter(request => request.method === 'post')).toHaveLength(1)
  })
})
