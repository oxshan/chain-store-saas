<script setup lang="ts">
import { showSuccessToast } from 'vant'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  createAfterSale,
  previewAfterSale,
  type AfterSaleCreateReq,
  type AfterSalePreviewItemRsp,
  type AfterSalePreviewRsp,
  type AfterSaleType,
} from '@/api/afterSale'
import { ApiError } from '@/api/http'
import { getMallOrderDetail } from '@/api/orders'
import { getToken } from '@/api/session'
import type { MallOrderDetail, OrderItemSummary } from '@/types/order'
import {
  AFTER_SALE_DESCRIPTION_MAX_LENGTH,
  AFTER_SALE_PRESET_REASONS,
  AFTER_SALE_REASON_MAX_LENGTH,
  ORDER_STATUS_CONFLICT_CODE,
  defaultAfterSaleType,
  formatAfterSaleSubmitSuccess,
  validateAfterSaleForm,
} from '@/utils/afterSale'
import { validOrderId } from '@/utils/order'
import { formatFenFixed, isValidShopCode } from '@/utils/payment'

interface ItemSelectionState {
  checked: boolean
  quantity: number
}

const props = defineProps<{
  shopCode: string
  shopOrderId: string
}>()

const router = useRouter()

const orderLoading = ref(true)
const orderError = ref('')
const order = ref<MallOrderDetail | null>(null)

const afterSaleType = ref<AfterSaleType>('REFUND_ONLY')
const rowStates = ref<Record<string, ItemSelectionState>>({})
const availableQtyMap = ref<Record<string, number>>({})

const previewLoading = ref(false)
const previewError = ref('')
const previewErrorCode = ref<number | null>(null)
const preview = ref<AfterSalePreviewRsp | null>(null)

const reason = ref('')
const description = ref('')
const submitError = ref('')
const submitting = ref(false)

let orderController: AbortController | null = null
let previewController: AbortController | null = null
let submitController: AbortController | null = null
let previewSeq = 0
let submitAttempt: { signature: string; key: string } | null = null
let unmounted = false

const paramsValid = computed(() => isValidShopCode(props.shopCode) && validOrderId(props.shopOrderId))

const presetReasons = computed(() => AFTER_SALE_PRESET_REASONS[afterSaleType.value])

const selectedItems = computed(() => {
  const currentOrder = order.value
  if (!currentOrder) return []
  return currentOrder.items
    .filter((item) => {
      const state = rowStates.value[item.itemOrderId]
      return Boolean(state?.checked && state.quantity > 0)
    })
    .map((item) => ({
      itemOrderId: item.itemOrderId,
      quantity: rowStates.value[item.itemOrderId].quantity,
    }))
})

const previewItemMap = computed(() => {
  const map: Record<string, AfterSalePreviewItemRsp> = {}
  for (const row of preview.value?.items ?? []) {
    map[row.itemOrderId] = row
  }
  return map
})

const goodsRefundAmount = computed(() => {
  if (!preview.value) return 0
  return Math.max(0, preview.value.refundAmount - preview.value.freightAmount)
})

const reasonLength = computed(() => reason.value.trim().length)
const descriptionLength = computed(() => description.value.trim().length)

const conflictHint = computed(() => {
  if (previewErrorCode.value !== ORDER_STATUS_CONFLICT_CODE || !order.value) return ''
  const current = order.value
  const isVerifiedPickup =
    current.fulfillmentType === 'PICKUP' &&
    (current.status === 'RECEIVED' ||
      current.status === 'COMPLETED' ||
      current.pickupCode?.status === 'USED' ||
      current.pickupCode?.status === 'VERIFIED')
  if (isVerifiedPickup) {
    return '该自提订单已核销，当前状态暂不支持自助申请售后，请联系门店协助处理。'
  }
  if (afterSaleType.value === 'RETURN_REFUND' && current.status === 'PAID') {
    return '当前订单尚未发货，可切换为「仅退款」重新试算。'
  }
  if (
    afterSaleType.value === 'REFUND_ONLY' &&
    (current.status === 'SHIPPED' || current.status === 'RECEIVED')
  ) {
    return '当前订单已发货或已收货，可切换为「退货退款」重新试算。'
  }
  return '当前订单状态或商品可退数量不支持该售后方式，请切换售后类型或调整数量后重试。'
})

