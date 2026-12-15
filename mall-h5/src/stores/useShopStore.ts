import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { MallStoreBrief } from '@/types/mall'

const KEY_PREFIX = 'chainstore_mall_store_'

function storageKey(shopCode: string): string {
  return `${KEY_PREFIX}${shopCode}`
}

export const useShopStore = defineStore('shop', () => {
  const storesByShop = ref<Record<string, MallStoreBrief | null>>({})

  function getSelectedStore(shopCode: string): MallStoreBrief | null {
    if (shopCode in storesByShop.value) {
      return storesByShop.value[shopCode] ?? null
    }
    try {
      const raw = localStorage.getItem(storageKey(shopCode))
      if (!raw) return null
      const parsed = JSON.parse(raw) as MallStoreBrief
      if (parsed && typeof parsed.id === 'string' && typeof parsed.name === 'string') {
        storesByShop.value[shopCode] = parsed
        return parsed
      }
    } catch {
      // ignore corrupted storage
    }
    return null
  }

  function selectStore(shopCode: string, store: MallStoreBrief) {
    storesByShop.value[shopCode] = store
    try {
      localStorage.setItem(storageKey(shopCode), JSON.stringify(store))
    } catch {
      // ignore storage quota errors
    }
  }

  function clearStore(shopCode: string) {
    storesByShop.value[shopCode] = null
    try {
      localStorage.removeItem(storageKey(shopCode))
    } catch {
      // ignore
    }
  }

  return {
    getSelectedStore,
    selectStore,
    clearStore,
  }
})
