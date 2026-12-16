<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import { previewPickupCode, verifyPickupCode } from '@/api/staffPickup'
import { getCachedStaffContext } from '@/api/staffSession'
import { useStaffPickupStore } from '@/stores/useStaffPickupStore'
import type { PickupPreview } from '@/types/staff'
import { formatPickupCode, normalizePickupCode } from '@/utils/orderDisplay'
import { formatPickupSchedule } from '@/utils/payment'

const props = defineProps<{
  shopCode: string
  code: string
}>()

const router = useRouter()
const pickupStore = useStaffPickupStore()

const loading = ref(true)
const verifying = ref(false)
const preview = ref<PickupPreview | null>(null)
const verifyIdempotencyKey = ref('')

let activeController: AbortController | null = null
let unmounted = false

const totalQuantity = computed(() =>
  (preview.value?.items ?? []).reduce((sum, item) => sum + item.quantity, 0),
)

const pickupScheduleText = computed(() =>
  formatPickupSchedule(
    preview.value?.pickupDate,
    preview.value?.pickupSlotStart,
    preview.value?.pickupSlotEnd,
  ),
)

const customerDisplay = computed(() => {
  const p = preview.value
  if (!p) return ''
  return [p.customerNickname, p.customerMaskedPhone].filter(Boolean).join(' · ') || '自提顾客'
})

function abortActive() {
  if (activeController) {
    activeController.abort()
    activeController = null
  }
}

function redirectToFailure(code: string, err: unknown) {
  const apiErr = err instanceof ApiError ? err : null
  const msg = err instanceof Error && err.message ? err.message : '核销码无效或当前状态不可核销'
  let title = '无法核销'
  if (msg.includes('门店') || msg.includes('本店')) {
    title = '无法核销：非本店订单'
  } else if (msg.includes('已核销') || msg.includes('重复')) {
    title = '无法核销：该订单已核销'
  } else if (msg.includes('退款') || msg.includes('取消') || msg.includes('关闭')) {
    title = '无法核销：该订单已取消或退款'
  }
  pickupStore.setFailure({
    code,
    errorCode: apiErr?.code ?? null,
    title,
    message: msg,
  })
  void router.replace({
    name: 'staff-result',
    params: { shopCode: props.shopCode },
    query: { status: 'error' },
  })
}

async function loadPreview() {
  abortActive()
  const cleanCode = normalizePickupCode(props.code)
  if (cleanCode.length !== 12) {
    redirectToFailure(props.code, new Error('核销码必须为 12 位数字'))
    return
  }

  loading.value = true
  preview.value = null
  verifyIdempotencyKey.value = crypto.randomUUID()

  const controller = new AbortController()
  activeController = controller

  try {
    const data = await previewPickupCode(cleanCode, controller.signal)
    if (unmounted || controller.signal.aborted) return
    preview.value = data
  } catch (err) {
    if (unmounted || controller.signal.aborted) return
    redirectToFailure(cleanCode, err)
  } finally {
    if (!unmounted && activeController === controller) {
      loading.value = false
    }
  }
}

async function handleVerify() {
  if (!preview.value || verifying.value) return
  verifying.value = true
  const code = preview.value.code
  const qty = totalQuantity.value
  const staff = getCachedStaffContext()?.staff
  const operatorName = staff ? staff.name : '当前店员'

  try {
    const res = await verifyPickupCode(code, verifyIdempotencyKey.value)
    if (unmounted) return
    pickupStore.setSuccess({
      result: res,
      totalQuantity: qty,
      operatorName,
    })
    void router.replace({
      name: 'staff-result',
      params: { shopCode: props.shopCode },
      query: { status: 'success' },
    })
  } catch (err) {
    if (unmounted) return
    redirectToFailure(code, err)
  } finally {
    verifying.value = false
  }
}

function goBack() {
  void router.push({ name: 'staff-home', params: { shopCode: props.shopCode } })
}

watch(
  () => [props.shopCode, props.code] as const,
  () => {
    void loadPreview()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  abortActive()
})
</script>