const canSubmit = computed(() => {
  return (
    Boolean(order.value) &&
    selectedItems.value.length > 0 &&
    !previewLoading.value &&
    !previewError.value &&
    Boolean(preview.value) &&
    !submitting.value
  )
})

function abortRequests() {
  if (orderController) {
    orderController.abort()
    orderController = null
  }
  if (previewController) {
    previewController.abort()
    previewController = null
  }
  if (submitController) {
    submitController.abort()
    submitController = null
  }
}

function resetAllState() {
  previewSeq += 1
  abortRequests()
  order.value = null
  orderError.value = ''
  rowStates.value = {}
  availableQtyMap.value = {}
  preview.value = null
  previewError.value = ''
  previewErrorCode.value = null
  previewLoading.value = false
  reason.value = ''
  description.value = ''
  submitError.value = ''
  submitting.value = false
  submitAttempt = null
}

function initialItemQuantity(item: OrderItemSummary, type: AfterSaleType): number {
  if (type === 'REFUND_ONLY' && item.remainingShipQty > 0 && item.remainingShipQty < item.quantity) {
    return item.remainingShipQty
  }
  if (type === 'RETURN_REFUND' && item.shippedQty > 0 && item.shippedQty < item.quantity) {
    return item.shippedQty
  }
  return Math.max(1, item.quantity)
}

function initSelectionFromOrder(detail: MallOrderDetail, type: AfterSaleType) {
  const hasOpenItems = detail.items.some((item) => item.status !== 'CLOSED' && item.quantity > 0)
  const next: Record<string, ItemSelectionState> = {}
  for (const item of detail.items) {
    const checked = item.quantity > 0 && (!hasOpenItems || item.status !== 'CLOSED')
    next[item.itemOrderId] = {
      checked,
      quantity: initialItemQuantity(item, type),
    }
  }
  rowStates.value = next
  availableQtyMap.value = {}
}

function itemMaxQty(item: OrderItemSummary): number {
  const available = availableQtyMap.value[item.itemOrderId]
  if (typeof available === 'number') {
    return Math.max(0, Math.min(item.quantity, available))
  }
  return Math.max(1, item.quantity)
}

function isItemChecked(itemOrderId: string): boolean {
  return Boolean(rowStates.value[itemOrderId]?.checked)
}

function getItemQuantity(itemOrderId: string): number {
  return rowStates.value[itemOrderId]?.quantity ?? 1
}

function canDecreaseQty(item: OrderItemSummary): boolean {
  if (submitting.value || !isItemChecked(item.itemOrderId)) return false
  return getItemQuantity(item.itemOrderId) > 1
}

function canIncreaseQty(item: OrderItemSummary): boolean {
  if (submitting.value || !isItemChecked(item.itemOrderId)) return false
  return getItemQuantity(item.itemOrderId) < itemMaxQty(item)
}

function selectType(nextType: AfterSaleType) {
  if (submitting.value || afterSaleType.value === nextType) return
  afterSaleType.value = nextType
  availableQtyMap.value = {}
  submitError.value = ''
  void runPreview()
}

function toggleItem(item: OrderItemSummary, checked: boolean) {
  if (submitting.value) return
  const current = rowStates.value[item.itemOrderId] ?? { checked: false, quantity: 1 }
  rowStates.value = {
    ...rowStates.value,
    [item.itemOrderId]: {
      ...current,
      checked,
    },
  }
  submitError.value = ''
  void runPreview()
}

