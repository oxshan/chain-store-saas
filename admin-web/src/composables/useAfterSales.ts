import { computed, onScopeDispose, reactive, ref, watch } from 'vue'
import { ApiError } from '@/api'
import { afterSaleApi } from '@/api/afterSale'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { components } from '@/types/afterSale'

type Schemas = components['schemas']

export const statusLabels: Record<Schemas['Status'], string> = {
  PENDING_REVIEW: '待审核',
  PENDING_RETURN: '待顾客寄回',
  PENDING_RECEIVE: '待确认收货',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
  REJECTED: '已拒绝',
  CANCELLED: '已取消',
}

function message(error: unknown) {
  return error instanceof ApiError ? error.message : '加载失败，请重试'
}

export function useAfterSales() {
  const store = useMerchantContextStore()
  const accessible = computed(() => store.can('after-sale:view') &&
    (store.currentStoreId === null ? !!store.context?.allLocations : !!store.currentStore))
  const filters = reactive({ afterSaleNo: '', orderNo: '' })
  const status = ref<Schemas['Status'] | ''>('')
  const pageNo = ref(1)
  const pageSize = ref(20)
  const rows = ref<Schemas['Summary'][]>([])
  const total = ref(0)
  const pending = ref<number | null>(null)
  const countFailed = ref(false)
  const loading = ref(false)
  const error = ref('')
  const selected = ref('')
  const detail = ref<Schemas['Detail'] | null>(null)
  const detailError = ref('')
  let listVersion = 0
  let detailVersion = 0
  let applied: Pick<Schemas['Query'], 'orderNo' | 'afterSaleNo'> = {}

  async function select(id: string) {
    const version = ++detailVersion
    selected.value = id
    detail.value = null
    detailError.value = ''
    if (!id || !accessible.value || !rows.value.some(row => row.id === id)) return
    try {
      const result = await afterSaleApi.detail(id)
      if (version === detailVersion) detail.value = result
    } catch (cause) {
      if (version === detailVersion) detailError.value = message(cause)
    }
  }

  async function load(page = 1): Promise<void> {
    const version = ++listVersion
    void select('')
    pageNo.value = page
    rows.value = []
    total.value = 0
    pending.value = null
    countFailed.value = false
    error.value = ''
    loading.value = accessible.value
    if (!accessible.value) return
    const scope = { ...applied, storeId: store.currentStoreId ?? undefined }
    const query = { ...scope, status: status.value || undefined, pageNo: page, pageSize: pageSize.value }
    if (query.status !== 'PENDING_REVIEW') {
      void afterSaleApi.list({ ...scope, status: 'PENDING_REVIEW', pageNo: 1, pageSize: 1 })
        .then(result => {
          if (version === listVersion) pending.value = result.total
        })
        .catch(() => {
          if (version === listVersion) countFailed.value = true
        })
    }
    try {
      const result = await afterSaleApi.list(query)
      if (version !== listVersion) return
      if (page > 1 && !result.list.length) return load(1)
      rows.value = result.list
      total.value = result.total
      if (query.status === 'PENDING_REVIEW') pending.value = result.total
      if (result.list.length) void select(result.list[0].id)
    } catch (cause) {
      if (version === listVersion) error.value = message(cause)
    } finally {
      if (version === listVersion) loading.value = false
    }
  }

  function search() {
    applied = { orderNo: filters.orderNo.trim() || undefined, afterSaleNo: filters.afterSaleNo.trim() || undefined }
    return load()
  }

  function reset() {
    filters.orderNo = ''
    filters.afterSaleNo = ''
    status.value = ''
    return search()
  }

  watch([() => store.context, () => store.currentStoreId, accessible], reset, { immediate: true })
  onScopeDispose(() => {
    listVersion++
    detailVersion++
  })
  return {
    accessible, filters, status, pageNo, pageSize, rows, total, pending, countFailed, loading, error,
    selected, detail, detailError, select, load, search, reset,
  }
}
