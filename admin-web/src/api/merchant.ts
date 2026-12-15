import { merchantHttp } from './index'

// 商户后台接口（/api/merchant/v1）。merchantId 由后端从 token 解析，前端不传。
// 这里只有 F1 用到的部分；类型按后端 OpenAPI 的 merchant 分组手写，生成脚本加入后替换。

export interface ShopStatus {
  name: string
  shopCode: string
  planName: string | null
  planExpireAt: string | null
  planExpired: boolean
}

export const merchantApi = {
  /** 店铺设置里与套餐有关的部分（GET /settings 的子集）。 */
  shopStatus: () => merchantHttp.get<ShopStatus>('/settings'),
}