function stepQty(item: OrderItemSummary, delta: number) {
  if (submitting.value || !isItemChecked(item.itemOrderId)) return
  const current = rowStates.value[item.itemOrderId]
  if (!current) return
  const nextQty = delta > 0
    ? Math.min(itemMaxQty(item), current.quantity + delta)
    : Math.max(1, current.quantity + delta)
  if (nextQty === current.quantity || nextQty < 1) return
  rowStates.value = {
    ...rowStates.value,
    [item.itemOrderId]: {
      ...current,
      quantity: nextQty,
    },
  }
  submitError.value = ''
  void runPreview()
}

function pickPresetReason(preset: string) {
  if (submitting.value) return
  reason.value = preset
  submitError.value = ''
}

async function runPreview() {
  const currentOrder = order.value
  const seq = ++previewSeq
  if (previewController) {
    previewController.abort()
    previewController = null
  }
  previewError.value = ''
  previewErrorCode.value = null
  preview.value = null

  if (!currentOrder || !getToken()) {
    previewLoading.value = false
    return
  }

  const items = selectedItems.value
  if (items.length === 0) {
    previewLoading.value = false
    return
  }

  const controller = new AbortController()
  previewController = controller
  previewLoading.value = true

  try {
    const rsp = await previewAfterSale(
      props.shopCode,
      {
        shopOrderId: currentOrder.shopOrderId,
        type: afterSaleType.value,
        items,
      },
      controller.signal,
    )
    if (unmounted || seq !== previewSeq || controller.signal.aborted) return
    preview.value = rsp
    const nextAvailable: Record<string, number> = { ...availableQtyMap.value }
    for (const row of rsp.items) {
      nextAvailable[row.itemOrderId] = row.availableQuantity
    }
    availableQtyMap.value = nextAvailable
  } catch (err) {
    if (unmounted || seq !== previewSeq || controller.signal.aborted) return
    preview.value = null
    if (err instanceof ApiError) {
      previewErrorCode.value = err.code
      previewError.value = err.message || '售后试算失败，请稍后重试'
    } else {
      previewErrorCode.value = null
      previewError.value = '售后试算失败，请稍后重试'
    }
  } finally {
    if (!unmounted && seq === previewSeq) {
      previewLoading.value = false
    }
  }
}

async function loadOrder() {
  resetAllState()
  if (!paramsValid.value) {
    orderError.value = '订单参数无效'
    orderLoading.value = false
    return
  }
  if (!getToken()) {
    orderLoading.value = false
    return
  }

  const controller = new AbortController()
  orderController = controller
  orderLoading.value = true

  try {
    const detail = await getMallOrderDetail(props.shopCode, props.shopOrderId, controller.signal)
    if (unmounted || controller.signal.aborted || orderController !== controller) return
    order.value = detail
    const defaultType = defaultAfterSaleType(detail)
    afterSaleType.value = defaultType
    initSelectionFromOrder(detail, defaultType)
    orderLoading.value = false
    await runPreview()
  } catch (err) {
    if (unmounted || controller.signal.aborted || orderController !== controller) return
    orderError.value =
      err instanceof ApiError && err.message ? err.message : '订单详情加载失败，请稍后重试'
    orderLoading.value = false
  }
}

