import { computed, onScopeDispose, reactive, ref, watch } from 'vue'
import { ApiError } from '@/api'
import { afterSaleApi, type RejectAction } from '@/api/afterSale'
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
  const denied = ref(false)
  const action = computed<RejectAction | null>(() => {
    const sale = detail.value
    if (denied.value || !accessible.value || !store.can('after-sale:manage') || !sale ||
      sale.summary.id !== selected.value || sale.summary.type !== 'RETURN_REFUND') return null
    if (sale.summary.status === 'PENDING_REVIEW' && sale.allowedActions?.includes('REJECT')) return 'REJECT'
    if (sale.summary.status === 'PENDING_RECEIVE' && sale.allowedActions?.includes('REJECT_RECEIPT')) return 'REJECT_RECEIPT'
    return null
  })
  const reason = ref('')
  const confirming = ref(false)
  const submitting = ref(false)
  const rejectError = ref('')
  const notice = ref('')
  const noticeFailed = ref(false)
  const trimmedReason = computed(() => reason.value.trim())
  const validReason = computed(() => !!trimmedReason.value && trimmedReason.value.length <= 255)
  let retryKey = ''
  let operationVersion = 0
  let listVersion = 0
  let detailVersion = 0
  let applied: Pick<Schemas['Query'], 'orderNo' | 'afterSaleNo'> = {}

  watch(trimmedReason, () => {
    retryKey = ''
    confirming.value = false
    rejectError.value = ''
  }, { flush: 'sync' })

  function clearOperation() {
    operationVersion++
    retryKey = ''
    reason.value = ''
    confirming.value = false
    submitting.value = false
    rejectError.value = ''
  }

  watch(action, clearOperation, { flush: 'sync' })

  async function submit() {
    if (!action.value || !validReason.value || !confirming.value || submitting.value) return
    const version = operationVersion
    const id = selected.value
    const label = action.value === 'REJECT' ? '已拒绝申请' : '已拒收退货'
    submitting.value = true
    rejectError.value = ''
    try {
      retryKey ||= crypto.randomUUID()
      await afterSaleApi.reject(id, action.value, { reason: trimmedReason.value }, retryKey)
      if (version !== operationVersion) return
      await load(pageNo.value, { id, message: label })
    } catch (cause) {
      if (version !== operationVersion) return
      submitting.value = false
      confirming.value = false
      if (cause instanceof ApiError &&
        ([401, 403, 404].includes(cause.httpStatus) || [163001, 163003].includes(cause.code))) {
        denied.value = [401, 403].includes(cause.httpStatus)
        await load(pageNo.value, { id, message: cause.message, failed: true })
        return
      }
      rejectError.value = cause instanceof ApiError ? cause.message : '提交失败，请重试'
    }
  }

  async function select(id: string) {
    const version = ++detailVersion
    if (selected.value && selected.value !== id) notice.value = ''
    clearOperation()
    selected.value = id
    detail.value = null
    detailError.value = ''
    if (!id || !accessible.value || !rows.value.some(row => row.id === id)) return
    try {
      const result = await afterSaleApi.detail(id)
      if (version !== detailVersion) return
      if (result.summary.id !== id) detailError.value = '售后详情已失效，请重试'
      else detail.value = result
    } catch (cause) {
      if (version === detailVersion) detailError.value = message(cause)
    }
  }

  async function load(page = 1, feedback?: { id: string; message: string; failed?: boolean }): Promise<void> {
    const version = ++listVersion
    void select('')
    notice.value = feedback?.message ?? ''
    noticeFailed.value = !!feedback?.failed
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
      if (page > 1 && !result.list.length) return load(1, feedback)
      rows.value = result.list
      total.value = result.total
      if (query.status === 'PENDING_REVIEW') pending.value = result.total
      if (result.list.length) void select(result.list.find(row => row.id === feedback?.id)?.id ?? result.list[0].id)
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

  const scopeVersion = ref(0)
  function invalidate() {
    listVersion++
    void select('')
    notice.value = ''
  }
  watch([() => store.context, () => store.context?.merchant.id, () => store.currentStoreId, accessible], () => {
    invalidate()
    scopeVersion.value++
  }, { flush: 'sync' })
  watch(() => store.context, () => { denied.value = false }, { flush: 'sync' })
  watch(scopeVersion, reset, { immediate: true })
  onScopeDispose(invalidate)
  return {
    accessible, filters, status, pageNo, pageSize, rows, total, pending, countFailed, loading, error,
    selected, detail, detailError, select, load, search, reset,
    action, reason, validReason, confirming, submitting, submit, rejectError, notice, noticeFailed,
  }
}
