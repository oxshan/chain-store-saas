import { computed, onScopeDispose, reactive, ref, watch } from 'vue'
import { ApiError, type ValidationErrors } from '@/api'
import { afterSaleApi, type RejectAction } from '@/api/afterSale'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { components } from '@/types/afterSale'

type Schemas = components['schemas']

export const RETURN_ADDRESS_MAX_LENGTH = 255

export function validateReturnAddress(
  raw: string,
): { valid: true; value: string } | { valid: false; error: string } {
  const value = raw.trim()
  if (!value) return { valid: false, error: '请填写退货地址' }
  if (value.length > RETURN_ADDRESS_MAX_LENGTH) {
    return { valid: false, error: `退货地址不能超过 ${RETURN_ADDRESS_MAX_LENGTH} 个字符` }
  }
  return { valid: true, value }
}

function formatApproveError(cause: unknown) {
  if (!(cause instanceof ApiError)) return '提交失败，请重试'
  const data = cause.data as ValidationErrors | null
  if (data && Array.isArray(data.errors) && data.errors.length) {
    return data.errors.map(item => item.message).join('；')
  }
  return cause.message || '提交失败，请重试'
}

export const statusLabels: Record<Schemas['Status'], string> = {
  PENDING_REVIEW: '待审核',
  PENDING_RETURN: '待顾客寄回',
  PENDING_RECEIVE: '待确认收货',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
  REJECTED: '已拒绝',
  CANCELLED: '已取消',
}

export function parseAfterSaleStatusQuery(raw: unknown): Schemas['Status'] | '' {
  const value = Array.isArray(raw) ? raw[0] : raw
  if (typeof value === 'string' && value in statusLabels) {
    return value as Schemas['Status']
  }
  return ''
}

export function parseAfterSaleLocationQuery(raw: unknown): string {
  const value = Array.isArray(raw) ? raw[0] : raw
  return typeof value === 'string' ? value.trim() : ''
}

function message(error: unknown) {
  return error instanceof ApiError ? error.message : '加载失败，请重试'
}

export interface UseAfterSalesOptions {
  initialStatus?: Schemas['Status'] | ''
  initialLocationId?: string
}

