<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { pickupApi } from '@/api/order'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { PickupPreview, PickupRecord, PickupVerifyRsp } from '@/types/order'
import { formatDateTime, today } from '@/utils/format'
import {
  formatPickupCodeDisplay,
  formatPickupSlot,
  formatYuan,
  normalizePickupCodeInput,
  orderStatusLabel,
  orderStatusTagType,
  pickupCodeStatusLabel,
  validatePickupCode,
} from './order'

const router = useRouter()
const contextStore = useMerchantContextStore()

const stores = computed(() => contextStore.context?.stores ?? [])
const allLocations = computed(() => contextStore.context?.allLocations ?? false)
const currentStoreName = computed(() => contextStore.currentStore?.name ?? '')

// ---------- 核销码查询与确认 ----------
const codeInput = ref('')
const codeInputRef = ref<{ focus: () => void } | null>(null)
const lookupLoading = ref(false)
const lookupError = ref('')
const preview = ref<PickupPreview | null>(null)

const verifying = ref(false)
const verifyError = ref('')
const verifyResult = ref<PickupVerifyRsp | null>(null)
let verifyKey = ''

const totalItemQty = computed(() => (preview.value?.items ?? []).reduce((sum, i) => sum + i.quantity, 0))
const canConfirmVerify = computed(
  () => !!preview.value && preview.value.pickupCodeStatus === 'UNUSED' && preview.value.orderStatus === 'PAID',
)

function handleCodeInput(val: string) {
  const digits = normalizePickupCodeInput(val)
  // 扫码枪一次扫入 12 位数字时自动触发预览查询
  if (/^\d{12}$/.test(digits) && digits !== preview.value?.code) {
    void lookupCode(digits)
  }
}

async function lookupCode(overrideCode?: string) {
  const checked = validatePickupCode(overrideCode ?? codeInput.value)
  if ('error' in checked) {
    lookupError.value = checked.error
    preview.value = null
    return
  }
  lookupError.value = ''
  verifyError.value = ''
  verifyResult.value = null
  lookupLoading.value = true
  try {
    const res = await pickupApi.preview(checked.code)
    preview.value = res
    verifyKey = crypto.randomUUID()
  } catch (e) {
    preview.value = null
    if (e instanceof ApiError) {
      lookupError.value = e.message
    } else {
      throw e
    }
  } finally {
    lookupLoading.value = false
  }
}

async function confirmVerify() {
  if (!preview.value || !canConfirmVerify.value) {
    return
  }
  verifyError.value = ''
  verifying.value = true
  try {
    const res = await pickupApi.verify({ code: preview.value.code }, verifyKey)
    verifyResult.value = res
    preview.value = null
    codeInput.value = ''
    ElMessage.success(`核销成功，订单 ${res.shopOrderNo} 已完成`)
    recordPage.pageNo = 1
    void loadRecords()
  } catch (e) {
    if (e instanceof ApiError) {
      verifyError.value = e.message
      verifyKey = crypto.randomUUID()
    } else {
      throw e
    }
  } finally {
    verifying.value = false
  }
}

function resetWorkbench() {
  codeInput.value = ''
  lookupError.value = ''
  verifyError.value = ''
  preview.value = null
  verifyResult.value = null
  void nextTick(() => {
    codeInputRef.value?.focus()
  })
}

function goOrderDetail(shopOrderId: string) {
  void router.push({ name: 'merchant-order-detail', params: { id: shopOrderId } })
}

// ---------- 今日核销记录 ----------
const todayStr = today()
const recordFilters = reactive<{
  locationId: string
  dateRange: [string, string] | null
}>({
  locationId: '',
  dateRange: [todayStr, todayStr],
})
const recordPage = reactive({ pageNo: 1, pageSize: 10 })
const records = ref<PickupRecord[]>([])
const recordTotal = ref(0)
const recordsLoading = ref(false)

