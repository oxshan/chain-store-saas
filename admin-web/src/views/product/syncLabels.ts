import type { ProductSyncMode, SyncStatus, SyncTaskStatus, SyncTaskType } from '@/types/product'

export const TASK_TYPE_LABEL: Record<SyncTaskType, string> = {
  DISTRIBUTE: '下发门店',
  UPDATE: '更新同步',
  FORCE_OVERWRITE: '强制覆盖',
  WITHDRAW: '停止下发',
}

export const TASK_STATUS_LABEL: Record<SyncTaskStatus, string> = {
  PENDING: '等待中',
  RUNNING: '同步中',
  SUCCESS: '全部成功',
  PARTIAL_FAILED: '部分失败',
  FAILED: '全部失败',
}

export const TASK_STATUS_TAG: Record<SyncTaskStatus, 'info' | 'warning' | 'success' | 'danger'> = {
  PENDING: 'info',
  RUNNING: 'warning',
  SUCCESS: 'success',
  PARTIAL_FAILED: 'warning',
  FAILED: 'danger',
}

export const SYNC_STATUS_LABEL: Record<SyncStatus, string> = {
  SYNCED: '已同步',
  PENDING: '待同步',
  FAILED: '同步失败',
}

export const SYNC_STATUS_TAG: Record<SyncStatus, 'success' | 'warning' | 'danger'> = {
  SYNCED: 'success',
  PENDING: 'warning',
  FAILED: 'danger',
}

export const SYNC_MODE_LABEL: Record<ProductSyncMode, string> = {
  AUTO: '自动同步',
  MANUAL: '手动拉取',
}

export const FIELD_LABEL: Record<string, string> = {
  price: '门店售价',
  status: '门店上下架',
  title: '商品标题',
  main_image_key: '商品主图',
  detail_html: '商品详情',
  presale_lead_minutes: '预订时长',
}

export function fieldLabel(key: string): string {
  return FIELD_LABEL[key] ?? key
}
