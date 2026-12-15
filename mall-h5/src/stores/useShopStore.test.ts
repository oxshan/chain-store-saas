import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useShopStore } from './useShopStore'
import { getSelectedStoreId, setSelectedStoreId } from '@/utils/store'

describe('mall store selection', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  beforeEach(() => {
    setActivePinia(createPinia())
    const entries = new Map<string, string>()
    vi.stubGlobal('localStorage', {
      getItem: (key: string) => entries.get(key) ?? null,
      setItem: (key: string, value: string) => entries.set(key, value),
      removeItem: (key: string) => entries.delete(key),
    })
  })

  it('shares the pickup selection with catalog and keeps shop codes isolated', () => {
    const shop = useShopStore()
    setSelectedStoreId('first', '987654321012345678')
    expect(shop.selectedId('first')).toBe('987654321012345678')
    expect(shop.selectedId('other')).toBeNull()
    shop.selectStore('first', {
      id: '123', code: 'S01', name: '静安店', pickupEnabled: true,
      lat: null, lng: null, address: null, distanceMeters: null,
    })
    expect(getSelectedStoreId('first')).toBe('123')
    expect(shop.selectedId('first', '456')).toBe('456')
    expect(shop.selectedId('first', 'invalid')).toBe('123')
    expect(shop.selectedId('first', '9999999999999999999')).toBe('123')
    shop.clearStore('first')
    expect(getSelectedStoreId('first')).toBeNull()
    expect(shop.selectedId('first')).toBeNull()
  })
})