async function handleSubmit() {
  if (submitting.value || !order.value) return
  const token = getToken()
  if (!token) return
  if (selectedItems.value.length === 0) {
    submitError.value = '请至少选择一件售后商品'
    return
  }
  if (previewLoading.value || previewError.value || !preview.value) {
    submitError.value = previewError.value || '请等待试算完成后再提交'
    return
  }

  const validated = validateAfterSaleForm(reason.value, description.value)
  if (!validated.ok) {
    submitError.value = validated.error
    return
  }

  const body: AfterSaleCreateReq = {
    shopOrderId: order.value.shopOrderId,
    type: afterSaleType.value,
    items: selectedItems.value.map((item) => ({
      itemOrderId: item.itemOrderId,
      quantity: item.quantity,
    })),
    reason: validated.reason,
    ...(validated.description ? { description: validated.description } : {}),
  }
  const signature = JSON.stringify({ shopCode: props.shopCode, body })
  if (!submitAttempt || submitAttempt.signature !== signature) {
    submitAttempt = { signature, key: crypto.randomUUID() }
  }

  const controller = new AbortController()
  submitController = controller
  submitting.value = true
  submitError.value = ''

  try {
    const created = await createAfterSale(props.shopCode, body, submitAttempt.key, controller.signal)
    if (unmounted || controller.signal.aborted || getToken() !== token) return
    submitAttempt = null
    showSuccessToast(formatAfterSaleSubmitSuccess(created))
    await router.replace({
      name: 'after-sale-detail',
      params: { shopCode: props.shopCode, id: created.id },
    })
  } catch (err) {
    if (unmounted || controller.signal.aborted) return
    submitError.value =
      err instanceof ApiError && err.message ? err.message : '提交售后申请失败，请稍后重试'
    submitting.value = false
  }
}

function goBack() {
  if (paramsValid.value) {
    void router.push({
      name: 'order-detail',
      params: { shopCode: props.shopCode, shopOrderId: props.shopOrderId },
    })
    return
  }
  void router.push({ name: 'order-list', params: { shopCode: props.shopCode } })
}

watch(
  [() => props.shopCode, () => props.shopOrderId, getToken],
  () => {
    void loadOrder()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  abortRequests()
})
</script>

