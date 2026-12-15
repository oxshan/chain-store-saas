import type {
  CategoryRsp,
  CategorySaveReq,
  FilePresignRsp,
  HqProductListRsp,
  HqProductPageReq,
  HqProductRsp,
  HqProductSaveReq,
  HqProductStatusRsp,
  ProductStatus,
} from '@/types/product'
import { merchantHttp, type PageResult } from './index'

// 商品（F5 ①）：分类、总部商品库、图片直传。老板 / 管理员可用。

export const categoryApi = {
  tree: () => merchantHttp.get<CategoryRsp[]>('/categories'),
  create: (body: CategorySaveReq) => merchantHttp.post<CategoryRsp>('/categories', body, { silent: true }),
  update: (id: string, body: CategorySaveReq) => merchantHttp.put<CategoryRsp>(`/categories/${id}`, body, { silent: true }),
  remove: (id: string) => merchantHttp.delete<void>(`/categories/${id}`),
}

const HQ = '/hq-products'

export const hqProductApi = {
  list: (query: HqProductPageReq) => merchantHttp.get<PageResult<HqProductListRsp>>(HQ, { params: query }),
  get: (id: string) => merchantHttp.get<HqProductRsp>(`${HQ}/${id}`),
  create: (body: HqProductSaveReq) => merchantHttp.post<HqProductRsp>(HQ, body, { silent: true }),
  update: (id: string, body: HqProductSaveReq) => merchantHttp.put<HqProductRsp>(`${HQ}/${id}`, body, { silent: true }),
  updateStatus: (ids: string[], status: ProductStatus) =>
    merchantHttp.patch<HqProductStatusRsp>(`${HQ}/status`, { ids, status }),
}

/** 对象存储未配置时 /files/presign 返回的错误码 */
export const STORAGE_UNAVAILABLE = 149001

export const fileApi = {
  presign: (contentType: string, contentLength: number) =>
    merchantHttp.post<FilePresignRsp>('/files/presign', { contentType, contentLength }, { silent: true }),
}

/** 按预签名地址把文件直传到对象存储（不经过后端，不走业务请求层）。 */
export async function uploadToStorage(upload: FilePresignRsp, file: Blob): Promise<void> {
  const response = await fetch(upload.url, { method: 'PUT', headers: { 'Content-Type': upload.contentType }, body: file })
  if (!response.ok) {
    throw new Error(`上传失败（${response.status}）`)
  }
}