export function useAfterSales(options: UseAfterSalesOptions = {}) {
  const store = useMerchantContextStore()
  if (
    options.initialLocationId &&
    store.context &&
    store.currentStoreId !== options.initialLocationId &&
    store.context.stores.some((s) => s.id === options.initialLocationId)
  ) {
    if (typeof localStorage !== 'undefined') {
      store.selectStore(options.initialLocationId)
    } else {
      store.currentStoreId = options.initialLocationId
    }
  }
  const accessible = computed(() => store.can('after-sale:view') &&
    (store.currentStoreId === null ? !!store.context?.allLocations : !!store.currentStore))
  const filters = reactive({ afterSaleNo: '', orderNo: '' })
  const initialStatus = options.initialStatus ?? ''
  const status = ref<Schemas['Status'] | ''>(initialStatus)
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
  const canApprove = computed(() => {
    const sale = detail.value
    return !denied.value && accessible.value && store.can('after-sale:manage') && !!sale &&
      sale.summary.id === selected.value && sale.summary.type === 'RETURN_REFUND' &&
      sale.summary.status === 'PENDING_REVIEW' && !!sale.allowedActions?.includes('APPROVE')
  })
  const canConfirmReceipt = computed(() => {
    const sale = detail.value
    return !denied.value && accessible.value && store.can('after-sale:manage') && !!sale &&
      sale.summary.id === selected.value && sale.summary.type === 'RETURN_REFUND' &&
      sale.summary.status === 'PENDING_RECEIVE' && !!sale.allowedActions?.includes('CONFIRM_RECEIPT')
  })
  const reason = ref('')
  const confirming = ref(false)
  const submitting = ref(false)
  const rejectError = ref('')
  const approveDialogOpen = ref(false)
  const returnAddress = ref('')
  const approveTouched = ref(false)
  const approveSubmitting = ref(false)
  const approveError = ref('')
  const confirmReceiptDialogOpen = ref(false)
  const confirmReceiptSubmitting = ref(false)
  const confirmReceiptError = ref('')
  const notice = ref('')
  const noticeFailed = ref(false)
  const trimmedReason = computed(() => reason.value.trim())
  const validReason = computed(() => !!trimmedReason.value && trimmedReason.value.length <= 255)
  const trimmedReturnAddress = computed(() => returnAddress.value.trim())
  const validReturnAddress = computed(() => validateReturnAddress(returnAddress.value).valid)
  const approveValidationError = computed(() => {
    if (!approveTouched.value && !returnAddress.value) return ''
    const checked = validateReturnAddress(returnAddress.value)
    return checked.valid ? '' : checked.error
  })
  let retryKey = ''
  let operationVersion = 0
  let approveRetryKey = ''
  let approveVersion = 0
  let confirmReceiptRetryKey = ''
  let confirmReceiptVersion = 0
  let listVersion = 0
  let detailVersion = 0
  let applied: Pick<Schemas['Query'], 'orderNo' | 'afterSaleNo'> = {}

  watch(trimmedReason, () => {
    retryKey = ''
    confirming.value = false
    rejectError.value = ''
  }, { flush: 'sync' })

  watch(trimmedReturnAddress, () => {
    approveRetryKey = ''
    approveError.value = ''
  }, { flush: 'sync' })

  function clearApproveOperation() {
    approveVersion++
    approveRetryKey = ''
    approveDialogOpen.value = false
    returnAddress.value = ''
    approveTouched.value = false
    approveSubmitting.value = false
    approveError.value = ''
  }

  function clearConfirmReceiptOperation() {
    confirmReceiptVersion++
    confirmReceiptRetryKey = ''
    confirmReceiptDialogOpen.value = false
    confirmReceiptSubmitting.value = false
    confirmReceiptError.value = ''
  }

  function clearOperation() {
    operationVersion++
    retryKey = ''
    reason.value = ''
    confirming.value = false
    submitting.value = false
    rejectError.value = ''
    clearApproveOperation()
    clearConfirmReceiptOperation()
  }

  watch(action, clearOperation, { flush: 'sync' })
  watch(canApprove, (allowed) => {
    if (!allowed) clearApproveOperation()
  }, { flush: 'sync' })
  watch(approveDialogOpen, (open) => {
    if (!open) clearApproveOperation()
  }, { flush: 'sync' })
  watch(canConfirmReceipt, (allowed) => {
    if (!allowed) clearConfirmReceiptOperation()
  }, { flush: 'sync' })
  watch(confirmReceiptDialogOpen, (open) => {
    if (!open) clearConfirmReceiptOperation()
  }, { flush: 'sync' })

  function openConfirmReceiptDialog() {
    if (!canConfirmReceipt.value) return
    clearConfirmReceiptOperation()
    confirmReceiptDialogOpen.value = true
  }

  function closeConfirmReceiptDialog() {
    if (confirmReceiptSubmitting.value) return
    clearConfirmReceiptOperation()
  }

  async function submitConfirmReceipt() {
    if (!canConfirmReceipt.value || confirmReceiptSubmitting.value) return
    const version = confirmReceiptVersion
    const id = selected.value
    confirmReceiptSubmitting.value = true
    confirmReceiptError.value = ''
    try {
      confirmReceiptRetryKey ||= crypto.randomUUID()
      await afterSaleApi.confirmReceipt(id, confirmReceiptRetryKey)
      if (version !== confirmReceiptVersion) return
      clearConfirmReceiptOperation()
      await load(pageNo.value, { id, message: '已确认收货并触发退款' })
    } catch (cause) {
      if (version !== confirmReceiptVersion) return
      confirmReceiptSubmitting.value = false
      if (cause instanceof ApiError &&
        ([401, 403, 404].includes(cause.httpStatus) || [163001, 163003].includes(cause.code))) {
        denied.value = [401, 403].includes(cause.httpStatus)
        clearConfirmReceiptOperation()
        await load(pageNo.value, { id, message: cause.message || '提交失败，请重试', failed: true })
        return
      }
      confirmReceiptError.value = cause instanceof ApiError && cause.message ? cause.message : '提交失败，请重试'
    }
  }

  function openApproveDialog() {
    if (!canApprove.value) return
    clearApproveOperation()
    approveDialogOpen.value = true
  }

  function closeApproveDialog() {
    if (approveSubmitting.value) return
    clearApproveOperation()
  }

  async function submitApprove() {
    if (!canApprove.value || approveSubmitting.value) return
    approveTouched.value = true
    const checked = validateReturnAddress(returnAddress.value)
    if (!checked.valid) return
    const version = approveVersion
    const id = selected.value
    approveSubmitting.value = true
    approveError.value = ''
    try {
      approveRetryKey ||= crypto.randomUUID()
      await afterSaleApi.approve(id, { returnAddress: checked.value }, approveRetryKey)
      if (version !== approveVersion) return
      clearApproveOperation()
      await load(pageNo.value, { id, message: '已同意退货，等待顾客寄回商品' })
    } catch (cause) {
      if (version !== approveVersion) return
      approveSubmitting.value = false
      approveError.value = formatApproveError(cause)
    }
  }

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
  watch(scopeVersion, (_current, prev) => {
    if (prev === undefined) {
      filters.orderNo = ''
      filters.afterSaleNo = ''
      status.value = initialStatus
      void search()
      return
    }
    void reset()
  }, { immediate: true })
  onScopeDispose(invalidate)
  return {
    accessible, filters, status, pageNo, pageSize, rows, total, pending, countFailed, loading, error,
    selected, detail, detailError, select, load, search, reset,
    action, reason, validReason, confirming, submitting, submit, rejectError, notice, noticeFailed,
    canApprove, approveDialogOpen, returnAddress, trimmedReturnAddress, validReturnAddress,
    approveTouched, approveValidationError, approveSubmitting, approveError,
    openApproveDialog, closeApproveDialog, submitApprove,
    canConfirmReceipt, confirmReceiptDialogOpen, confirmReceiptSubmitting, confirmReceiptError,
    openConfirmReceiptDialog, closeConfirmReceiptDialog, submitConfirmReceipt,
  }
}
