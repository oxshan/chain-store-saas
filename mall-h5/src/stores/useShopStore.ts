import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { MallStoreBrief } from '@/types/mall'
import { getSelectedStoreId, setSelectedStoreId } from '@/utils/store'

const KEY_PREFIX = 'chainstore_mall_store_'

function storageKey(shopCode: string): string {
  return `${KEY_PREFIX}${shopCode}`
}

function validStoreId(value: unknown): value is string {
  return typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)
    && (value.length < 19 || value <= '9223372036854775807')
}

export const useShopStore = defineStore('shop', () => {
  const storesByShop = ref<Record<string, MallStoreBrief | null>>({})

  function selectedId(shopCode: string, query?: unknown): string | null {
    if (validStoreId(query)) return query
    const current = getSelectedStore(shopCode)
    const id = getSelectedStoreId(shopCode)
    return validStoreId(id) ? id : current?.id ?? null
  }

  function getSelectedStore(shopCode: string): MallStoreBrief | null {
    if (shopCode in storesByShop.value) {
      return storesByShop.value[shopCode] ?? null
    }
    try {
      const raw = localStorage.getItem(storageKey(shopCode))
      if (!raw) return null
      const parsed = JSON.parse(raw) as MallStoreBrief
      if (parsed && validStoreId(parsed.id) && typeof parsed.name === 'string') {
        storesByShop.value[shopCode] = parsed
        return parsed
      }
    } catch {
      // ignore corrupted storage
    }
    return null
  }

  function selectStore(shopCode: string, store: MallStoreBrief) {
    setSelectedStoreId(shopCode, store.id)
    storesByShop.value[shopCode] = store
    try {
      localStorage.setItem(storageKey(shopCode), JSON.stringify(store))
    } catch {
      // ignore storage quota errors
    }
  }

  function clearStore(shopCode: string) {
    setSelectedStoreId(shopCode, null)
    storesByShop.value[shopCode] = null
    try {
      localStorage.removeItem(storageKey(shopCode))
    } catch {
      // ignore
    }
  }

  return {
    selectedId,
    getSelectedStore,
    selectStore,
    clearStore,
  }
})
