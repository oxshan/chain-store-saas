import { ref, shallowRef, watch } from 'vue'
import { cartApi, type CartChange } from '@/api/cart'
import { ApiError } from '@/api/http'
import { getToken } from '@/api/session'
import type { Cart } from '@/types/cart'

type Request = () => Promise<Cart>

export function useCart(shop: () => string, store: () => string | null, product?: () => string) {
  const cart = shallowRef<Cart | null>(null)
  const busy = ref(false)
  const error = ref('')
  const pending = shallowRef<Request | null>(null)
  let controller: AbortController

  async function run(request: Request, writing: boolean) {
    const { signal } = controller
    busy.value = true
    error.value = ''
    try {
      const data = await request()
      if (signal.aborted) return
      if (data.storeId !== store()) throw new Error()
      cart.value = data
      pending.value = null
    } catch (cause) {
      if (signal.aborted) return
      error.value = cause instanceof ApiError ? cause.message : '购物车更新失败，请刷新重试'
      const uncertain = cause instanceof ApiError && (cause.httpStatus === 0 || cause.code === 103002)
      pending.value = writing && uncertain ? request : null
    } finally {
      if (!signal.aborted) busy.value = false
    }
  }

  function refresh() {
    const storeId = store()
    if (!storeId || !getToken() || busy.value) return
    pending.value = null
    cart.value = null
    return run(cartApi(shop(), storeId, controller.signal).get, false)
  }

  function change(input: CartChange) {
    const storeId = store()
    if (!storeId || !getToken() || busy.value || pending.value) return
    return run(cartApi(shop(), storeId, controller.signal).prepare(input), true)
  }

  async function retry() {
    if (!pending.value || busy.value) return
    const { signal } = controller
    await run(pending.value, true)
    if (!signal.aborted && !product && !error.value) await refresh()
  }

  function dismiss() {
    if (busy.value) return
    pending.value = null
    error.value = ''
    if (!product) return refresh()
  }

  watch([shop, store, getToken, () => product?.()], (_, __, cleanup) => {
    controller = new AbortController()
    cleanup(() => controller.abort())
    busy.value = false
    cart.value = null
    pending.value = null
    error.value = ''
    if (!product) void refresh()
  }, { immediate: true, flush: 'sync' })

  return { cart, busy, error, pending, change, refresh, retry, dismiss }
}