<template>
  <div class="apply-page">
    <van-nav-bar title="申请售后" left-arrow @click-left="goBack" />

    <div v-if="orderLoading" class="state-box">
      <van-loading size="28" vertical>正在加载订单信息...</van-loading>
    </div>

    <div v-else-if="orderError || !order" class="state-box">
      <van-empty image="error" :description="orderError || '订单不存在'">
        <div class="empty-actions">
          <van-button v-if="paramsValid" round size="small" @click="loadOrder">重试</van-button>
          <van-button round size="small" type="primary" @click="goBack">返回订单</van-button>
        </div>
      </van-empty>
    </div>

    <template v-else>
      <main class="content">
        <!-- 售后类型 -->
        <section class="card" data-testid="type-card">
          <h2 class="card-title">选择售后类型</h2>
          <div class="type-grid">
            <button
              type="button"
              class="type-opt"
              :class="{ active: afterSaleType === 'REFUND_ONLY' }"
              :disabled="submitting"
              data-testid="type-REFUND_ONLY"
              @click="selectType('REFUND_ONLY')"
            >
              <span class="type-name">仅退款</span>
              <span class="type-sub">未发货免审极速原路退</span>
            </button>
            <button
              type="button"
              class="type-opt"
              :class="{ active: afterSaleType === 'RETURN_REFUND' }"
              :disabled="submitting"
              data-testid="type-RETURN_REFUND"
              @click="selectType('RETURN_REFUND')"
            >
              <span class="type-name">退货退款</span>
              <span class="type-sub">已发货需商家审核并寄回</span>
            </button>
          </div>
        </section>

        <!-- 商品选择与数量 -->
        <section class="card" data-testid="items-card">
          <div class="card-head">
            <h2 class="card-title">选择售后商品（支持部分退款）</h2>
            <span class="order-badge">
              {{ order.fulfillmentType === 'PICKUP' ? '到店自提' : '快递配送' }}
            </span>
          </div>
          <div class="order-meta">订单编号 {{ order.orderNo }}</div>

          <div
            v-for="item in order.items"
            :key="item.itemOrderId"
            class="item-row"
            :data-testid="`item-row-${item.itemOrderId}`"
          >
            <van-checkbox
              :model-value="isItemChecked(item.itemOrderId)"
              :disabled="submitting"
              :aria-label="`选择${item.title}`"
              :data-testid="`item-check-${item.itemOrderId}`"
              @update:model-value="(val: boolean) => toggleItem(item, val)"
            />

            <img
              v-if="item.imageUrl"
              :src="item.imageUrl"
              :alt="item.title"
              class="item-thumb"
            />
            <div v-else class="item-thumb item-thumb-placeholder" aria-hidden="true">
              <van-icon name="photo-o" size="22" color="var(--sub)" />
            </div>

            <div class="item-info">
              <div class="item-name">{{ item.title }}</div>
              <div class="item-spec">
                {{ item.specText || '标准规格' }} · 共 {{ item.quantity }} 件 · 实付 ¥{{ formatFenFixed(item.payAmount) }}
              </div>
              <div class="item-bottom">
                <span v-if="!isItemChecked(item.itemOrderId)" class="item-status muted">未勾选</span>
                <span
                  v-else-if="previewItemMap[item.itemOrderId]"
                  class="item-status highlight"
                  :data-testid="`item-preview-${item.itemOrderId}`"
                >
                  可退 {{ previewItemMap[item.itemOrderId].availableQuantity }} 件 · 退 ¥{{
                    formatFenFixed(previewItemMap[item.itemOrderId].refundAmount)
                  }}<template v-if="previewItemMap[item.itemOrderId].refundPoints > 0">
                    · {{ previewItemMap[item.itemOrderId].refundPoints }} 积分
                  </template>
                </span>
                <span v-else-if="previewLoading" class="item-status muted">试算中...</span>
                <span v-else class="item-status">已选 {{ getItemQuantity(item.itemOrderId) }} 件</span>

                <div
                  class="stepper"
                  :class="{ disabled: !isItemChecked(item.itemOrderId) || submitting }"
                >
                  <button
                    type="button"
                    class="step-btn"
                    aria-label="减少数量"
                    :disabled="!canDecreaseQty(item)"
                    :data-testid="`qty-dec-${item.itemOrderId}`"
                    @click="stepQty(item, -1)"
                  >
                    −
                  </button>
                  <span class="step-val" :data-testid="`qty-val-${item.itemOrderId}`">
                    {{ getItemQuantity(item.itemOrderId) }}
                  </span>
                  <button
                    type="button"
                    class="step-btn"
                    aria-label="增加数量"
                    :disabled="!canIncreaseQty(item)"
                    :data-testid="`qty-inc-${item.itemOrderId}`"
                    @click="stepQty(item, 1)"
                  >
                    +
                  </button>
                </div>
              </div>
            </div>
          </div>
        </section>

        <!-- 试算退款明细 -->
        <section class="card" data-testid="preview-card">
          <div class="card-head">
            <h2 class="card-title">退款明细</h2>
            <span v-if="previewLoading" class="sub-tag">试算中...</span>
            <span v-else-if="preview" class="sub-tag">按实付比例实时试算</span>
          </div>

          <div v-if="selectedItems.length === 0" class="muted-tip" data-testid="empty-selection-tip">
            请至少勾选一件售后商品以试算可退金额。
          </div>

          <div v-else-if="previewLoading" class="preview-loading">
            <van-loading size="18">正在试算退款金额...</van-loading>
          </div>

          <div v-else-if="previewError" class="preview-error" role="alert" data-testid="preview-error">
            <div class="preview-error-title">{{ previewError }}</div>
            <p v-if="conflictHint" class="preview-error-hint">{{ conflictHint }}</p>
            <van-button
              size="mini"
              round
              plain
              type="primary"
              data-testid="retry-preview-btn"
              @click="runPreview"
            >
              重新试算
            </van-button>
          </div>

          <template v-else-if="preview">
            <div class="kv-row total-row">
              <span>预计现金退款（含运费）</span>
              <span class="refund-amt" data-testid="preview-refund-amount">
                ¥{{ formatFenFixed(preview.refundAmount) }}
              </span>
            </div>
            <div class="kv-row">
              <span>其中商品退款</span>
              <strong>¥{{ formatFenFixed(goodsRefundAmount) }}</strong>
            </div>
            <div class="kv-row">
              <span>其中可退运费</span>
              <strong data-testid="preview-freight-amount">
                ¥{{ formatFenFixed(preview.freightAmount) }}
              </strong>
            </div>
            <div class="kv-row">
              <span>预计退回抵扣积分</span>
              <strong data-testid="preview-refund-points">{{ preview.refundPoints }} 积分</strong>
            </div>
            <div class="policy-tip">
              <template v-if="afterSaleType === 'REFUND_ONLY'">
                未发货仅退款免商家审核，提交后立即发起原路退款；实际退款金额以系统试算为准。
              </template>
              <template v-else>
                退货退款提交后需商家审核同意，审核通过后再寄回商品并填写退货运单号。
              </template>
            </div>
          </template>
        </section>

        <!-- 申请原因与补充说明 -->
        <section class="card" data-testid="reason-card">
          <div class="card-head">
            <h2 class="card-title">申请原因 <span class="required-mark">*</span></h2>
            <span
              class="char-count"
              :class="{ overflow: reasonLength > AFTER_SALE_REASON_MAX_LENGTH }"
            >
              {{ reasonLength }}/{{ AFTER_SALE_REASON_MAX_LENGTH }}
            </span>
          </div>

          <div class="reason-chips">
            <button
              v-for="preset in presetReasons"
              :key="preset"
              type="button"
              class="reason-chip"
              :class="{ active: reason.trim() === preset }"
              :disabled="submitting"
              :data-testid="`reason-chip-${preset}`"
              @click="pickPresetReason(preset)"
            >
              {{ preset }}
            </button>
          </div>

          <input
            v-model="reason"
            type="text"
            class="field-input"
            :disabled="submitting"
            placeholder="请输入申请原因，或点击上方常用原因"
            data-testid="reason-input"
            @input="submitError = ''"
          />

          <div class="field-label-row">
            <span class="field-label">补充说明（选填）</span>
            <span
              class="char-count"
              :class="{ overflow: descriptionLength > AFTER_SALE_DESCRIPTION_MAX_LENGTH }"
            >
              {{ descriptionLength }}/{{ AFTER_SALE_DESCRIPTION_MAX_LENGTH }}
            </span>
          </div>

          <textarea
            v-model="description"
            rows="3"
            class="field-textarea"
            :disabled="submitting"
            placeholder="可补充商品问题、收货情况等说明（选填，最多 500 字）"
            data-testid="description-input"
            @input="submitError = ''"
          />

          <div v-if="submitError" class="submit-error" role="alert" data-testid="submit-error">
            {{ submitError }}
          </div>
        </section>
      </main>

      <!-- 底部提交栏 -->
      <footer class="submit-bar">
        <van-button
          block
          round
          type="primary"
          :loading="submitting"
          :disabled="!canSubmit"
          data-testid="submit-btn"
          @click="handleSubmit"
        >
          <template v-if="preview && !previewLoading && !previewError">
            提交售后申请（¥{{ formatFenFixed(preview.refundAmount) }}）
          </template>
          <template v-else>提交售后申请</template>
        </van-button>
      </footer>
    </template>
  </div>