async function loadRecords() {
  recordsLoading.value = true
  try {
    const res = await pickupApi.records({
      pageNo: recordPage.pageNo,
      pageSize: recordPage.pageSize,
      locationId: recordFilters.locationId || contextStore.currentStoreId || undefined,
      from: recordFilters.dateRange?.[0] || undefined,
      to: recordFilters.dateRange?.[1] || undefined,
    })
    records.value = res.list
    recordTotal.value = res.total
  } finally {
    recordsLoading.value = false
  }
}

function searchRecords() {
  recordPage.pageNo = 1
  void loadRecords()
}

function resetRecordFilters() {
  const currentDay = today()
  recordFilters.locationId = ''
  recordFilters.dateRange = [currentDay, currentDay]
  recordPage.pageNo = 1
  void loadRecords()
}

function changeRecordPage(pageNo: number) {
  recordPage.pageNo = pageNo
  void loadRecords()
}

watch(
  () => contextStore.currentStoreId,
  () => {
    recordPage.pageNo = 1
    void loadRecords()
  },
)

onMounted(() => {
  void loadRecords()
})
</script>

<template>
  <div class="pickup-page">
    <div class="page-head">
      <h2>自提核销工作台{{ currentStoreName ? ` · ${currentStoreName}` : '' }}</h2>
      <span class="hint">非预约时段允许核销（弱提示）；超期未取不自动退款</span>
    </div>

    <!-- 核销输入与预览区 -->
    <el-card shadow="never" class="workbench-card">
      <div class="input-label">输入 12 位核销码或使用扫码枪扫码</div>
      <div class="code-row">
        <el-input
          ref="codeInputRef"
          v-model="codeInput"
          class="code-input"
          size="large"
          clearable
          maxlength="16"
          placeholder="请输入或扫描 12 位数字核销码，按回车查询"
          @input="handleCodeInput"
          @keyup.enter="lookupCode()"
          @clear="resetWorkbench"
        />
        <el-button type="primary" size="large" :loading="lookupLoading" @click="lookupCode()">查询订单</el-button>
        <el-button size="large" @click="resetWorkbench">清空</el-button>
      </div>

      <el-alert v-if="lookupError" type="error" :closable="false" show-icon :title="lookupError" class="mt-12" />

      <!-- 核销成功反馈 -->
      <div v-if="verifyResult" class="success-panel mt-16">
        <div class="success-main">
          <div class="success-title">核销成功 · 订单已完成</div>
          <div class="success-desc">
            订单号 <strong class="mono">{{ verifyResult.shopOrderNo }}</strong> ·
            核销码 <strong class="mono">{{ formatPickupCodeDisplay(verifyResult.code) }}</strong> ·
            自提门店 {{ verifyResult.pickupLocationName || '—' }} ·
            核销时间 {{ formatDateTime(verifyResult.verifiedAt) }}
          </div>
          <div v-if="verifyResult.outsidePickupSlot && verifyResult.outsidePickupSlotTip" class="success-note">
            备注：{{ verifyResult.outsidePickupSlotTip }}
          </div>
        </div>
        <div class="success-actions">
          <el-button link type="primary" @click="goOrderDetail(verifyResult.shopOrderId)">查看订单详情</el-button>
          <el-button type="primary" @click="resetWorkbench">继续核销下一笔</el-button>
        </div>
      </div>

      <!-- 核销预览卡片 -->
      <template v-if="preview">
        <!-- 非预约时段黄色弱提示横幅（不拦截核销） -->
        <div v-if="preview.outsidePickupSlot" class="outside-slot-banner mt-16">
          <div class="banner-left">
            <strong>非预约时段提示：</strong>
            <span>{{ preview.outsidePickupSlotTip || '当前不在预约取货时段内，确认备货无误后仍可直接放行核销' }}</span>
          </div>
          <span class="banner-badge">弱提示 · 不拦截核销</span>
        </div>

        <div class="preview-card mt-16">
          <div class="preview-left">
            <div class="preview-head">
              <el-tag :type="orderStatusTagType(preview.orderStatus, 'PICKUP')" size="small">
                {{ orderStatusLabel(preview.orderStatus, 'PICKUP') }}
              </el-tag>
              <span class="preview-order-no">订单号：{{ preview.shopOrderNo }}</span>
              <el-tag
                size="small"
                effect="plain"
                :type="preview.pickupCodeStatus === 'UNUSED' ? 'primary' : preview.pickupCodeStatus === 'USED' ? 'success' : 'info'"
              >
                核销码{{ pickupCodeStatusLabel(preview.pickupCodeStatus) }}
              </el-tag>
            </div>

            <div class="preview-meta">
              <span>自提门店：<strong>{{ preview.pickupLocationName || '—' }}</strong></span>
              <span>
                预约时段：
                <strong class="slot-text">{{ formatPickupSlot(preview.pickupDate, preview.pickupSlotStart, preview.pickupSlotEnd) }}</strong>
              </span>
              <span>买家：{{ preview.customerNickname || '微信用户' }} {{ preview.customerMaskedPhone || '' }}</span>
              <span>实付：<strong>{{ formatYuan(preview.payAmount) }}</strong></span>
            </div>

            <div v-if="preview.buyerRemark" class="preview-remark">买家留言：{{ preview.buyerRemark }}</div>

            <div class="preview-items">
              <div v-for="item in preview.items" :key="item.itemOrderId" class="preview-item-row">
                <div class="item-main">
                  <span class="item-title">{{ item.title }}</span>
                  <span v-if="item.specText" class="item-spec">（{{ item.specText }}）</span>
                </div>
                <div class="item-qty">× {{ item.quantity }}</div>
              </div>
            </div>
          </div>

          <div class="preview-right">
            <template v-if="canConfirmVerify">
              <div class="right-tip">
                {{ preview.outsidePickupSlot ? '非预约时段仍可直接核销' : '核对商品无误后确认核销' }}
              </div>
              <el-button type="primary" size="large" class="verify-btn" :loading="verifying" @click="confirmVerify">
                确认核销（共 {{ totalItemQty }} 件）
              </el-button>
              <div class="right-sub">核销后订单即时变为「已完成」</div>
            </template>
            <template v-else>
              <el-tag :type="preview.pickupCodeStatus === 'USED' ? 'success' : 'info'" size="large">
                {{ pickupCodeStatusLabel(preview.pickupCodeStatus) }}
              </el-tag>
              <div v-if="preview.verifiedAt" class="right-sub">核销时间：{{ formatDateTime(preview.verifiedAt) }}</div>
              <el-button link type="primary" @click="goOrderDetail(preview.shopOrderId)">查看订单详情</el-button>
            </template>
            <el-alert v-if="verifyError" type="error" :closable="false" :title="verifyError" class="mt-12" />
          </div>
        </div>
      </template>
    </el-card>

    <!-- 今日核销记录 -->
    <el-card shadow="never" class="records-card">
      <template #header>
        <div class="records-head">
          <span>核销记录</span>
          <el-form class="records-filters" inline @submit.prevent="searchRecords">
            <el-form-item v-if="stores.length > 0">
              <el-select
                v-model="recordFilters.locationId"
                :placeholder="allLocations ? '门店：全部门店' : '选择门店'"
                clearable
                size="small"
                style="width: 160px"
                @change="searchRecords"
              >
                <el-option v-for="s in stores" :key="s.id" :value="s.id" :label="s.name" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-date-picker
                v-model="recordFilters.dateRange"
                type="daterange"
                size="small"
                value-format="YYYY-MM-DD"
                start-placeholder="开始日期"
                end-placeholder="结束日期"
                style="width: 230px"
                @change="searchRecords"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" size="small" native-type="submit">查询</el-button>
              <el-button size="small" @click="resetRecordFilters">重置为今日</el-button>
            </el-form-item>
          </el-form>
        </div>
      </template>

      <el-table v-loading="recordsLoading" :data="records" row-key="pickupCodeId" empty-text="当前条件下暂无核销记录">
        <el-table-column label="核销时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.verifiedAt) }}</template>
        </el-table-column>
        <el-table-column label="核销码" width="155">
          <template #default="{ row }">
            <span class="mono">{{ formatPickupCodeDisplay(row.code) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="订单编号" min-width="180">
          <template #default="{ row }">
            <button type="button" class="order-link" @click="goOrderDetail(row.shopOrderId)">{{ row.shopOrderNo }}</button>
          </template>
        </el-table-column>
        <el-table-column label="自提门店" min-width="130">
          <template #default="{ row }">{{ row.pickupLocationName || '—' }}</template>
        </el-table-column>
        <el-table-column label="买家" min-width="150">
          <template #default="{ row }">
            {{ row.customerNickname || '微信用户' }}
            <span class="sub-phone">{{ row.customerMaskedPhone || '' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="商品明细" min-width="200">
          <template #default="{ row }">
            <span>{{ row.itemSummary || '—' }}</span>
            <span v-if="row.totalQuantity > 0" class="sub-phone">（共 {{ row.totalQuantity }} 件）</span>
          </template>
        </el-table-column>
        <el-table-column label="实付金额" width="110" align="right">
          <template #default="{ row }">{{ formatYuan(row.payAmount) }}</template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-if="recordTotal > recordPage.pageSize"
        class="pager"
        layout="total, prev, pager, next"
        :total="recordTotal"
        :page-size="recordPage.pageSize"
        :current-page="recordPage.pageNo"
        @current-change="changeRecordPage"
      />
    </el-card>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.workbench-card {
  margin-bottom: 16px;
}
.input-label {
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 10px;
}
.code-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.code-input {
  max-width: 460px;
}
.code-input :deep(.el-input__inner) {
  font-size: 18px;
  font-weight: 600;
  letter-spacing: 1px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
}
.mt-12 {
  margin-top: 12px;
}
.mt-16 {
  margin-top: 16px;
}
.outside-slot-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  border-radius: 6px;
  background: var(--cs-warn-bg);
  border: 1px solid var(--cs-warn-border);
  color: var(--cs-warn-text);
  font-size: 13px;
}
.banner-badge {
  flex: none;
  font-size: 12px;
  font-weight: 600;
}
.preview-card {
  display: flex;
  gap: 20px;
  padding: 16px;
  border-radius: 8px;
  border: 1px solid var(--cs-banner-border);
  background: var(--cs-banner-bg);
}
@media (max-width: 960px) {
  .preview-card {
    flex-direction: column;
  }
}
.preview-left {
  flex: 1;
  min-width: 0;
}
.preview-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.preview-order-no {
  font-size: 15px;
  font-weight: 600;
}
.preview-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  margin-top: 10px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.slot-text {
  color: var(--el-color-primary);
}
.preview-remark {
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.preview-items {
  margin-top: 12px;
  background: var(--el-color-white);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 6px 12px;
}
.preview-item-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 6px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
  font-size: 13px;
}
.preview-item-row:last-child {
  border-bottom: 0;
}
.item-title {
  font-weight: 500;
}
.item-spec {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.item-qty {
  font-weight: 600;
  margin-left: 12px;
}
.preview-right {
  width: 240px;
  flex: none;
  border-left: 1px dashed var(--el-border-color);
  padding-left: 20px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  gap: 8px;
}
.right-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-align: center;
}
.verify-btn {
  width: 100%;
}
.right-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-align: center;
}
.success-panel {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 16px;
  border-radius: 8px;
  background: var(--cs-success-bg);
  border: 1px solid var(--cs-success-border);
  color: var(--cs-success-text);
}
.success-title {
  font-size: 15px;
  font-weight: 600;
}
.success-desc {
  margin-top: 4px;
  font-size: 13px;
  color: var(--el-text-color-primary);
}
.success-note {
  margin-top: 4px;
  font-size: 12px;
  color: var(--cs-warn-text);
}
.success-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}
.records-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 14px;
  font-weight: 600;
}
.records-filters :deep(.el-form-item) {
  margin-bottom: 0;
  margin-right: 8px;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
}
.order-link {
  border: 0;
  padding: 0;
  background: transparent;
  color: var(--el-color-primary);
  font-size: 13px;
  cursor: pointer;
}
.order-link:hover {
  text-decoration: underline;
}
.sub-phone {
  margin-left: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.pager {
  margin-top: 14px;
  justify-content: flex-end;
}
</style>
