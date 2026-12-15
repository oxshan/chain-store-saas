import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope } from 'vue'
import { useCountdown } from './useCountdown'

describe('验证码倒计时', () => {
  beforeEach(() => {
    vi.useFakeTimers()
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it('从 60 数到 0 后停止', () => {
    const { remaining, start } = useCountdown()
    expect(remaining.value).toBe(0)

    start(60)
    expect(remaining.value).toBe(60)
    vi.advanceTimersByTime(1000)
    expect(remaining.value).toBe(59)
    vi.advanceTimersByTime(58_000)
    expect(remaining.value).toBe(1)
    vi.advanceTimersByTime(1000)
    expect(remaining.value).toBe(0)
    expect(vi.getTimerCount()).toBe(0)
  })

  it('按结束时刻计算：定时器被挂起一段时间后回来仍然准确', () => {
    let now = 1_000_000
    const { remaining, start } = useCountdown(() => now)
    start(60)

    // 页面在后台 45 秒，期间定时器一次都没触发
    now += 45_000
    vi.advanceTimersByTime(250)
    expect(remaining.value).toBe(15)

    now += 60_000
    vi.advanceTimersByTime(250)
    expect(remaining.value).toBe(0)
  })

  it('重新开始会覆盖上一次；0 或负数不启动', () => {
    const { remaining, start, stop } = useCountdown()
    start(60)
    vi.advanceTimersByTime(10_000)
    start(40)
    expect(remaining.value).toBe(40)
    expect(vi.getTimerCount()).toBe(1)

    start(0)
    expect(remaining.value).toBe(0)
    start(-5)
    expect(remaining.value).toBe(0)
    expect(vi.getTimerCount()).toBe(0)

    start(5)
    stop()
    expect(remaining.value).toBe(0)
    expect(vi.getTimerCount()).toBe(0)
  })

  it('所在作用域销毁时清掉定时器', () => {
    const scope = effectScope()
    scope.run(() => useCountdown().start(60))
    expect(vi.getTimerCount()).toBe(1)

    scope.stop()
    expect(vi.getTimerCount()).toBe(0)
  })
})
