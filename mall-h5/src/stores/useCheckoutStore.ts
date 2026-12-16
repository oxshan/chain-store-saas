import { defineStore } from 'pinia'
import { shallowRef, watch } from 'vue'
import { getToken } from '@/api/session'
import type { Checkout } from '@/utils/order'

export const useCheckoutStore = defineStore('checkout', () => {
  const current = shallowRef<{ key: string; checkout: Checkout } | null>(null)
  watch(getToken, (_, previous) => {
    if (previous) current.value = null
  }, { flush: 'sync' })

  function start(checkout: Checkout) {
    const key = crypto.randomUUID()
    current.value = { key, checkout }
    return { name: 'order-confirm', params: { shopCode: checkout.shop.shopCode }, query: { checkout: key } }
  }

  function find(shopCode: string, key: unknown) {
    const entry = current.value
    return getToken() && entry?.key === key && entry?.checkout.shop.shopCode === shopCode ? entry.checkout : null
  }

  return { current, start, find }
})