</template>

<style scoped>
.apply-page {
  min-height: 100vh;
  background: var(--bg);
  color: var(--text);
  display: flex;
  flex-direction: column;
}

.state-box {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 48px 16px;
}

.empty-actions {
  display: flex;
  gap: 10px;
}

.content {
  padding: 12px 12px 92px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card {
  background: var(--card);
  border-radius: 12px;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.card-title {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
}

.order-badge,
.sub-tag {
  font-size: 11px;
  color: var(--sub);
}

.order-meta {
  font-size: 12px;
  color: var(--sub);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.type-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.type-opt {
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 10px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  background: var(--fill);
  text-align: left;
  cursor: pointer;
}

.type-opt.active {
  border-color: var(--brand);
  background: var(--brand-soft);
}

.type-opt:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.type-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
}

.type-opt.active .type-name {
  color: var(--brand);
}

.type-sub {
  font-size: 11px;
  color: var(--sub);
  line-height: 15px;
}

.type-opt.active .type-sub {
  color: var(--brand);
}

.item-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 0;
  border-top: 1px solid var(--line);
}

.item-thumb {
  width: 52px;
  height: 52px;
  border-radius: 8px;
  object-fit: cover;
  flex-shrink: 0;
  background: var(--fill);
}

.item-thumb-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
}

