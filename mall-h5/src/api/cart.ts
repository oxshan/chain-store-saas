import { mallHttp } from './index'
import type { Cart, CartAddition } from '@/types/cart'

export type CartChange =
  | { kind: 'add'; item: CartAddition }
  | { kind: 'update'; id: string; patch: { qty: number } | { selected: boolean } }
  | { kind: 'selectAll'; selected: boolean }
  | { kind: 'delete'; id: string }
  | { kind: 'clearInvalid' }

export function cartApi(shopCode: string, storeId: string, signal: AbortSignal) {
  const http = mallHttp(shopCode)
  const read = { params: { storeId }, silent: true, signal }
  return {
    get: () => http.get<Cart>('/cart', read),
    prepare(change: CartChange) {
      const config = { idempotent: true, idempotencyKey: crypto.randomUUID(), silent: true, signal }
      switch (change.kind) {
        case 'add': {
          const { hqSkuId, qty, options } = change.item
          const body = { storeId, hqSkuId, qty, options: options.map(({ optionId, value }) => ({ optionId, value })) }
          return () => http.post<Cart>('/cart/items', body, config)
        }
        case 'update': {
          const path = `/cart/items/${encodeURIComponent(change.id)}`
          const body = { storeId, ...change.patch }
          return () => http.put<Cart>(path, body, config)
        }
        case 'selectAll': {
          const body = { storeId, selected: change.selected }
          return () => http.patch<Cart>('/cart/selection', body, config)
        }
        case 'delete': {
          const path = `/cart/items/${encodeURIComponent(change.id)}`
          return () => http.delete<Cart>(path, { ...config, params: { storeId } })
        }
        case 'clearInvalid':
          return () => http.post<Cart>('/cart/items/clear-invalid', { storeId }, config)
      }
    },
  }
}