<template>
  <div class="verify-page">
    <van-nav-bar title="核销确认" left-arrow @click-left="goBack" />

    <div v-if="loading" class="state-box">
      <van-loading size="28" vertical>正在查询核销码...</van-loading>
    </div>

    <template v-else-if="preview">
      <!-- 非预约时段弱提示横幅（仍允许确认核销） -->
      <div
        v-if="preview.outsidePickupSlot"
        class="slot-warning-banner"
        role="status"
        data-testid="outside-slot-banner"
      >
        {{
          preview.outsidePickupSlotTip ||
          `提示：非预约时段（预约 ${pickupScheduleText}），核对无误后仍可放行核销。`
        }}
      </div>

      <main class="content">
        <section class="card">
          <div class="card-head">
            <span class="card-title">待核销订单</span>
            <span class="store-pill">{{ preview.pickupLocationName }}</span>
          </div>

          <div class="kv-row">
            <span class="kv-label">核销码</span>
            <strong class="mono-strong">{{ formatPickupCode(preview.code) }}</strong>
          </div>
          <div class="kv-row">
            <span class="kv-label">预约取货时间</span>
            <strong class="accent-text">{{ pickupScheduleText }}</strong>
          </div>
          <div class="kv-row">
            <span class="kv-label">顾客信息</span>
            <span>{{ customerDisplay }}</span>
          </div>
          <div class="kv-row">
            <span class="kv-label">订单编号</span>
            <span class="mono">{{ preview.shopOrderNo }}</span>
          </div>
          <div v-if="preview.buyerRemark" class="kv-row">
            <span class="kv-label">顾客备注</span>
            <span class="remark">{{ preview.buyerRemark }}</span>
          </div>
        </section>

        <section class="card">
          <div class="card-head">
            <span class="card-title">请核对以下商品明细（共 {{ totalQuantity }} 件）</span>
          </div>

          <div class="items-list">
            <div v-for="item in preview.items" :key="item.itemOrderId" class="item-row">
              <div class="item-thumb" aria-hidden="true">
                <van-icon name="gift-o" size="22" color="var(--brand)" />
              </div>
              <div class="item-info">
                <div class="item-top">
                  <span class="item-title">{{ item.title }}</span>
                  <strong class="item-qty">× {{ item.quantity }}</strong>
                </div>
                <div class="item-spec">规格：{{ item.specText || '标准规格' }}</div>
              </div>
            </div>
          </div>
        </section>

        <div class="cta-wrap">
          <van-button
            type="primary"
            block
            round
            class="verify-btn"
            :loading="verifying"
            :disabled="verifying"
            data-testid="confirm-verify-btn"
            @click="handleVerify"
          >
            确认核销（共 {{ totalQuantity }} 件）
          </van-button>
        </div>
      </main>
    </template>
  </div>
</template>

<style scoped>
.verify-page {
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

.slot-warning-banner {
  background: var(--warning-soft);
  border-bottom: 1px solid var(--warning-border);
  color: var(--warning-text);
  padding: 10px 14px;
  font-size: 13px;
  font-weight: 600;
  line-height: 19px;
}

.content {
  padding: 12px 14px 28px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card {
  background: var(--card);
  border-radius: 14px;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.card-title {
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
}

.store-pill {
  padding: 3px 10px;
  border-radius: 12px;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 12px;
  font-weight: 600;
}

.kv-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
}

.kv-label {
  color: var(--sub);
  flex-shrink: 0;
}

.mono-strong {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 15px;
  font-weight: 800;
  color: var(--text);
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  color: var(--text);
}

.accent-text {
  color: var(--brand);
  font-weight: 700;
}

.remark {
  text-align: right;
  color: var(--text);
}

.items-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.item-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}

.item-thumb {
  width: 52px;
  height: 52px;
  border-radius: 10px;
  background: var(--brand-soft);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.item-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.item-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.item-title {
  font-size: 14px;
  font-weight: 700;
  color: var(--text);
}

.item-qty {
  font-size: 14px;
  color: var(--text);
  flex-shrink: 0;
}

.item-spec {
  font-size: 12px;
  color: var(--sub);
}

.cta-wrap {
  margin-top: 6px;
}

.verify-btn {
  height: 46px;
  font-size: 16px;
  font-weight: 700;
}
</style>
