import { onScopeDispose, ref, type Ref } from 'vue'

export interface Countdown {
  /** 剩余秒数；0 表示没有在倒计时 */
  remaining: Ref<number>
  /** 从 seconds 秒开始倒计时；正在倒计时则重新开始 */
  start: (seconds: number) => void
  stop: () => void
}

/**
 * 秒级倒计时（获取验证码按钮用）。按结束时刻计算剩余秒数，页面切到后台、定时器被浏览器降频后回来也是准的。
 */
export function useCountdown(now: () => number = Date.now): Countdown {
  const remaining = ref(0)
  let timer: ReturnType<typeof setInterval> | undefined
  let endAt = 0

  function stop() {
    if (timer !== undefined) {
      clearInterval(timer)
      timer = undefined
    }
    remaining.value = 0
  }

  function tick() {
    const left = Math.ceil((endAt - now()) / 1000)
    if (left <= 0) {
      stop()
    } else {
      remaining.value = left
    }
  }

  function start(seconds: number) {
    stop()
    if (!(seconds > 0)) return
    endAt = now() + seconds * 1000
    remaining.value = Math.ceil(seconds)
    timer = setInterval(tick, 250)
  }

  onScopeDispose(stop)
  return { remaining, start, stop }
}
