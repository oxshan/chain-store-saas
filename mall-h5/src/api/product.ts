import type { MallCategory, MallProductCard, MallProductDetail, ShopInfo } from '@/types/product'
import { mallHttp, type CursorPageResult } from './index'

// C 端商品浏览（F5）：免登录。价格、上下架随所选门店变化（共享库存模式所有门店一致）。

export function productApi(shopCode: string) {
  const http = mallHttp(shopCode)
  return {
    shop: () => http.get<ShopInfo>('/shop'),
    categories: () => http.get<MallCategory[]>('/categories'),
    list: (locationId: string, categoryId: string | null, cursor: string | null, pageSize = 20) =>
      http.get<CursorPageResult<MallProductCard>>('/products', {
        params: { locationId, categoryId: categoryId ?? undefined, cursor: cursor ?? undefined, pageSize },
      }),
    detail: (hqProductId: string, locationId: string) =>
      http.get<MallProductDetail>(`/products/${hqProductId}`, { params: { locationId }, silent: true }),
  }
}