.item-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.item-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
  overflow-wrap: anywhere;
}

.item-spec {
  font-size: 11px;
  color: var(--sub);
}

.item-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 2px;
}

.item-status {
  font-size: 12px;
  color: var(--text2);
}

.item-status.highlight {
  font-weight: 600;
  color: var(--text);
}

.item-status.muted {
  color: var(--sub);
}

.stepper {
  display: inline-flex;
  align-items: center;
  border: 1px solid var(--line);
  border-radius: 6px;
  overflow: hidden;
  flex-shrink: 0;
}

.stepper.disabled {
  opacity: 0.5;
}

.step-btn {
  width: 26px;
  height: 26px;
  border: 0;
  background: var(--fill);
  color: var(--text);
  font-size: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.step-btn:disabled {
  color: var(--sub);
  cursor: not-allowed;
}

.step-val {
  min-width: 28px;
  text-align: center;
  font-size: 12px;
  font-weight: 600;
  color: var(--text);
}

.kv-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 13px;
  color: var(--text2);
}

.kv-row strong {
  color: var(--text);
  font-weight: 600;
}

.total-row {
  padding-bottom: 6px;
  border-bottom: 1px solid var(--line);
}

.refund-amt {
  font-size: 18px;
  font-weight: 800;
  color: var(--brand);
}

.policy-tip {
  background: var(--warning-soft);
  color: var(--warning-text);
  border: 1px solid var(--warning-border);
  border-radius: 8px;
  padding: 8px 10px;
  font-size: 12px;
  line-height: 17px;
}

.muted-tip {
  font-size: 12px;
  color: var(--sub);
}

.preview-loading {
  padding: 12px 0;
  text-align: center;
}

.preview-error {
  background: var(--danger-soft);
  border: 1px solid var(--brand-border);
  border-radius: 8px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}

.preview-error-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--danger);
}

.preview-error-hint {
  margin: 0;
  font-size: 12px;
  color: var(--text2);
  line-height: 17px;
}

.required-mark {
  color: var(--danger);
}

.char-count {
  font-size: 11px;
  color: var(--sub);
}

.char-count.overflow {
  color: var(--danger);
  font-weight: 600;
}

.reason-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.reason-chip {
  border: 1px solid var(--line);
  background: var(--fill);
  color: var(--text2);
  border-radius: 16px;
  padding: 5px 11px;
  font-size: 12px;
  cursor: pointer;
}

.reason-chip.active {
  border-color: var(--brand);
  background: var(--brand-soft);
  color: var(--brand);
  font-weight: 600;
}

.field-input,
.field-textarea {
  width: 100%;
  box-sizing: border-box;
  background: var(--fill);
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 10px 12px;
  font: inherit;
  font-size: 13px;
  color: var(--text);
}

.field-input::placeholder,
.field-textarea::placeholder {
  color: var(--sub);
}

.field-textarea {
  resize: vertical;
  line-height: 1.5;
}

.field-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 4px;
}

.field-label {
  font-size: 13px;
  font-weight: 500;
  color: var(--text2);
}

.submit-error {
  font-size: 12px;
  color: var(--danger);
  background: var(--danger-soft);
  border-radius: 6px;
  padding: 8px 10px;
}

.submit-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  background: var(--card);
  border-top: 1px solid var(--line);
  padding: 10px 14px 16px;
}
</style>
