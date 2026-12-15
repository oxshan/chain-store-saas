import type {
  BranchLocationRsp,
  BranchProductListRsp,
  BranchProductPageReq,
  BranchProductRsp,
  BranchProductUpdateReq,
  CategoryRsp,
  CategorySaveReq,
  DistributeTargetRsp,
  FilePresignRsp,
  HqProductListRsp,
  HqProductPageReq,
  HqProductRsp,
  HqProductSaveReq,
  HqProductStatusRsp,
  ProductStatus,
  SyncPolicyOverrideRsp,
  SyncPolicyRsp,
  SyncPolicySaveReq,
  SyncPolicySaveRsp,
  SyncTaskDetailRsp,
  SyncTaskIdRsp,
  SyncTaskRsp,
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
  distributeTargets: () => merchantHttp.get<DistributeTargetRsp[]>(`${HQ}/distribute-targets`),
  distribute: (hqProductIds: string[], locationIds: string[]) =>
    merchantHttp.post<SyncTaskIdRsp>(`${HQ}/distribute`, { hqProductIds, locationIds }),
}

export const syncTaskApi = {
  list: (pageNo: number, pageSize: number) =>
    merchantHttp.get<PageResult<SyncTaskRsp>>('/sync-tasks', { params: { pageNo, pageSize } }),
  get: (id: string) => merchantHttp.get<SyncTaskDetailRsp>(`/sync-tasks/${id}`),
  retry: (id: string) => merchantHttp.post<SyncTaskIdRsp>(`/sync-tasks/${id}/retry`),
}

export const syncPolicyApi = {
  get: () => merchantHttp.get<SyncPolicyRsp>('/sync-policy'),
  save: (body: SyncPolicySaveReq) => merchantHttp.put<SyncPolicySaveRsp>('/sync-policy', body),
  overrides: (fields: string[]) =>
    merchantHttp.get<SyncPolicyOverrideRsp>('/sync-policy/overrides', { params: { fields: fields.join(',') } }),
}

export const branchProductApi = {
  locations: () => merchantHttp.get<BranchLocationRsp[]>('/branch-products/locations'),
  list: (query: BranchProductPageReq) => merchantHttp.get<PageResult<BranchProductListRsp>>('/branch-products', { params: query }),
  get: (id: string) => merchantHttp.get<BranchProductRsp>(`/branch-products/${id}`),
  update: (id: string, body: BranchProductUpdateReq) =>
    merchantHttp.put<BranchProductRsp>(`/branch-products/${id}`, body, { silent: true }),
  followHq: (id: string, fields?: string[]) =>
    merchantHttp.post<BranchProductRsp>(`/branch-products/${id}/follow-hq`, fields ? { fields } : {}),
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
