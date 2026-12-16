import { mallHttp } from './index'
import type {
  CursorPage,
  MallCategory,
  MallHome,
  MallLocationHint,
  MallProductCard,
  MallProductDetail,
  MallShopSummary,
  MallStore,
} from '@/types/mall'

export interface StoreListParams {
  lat?: number
  lng?: number
  city?: string
  keyword?: string
}

export interface ProductListParams {
  storeId?: string
  categoryId?: string
  cursor?: string
  pageSize?: number
}

export function mallBrowseApi(shopCode: string) {
  const http = mallHttp(shopCode)
  return {
    shopSummary: (signal?: AbortSignal) => http.get<MallShopSummary>('/shop/summary', { signal, silent: !!signal }),
    listStores: (params?: StoreListParams, signal?: AbortSignal) =>
      http.get<MallStore[]>('/stores', { params, signal, silent: !!signal }),
    reverseLocation: (lat: number, lng: number) =>
      http.get<MallLocationHint>('/location/reverse', { params: { lat, lng }, silent: true }),
    locateByIp: () => http.get<MallLocationHint>('/location/ip', { silent: true }),
    home: (storeId?: string) => http.get<MallHome>('/home', { params: storeId ? { storeId } : undefined }),
    categories: () => http.get<MallCategory[]>('/catalog/categories'),
    listProducts: (params?: ProductListParams) => http.get<CursorPage<MallProductCard>>('/catalog/products', { params }),
    productDetail: (hqProductId: string, storeId?: string, signal?: AbortSignal) =>
      http.get<MallProductDetail>(`/catalog/products/${encodeURIComponent(hqProductId)}`, {
        params: storeId ? { storeId } : undefined,
        signal,
        silent: !!signal,
      }),
  }
}
