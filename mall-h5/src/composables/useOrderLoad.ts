import { ref, shallowRef, watch } from 'vue'
import { ApiError } from '@/api/http'
import { getToken } from '@/api/session'

export function useOrderLoad<Input, Result>(
  input: () => Input | null,
  load: (value: Input, signal: AbortSignal) => Promise<Result>,
) {
  const attempt = ref(0)
  const data = shallowRef<Result | null>(null)
  const loading = ref(false)
  const error = ref('')
  const owner = getToken()
  watch([input, getToken, attempt], async ([value, token], _, cleanup) => {
    data.value = null
    error.value = ''
    loading.value = false
    if (value == null || !token || token !== owner) return
    const controller = new AbortController()
    cleanup(() => controller.abort())
    loading.value = true
    try {
      const result = await load(value, controller.signal)
      if (!controller.signal.aborted) data.value = result
    } catch (reason) {
      if (controller.signal.aborted) return
      error.value = reason instanceof ApiError || reason instanceof OrderDataError
        ? reason.message : '加载失败，请稍后重试'
    } finally {
      if (!controller.signal.aborted) loading.value = false
    }
  }, { immediate: true, flush: 'sync' })
  return { data, loading, error, retry: () => attempt.value++ }
}

export class OrderDataError extends Error {}
