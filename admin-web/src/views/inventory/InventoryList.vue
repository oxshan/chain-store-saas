<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, inject, onMounted, reactive, ref, watch } from 'vue'
import { routeLocationKey } from 'vue-router'
import { ApiError, type ValidationErrors } from '@/api'
import { inventoryApi } from '@/api/inventory'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { StockBizType, StockLedgerRsp, StockRsp } from '@/types/inventory'
import { formatDateTime } from '@/utils/format'
import {
  formatChangeQty,
  isPositiveId,
  resolveStockFiltersFromQuery,
  STOCK_BIZ_TYPE_LABEL,
  STOCK_BIZ_TYPE_TAG,
  validateAdjustForm,
  validateBatchInitRows,
  validateWarnThreshold,
  type AdjustFormModel,
  type BatchInitRowModel,
} from './inventory'

// 库存管理与流水（原型 07-库存管理与流水、15-店长视角；店员只读，店长仅限本店）
const route = inject(routeLocationKey, null)
const merchantStore = useMerchantContextStore()

const canEdit = computed(() => merchantStore.can('inventory:edit'))
const stores = computed(() => merchantStore.context?.stores ?? [])
const allLocations = computed(() => merchantStore.context?.allLocations ?? false)
const storeNameMap = computed(() => {
  const map = new Map<string, string>()
  for (const s of stores.value) {
    map.set(s.id, s.name)
  }
  return map
})

const activeTab = ref<'stocks' | 'ledgers'>('stocks')

function locationLabel(locationId: string, locationName: string | null): string {
  return locationName || storeNameMap.value.get(locationId) || locationId
}

function defaultLocationId(): string {
  return merchantStore.currentStoreId ?? stores.value[0]?.id ?? ''
}

function errorMessage(e: unknown): string {
  if (e instanceof ApiError) {
    const errors = (e.data as ValidationErrors | null)?.errors
    return errors?.length ? errors.map((x) => x.message).join('；') : e.message
  }
  return '操作失败，请稍后重试'
}

// ---------- 库存列表 ----------
const stockFilters = reactive({
  locationId: '',
  skuId: '',
  lowStockOnly: false,
})
const stockPage = reactive({ pageNo: 1, pageSize: 20 })
const stocks = ref<StockRsp[]>([])
const stockTotal = ref(0)
const stockLoading = ref(false)
const stockFilterError = ref('')

async function loadStocks() {
  if (stockFilters.skuId.trim() && !isPositiveId(stockFilters.skuId)) {
    stockFilterError.value = 'SKU ID 必须为正整数'
    return
  }
  stockFilterError.value = ''
  stockLoading.value = true
  try {
    const result = await inventoryApi.listStocks({
      pageNo: stockPage.pageNo,
      pageSize: stockPage.pageSize,
      locationId: stockFilters.locationId || undefined,
      skuId: stockFilters.skuId.trim() || undefined,
      lowStockOnly: stockFilters.lowStockOnly || undefined,
    })
    stocks.value = result.list
    stockTotal.value = result.total
  } finally {
    stockLoading.value = false
  }
}

function searchStocks() {
  stockPage.pageNo = 1
  void loadStocks()
}

function resetStockFilters() {
  stockFilters.locationId = allLocations.value ? '' : defaultLocationId()
  stockFilters.skuId = ''
  stockFilters.lowStockOnly = false
  stockFilterError.value = ''
  stockPage.pageNo = 1
  void loadStocks()
}

function changeStockPage(pageNo: number) {
  stockPage.pageNo = pageNo
  void loadStocks()
}

// ---------- 库存流水 ----------
const ledgerFilters = reactive({
  locationId: '',
  skuId: '',
  bizType: '' as StockBizType | '',
  bizNo: '',
  timeRange: null as [string, string] | null,
})
const ledgerPage = reactive({ pageNo: 1, pageSize: 20 })
const ledgers = ref<StockLedgerRsp[]>([])
const ledgerTotal = ref(0)
const ledgerLoading = ref(false)
const ledgerFilterError = ref('')

const BIZ_TYPE_OPTIONS: { value: StockBizType; label: string }[] = [
  { value: 'MANUAL_IN', label: STOCK_BIZ_TYPE_LABEL.MANUAL_IN },
  { value: 'MANUAL_OUT', label: STOCK_BIZ_TYPE_LABEL.MANUAL_OUT },
  { value: 'ORDER_DEDUCT', label: STOCK_BIZ_TYPE_LABEL.ORDER_DEDUCT },
  { value: 'ORDER_CANCEL_RETURN', label: STOCK_BIZ_TYPE_LABEL.ORDER_CANCEL_RETURN },
  { value: 'REFUND_RETURN', label: STOCK_BIZ_TYPE_LABEL.REFUND_RETURN },
]

async function loadLedgers() {
  if (ledgerFilters.skuId.trim() && !isPositiveId(ledgerFilters.skuId)) {
    ledgerFilterError.value = 'SKU ID 必须为正整数'
    return
  }
  ledgerFilterError.value = ''
  ledgerLoading.value = true
  try {
    const result = await inventoryApi.listLedgers({
      pageNo: ledgerPage.pageNo,
      pageSize: ledgerPage.pageSize,
      locationId: ledgerFilters.locationId || undefined,
      skuId: ledgerFilters.skuId.trim() || undefined,
      bizType: ledgerFilters.bizType || undefined,
      bizNo: ledgerFilters.bizNo.trim() || undefined,
      startAt: ledgerFilters.timeRange?.[0],
      endAt: ledgerFilters.timeRange?.[1],
    })
    ledgers.value = result.list
    ledgerTotal.value = result.total
  } finally {
    ledgerLoading.value = false
  }
}

function searchLedgers() {
  ledgerPage.pageNo = 1
  void loadLedgers()
}

function resetLedgerFilters() {
  ledgerFilters.locationId = allLocations.value ? '' : defaultLocationId()
  ledgerFilters.skuId = ''
  ledgerFilters.bizType = ''
  ledgerFilters.bizNo = ''
  ledgerFilters.timeRange = null
  ledgerFilterError.value = ''
  ledgerPage.pageNo = 1
  void loadLedgers()
}

function changeLedgerPage(pageNo: number) {
  ledgerPage.pageNo = pageNo
  void loadLedgers()
}

// ---------- 手工入库 / 出库弹窗 ----------
const adjustVisible = ref(false)
const adjusting = ref(false)
const adjustError = ref('')
const adjustCurrentAvailable = ref<number | undefined>(undefined)
const adjustLockedRow = ref(false)
const adjustForm = reactive<AdjustFormModel>({
  locationId: '',
  skuId: '',
  bizType: 'MANUAL_IN',
  quantity: 1,
  reason: '',
  bizNo: '',
})
let adjustKey = ''

function openAdjustDialog(row?: StockRsp) {
  adjustForm.locationId = row ? row.locationId : stockFilters.locationId || defaultLocationId()
  adjustForm.skuId = row ? row.skuId : ''
  adjustForm.bizType = 'MANUAL_IN'
  adjustForm.quantity = 1
  adjustForm.reason = ''
  adjustForm.bizNo = ''
  adjustCurrentAvailable.value = row ? row.available : undefined
  adjustLockedRow.value = Boolean(row)
  adjustError.value = ''
  adjustKey = crypto.randomUUID()
  adjustVisible.value = true
}

async function submitAdjust() {
  const err = validateAdjustForm(adjustForm, adjustCurrentAvailable.value)
  if (err) {
    adjustError.value = err
    return
  }
  adjustError.value = ''
  adjusting.value = true
  try {
    const entry = await inventoryApi.adjust(
      {
        locationId: adjustForm.locationId,
        skuId: adjustForm.skuId.trim(),
        bizType: adjustForm.bizType,
        quantity: adjustForm.quantity as number,
        reason: adjustForm.reason.trim(),
        bizNo: adjustForm.bizNo.trim() || undefined,
      },
      adjustKey,
    )
    adjustVisible.value = false
    ElMessage.success(`操作成功，变动后可售 ${entry.balanceAfter}`)
    await Promise.all([loadStocks(), loadLedgers()])
  } catch (e) {
    adjustError.value = errorMessage(e)
    adjustKey = crypto.randomUUID()
  } finally {
    adjusting.value = false
  }
}

// ---------- 修改预警值弹窗 ----------
const warnVisible = ref(false)
const warnSubmitting = ref(false)
const warnError = ref('')
const warnLockedRow = ref(false)
const warnForm = reactive({
  locationId: '',
  skuId: '',
  warnThreshold: 0 as number | null,
})

function openWarnDialog(row?: StockRsp) {
  warnForm.locationId = row ? row.locationId : stockFilters.locationId || defaultLocationId()
  warnForm.skuId = row ? row.skuId : ''
  warnForm.warnThreshold = row ? row.warnThreshold : 0
  warnLockedRow.value = Boolean(row)
  warnError.value = ''
  warnVisible.value = true
}

async function submitWarnThreshold() {
  const err = validateWarnThreshold(warnForm.locationId, warnForm.skuId, warnForm.warnThreshold)
  if (err) {
    warnError.value = err
    return
  }
  warnError.value = ''
  warnSubmitting.value = true
  try {
    await inventoryApi.updateWarnThreshold({
      locationId: warnForm.locationId,
      skuId: warnForm.skuId.trim(),
      warnThreshold: warnForm.warnThreshold as number,
    })
    warnVisible.value = false
    ElMessage.success('预警值已更新')
    await loadStocks()
  } catch (e) {
    warnError.value = errorMessage(e)
  } finally {
    warnSubmitting.value = false
  }
}

// ---------- 批量录入初始库存弹窗 ----------
const batchVisible = ref(false)
const batchSubmitting = ref(false)
const batchError = ref('')
const batchReason = ref('批量录入初始库存')
const batchRows = ref<BatchInitRowModel[]>([])
let batchKey = ''

function openBatchDialog() {
  batchReason.value = '批量录入初始库存'
  batchRows.value = [{ locationId: defaultLocationId(), skuId: '', quantity: 10, warnThreshold: 5 }]
  batchError.value = ''
  batchKey = crypto.randomUUID()
  batchVisible.value = true
}

function addBatchRow() {
  if (batchRows.value.length >= 200) {
    return
  }
  batchRows.value.push({ locationId: defaultLocationId(), skuId: '', quantity: 10, warnThreshold: null })
}

function removeBatchRow(index: number) {
  batchRows.value.splice(index, 1)
}

async function submitBatchInit() {
  const err = validateBatchInitRows(batchRows.value)
  if (err) {
    batchError.value = err
    return
  }
  batchError.value = ''
  batchSubmitting.value = true
  try {
    const res = await inventoryApi.batchInit(
      {
        items: batchRows.value.map((r) => ({
          locationId: r.locationId,
          skuId: r.skuId.trim(),
          quantity: r.quantity as number,
          warnThreshold: r.warnThreshold,
        })),
        reason: batchReason.value.trim() || undefined,
      },
      batchKey,
    )
    batchVisible.value = false
    ElMessage.success(`批量入库成功，共录入 ${res.count} 条（单号 ${res.bizNo}）`)
    await Promise.all([loadStocks(), loadLedgers()])
  } catch (e) {
    batchError.value = errorMessage(e)
    batchKey = crypto.randomUUID()
  } finally {
    batchSubmitting.value = false
  }
}

function applyRouteQuery() {
  const fallbackLocationId = merchantStore.currentStoreId ?? (allLocations.value ? '' : defaultLocationId())
  const initial = resolveStockFiltersFromQuery(
    (route?.query ?? {}) as Record<string, unknown>,
    fallbackLocationId,
    stores.value.map((s) => s.id),
  )
  stockFilters.locationId = initial.locationId
  stockFilters.skuId = initial.skuId
  stockFilters.lowStockOnly = initial.lowStockOnly
  ledgerFilters.locationId = initial.locationId
}

// 与顶部门店切换保持同步
watch(
  () => merchantStore.currentStoreId,
  (storeId) => {
    stockFilters.locationId = storeId ?? (allLocations.value ? '' : defaultLocationId())
    ledgerFilters.locationId = storeId ?? (allLocations.value ? '' : defaultLocationId())
    stockPage.pageNo = 1
    ledgerPage.pageNo = 1
    void loadStocks()
    void loadLedgers()
  },
)

watch(
  () => route?.fullPath,
  () => {
    applyRouteQuery()
    stockPage.pageNo = 1
    void loadStocks()
  },
)

onMounted(() => {
  applyRouteQuery()
  void loadStocks()
  void loadLedgers()
})
</script>

<template>
  <div class="inventory-page">
    <header class="page-head">
      <div>
        <h1 class="page-title">库存管理与流水</h1>
        <p class="page-sub">按库存点查看可售库存、低库存预警，支持手工出入库、预警值配置与批量录入初始库存。</p>
      </div>
      <div v-if="canEdit" class="head-actions">
        <el-button @click="openAdjustDialog()">手工入库 / 出库</el-button>
        <el-button type="primary" @click="openBatchDialog">+ 批量录入初始库存</el-button>
      </div>
    </header>

    <el-alert
      v-if="!canEdit"
      class="readonly-banner"
      type="info"
      :closable="false"
      show-icon
      title="当前账号为只读权限：仅可查看有权限门店的库存与流水，不显示出入库与预警配置按钮。"
    />

    <el-card shadow="never" class="main-card">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="库存管理" name="stocks">
          <div class="filter-bar">
            <el-select
              v-model="stockFilters.locationId"
              :clearable="allLocations"
              placeholder="全部库存点"
              class="filter-select"
              @change="searchStocks"
            >
              <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
            </el-select>
            <el-input
              v-model="stockFilters.skuId"
              clearable
              placeholder="按 SKU ID 筛选"
              class="filter-input"
              @keyup.enter="searchStocks"
            />
            <el-switch v-model="stockFilters.lowStockOnly" active-text="只看预警" @change="searchStocks" />
            <el-button type="primary" @click="searchStocks">查询</el-button>
            <el-button @click="resetStockFilters">重置</el-button>
          </div>
          <p v-if="stockFilterError" class="inline-error">{{ stockFilterError }}</p>

          <el-table v-loading="stockLoading" :data="stocks" stripe class="data-table" empty-text="暂无库存记录">
            <el-table-column label="库存点" min-width="150">
              <template #default="{ row }">
                {{ locationLabel(row.locationId, row.locationName) }}
              </template>
            </el-table-column>
            <el-table-column prop="skuId" label="SKU ID" min-width="180" />
            <el-table-column label="可售数量" width="120" align="right">
              <template #default="{ row }">
                <span :class="['qty-val', { 'qty-low': row.lowStock }]">{{ row.available }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="warnThreshold" label="预警值" width="110" align="right" />
            <el-table-column label="状态" width="120">
              <template #default="{ row }">
                <el-tag v-if="row.lowStock" type="danger" effect="light">低库存预警</el-tag>
                <el-tag v-else-if="row.warnThreshold > 0" type="primary" effect="light">正常</el-tag>
                <el-tag v-else type="info" effect="light">未开启</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="更新时间" width="180">
              <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
            </el-table-column>
            <el-table-column v-if="canEdit" label="操作" width="170" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openAdjustDialog(row)">入库 / 出库</el-button>
                <el-button link type="primary" @click="openWarnDialog(row)">预警值</el-button>
              </template>
            </el-table-column>
          </el-table>

          <div class="pager">
            <el-pagination
              background
              layout="total, prev, pager, next"
              :total="stockTotal"
              :current-page="stockPage.pageNo"
              :page-size="stockPage.pageSize"
              @current-change="changeStockPage"
            />
          </div>
        </el-tab-pane>

        <el-tab-pane label="库存流水" name="ledgers">
          <div class="filter-bar">
            <el-select
              v-model="ledgerFilters.locationId"
              :clearable="allLocations"
              placeholder="全部库存点"
              class="filter-select"
              @change="searchLedgers"
            >
              <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
            </el-select>
            <el-input
              v-model="ledgerFilters.skuId"
              clearable
              placeholder="SKU ID"
              class="filter-input"
              @keyup.enter="searchLedgers"
            />
            <el-select v-model="ledgerFilters.bizType" clearable placeholder="业务类型" class="filter-select" @change="searchLedgers">
              <el-option v-for="opt in BIZ_TYPE_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
            </el-select>
            <el-input
              v-model="ledgerFilters.bizNo"
              clearable
              placeholder="业务单号"
              class="filter-input"
              @keyup.enter="searchLedgers"
            />
            <el-date-picker
              v-model="ledgerFilters.timeRange"
              type="datetimerange"
              range-separator="至"
              start-placeholder="开始时间"
              end-placeholder="结束时间"
              value-format="YYYY-MM-DDTHH:mm:ss+08:00"
            />
            <el-button type="primary" @click="searchLedgers">查询</el-button>
            <el-button @click="resetLedgerFilters">重置</el-button>
          </div>
          <p v-if="ledgerFilterError" class="inline-error">{{ ledgerFilterError }}</p>

          <el-table v-loading="ledgerLoading" :data="ledgers" stripe class="data-table" empty-text="暂无库存流水">
            <el-table-column label="操作时间" width="180">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="库存点" min-width="140">
              <template #default="{ row }">{{ locationLabel(row.locationId, row.locationName) }}</template>
            </el-table-column>
            <el-table-column prop="skuId" label="SKU ID" min-width="170" />
            <el-table-column label="变动类型" width="110">
              <template #default="{ row }">
                <el-tag :type="STOCK_BIZ_TYPE_TAG[row.bizType as StockBizType]" effect="light">
                  {{ STOCK_BIZ_TYPE_LABEL[row.bizType as StockBizType] }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="变动数量" width="110" align="right">
              <template #default="{ row }">
                <span :class="row.changeQty >= 0 ? 'qty-in' : 'qty-out'">{{ formatChangeQty(row.changeQty) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="balanceAfter" label="变动后余额" width="110" align="right" />
            <el-table-column prop="bizNo" label="业务单号" min-width="180" />
            <el-table-column prop="reason" label="原因" min-width="160" show-overflow-tooltip />
            <el-table-column label="操作人" width="140">
              <template #default="{ row }">{{ row.operatorId ?? '系统自动' }}</template>
            </el-table-column>
          </el-table>

          <div class="pager">
            <el-pagination
              background
              layout="total, prev, pager, next"
              :total="ledgerTotal"
              :current-page="ledgerPage.pageNo"
              :page-size="ledgerPage.pageSize"
              @current-change="changeLedgerPage"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 手工入库 / 出库弹窗 -->
    <el-dialog v-model="adjustVisible" title="手工入库 / 出库" width="480px" destroy-on-close>
      <el-alert v-if="adjustError" :title="adjustError" type="error" :closable="false" class="dialog-alert" />
      <el-form label-width="90px">
        <el-form-item label="库存点" required>
          <el-select v-model="adjustForm.locationId" :disabled="adjustLockedRow" placeholder="请选择库存点" class="full-width">
            <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="SKU ID" required>
          <el-input v-model="adjustForm.skuId" :disabled="adjustLockedRow" placeholder="请输入 SKU ID" />
        </el-form-item>
        <el-form-item label="操作类型" required>
          <el-radio-group v-model="adjustForm.bizType">
            <el-radio-button value="MANUAL_IN">手工入库</el-radio-button>
            <el-radio-button value="MANUAL_OUT">手工出库</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="变动数量" required>
          <el-input-number v-model="adjustForm.quantity" :min="1" :precision="0" controls-position="right" />
          <span v-if="adjustCurrentAvailable !== undefined" class="field-hint">当前可售：{{ adjustCurrentAvailable }}</span>
        </el-form-item>
        <el-form-item label="变动原因" required>
          <el-input v-model="adjustForm.reason" maxlength="255" show-word-limit placeholder="例如：采购补货 / 报损出库" />
        </el-form-item>
        <el-form-item label="手工单号">
          <el-input v-model="adjustForm.bizNo" maxlength="64" placeholder="选填，不填由系统自动生成" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="adjustVisible = false">取消</el-button>
        <el-button type="primary" :loading="adjusting" @click="submitAdjust">确认提交</el-button>
      </template>
    </el-dialog>

    <!-- 修改预警值弹窗 -->
    <el-dialog v-model="warnVisible" title="设置低库存预警值" width="440px" destroy-on-close>
      <el-alert v-if="warnError" :title="warnError" type="error" :closable="false" class="dialog-alert" />
      <el-form label-width="90px">
        <el-form-item label="库存点" required>
          <el-select v-model="warnForm.locationId" :disabled="warnLockedRow" placeholder="请选择库存点" class="full-width">
            <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="SKU ID" required>
          <el-input v-model="warnForm.skuId" :disabled="warnLockedRow" placeholder="请输入 SKU ID" />
        </el-form-item>
        <el-form-item label="预警值" required>
          <el-input-number v-model="warnForm.warnThreshold" :min="0" :precision="0" controls-position="right" />
          <span class="field-hint">0 表示关闭预警</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="warnVisible = false">取消</el-button>
        <el-button type="primary" :loading="warnSubmitting" @click="submitWarnThreshold">保存</el-button>
      </template>
    </el-dialog>

    <!-- 批量录入初始库存弹窗 -->
    <el-dialog v-model="batchVisible" title="批量录入初始库存" width="760px" destroy-on-close>
      <el-alert v-if="batchError" :title="batchError" type="error" :closable="false" class="dialog-alert" />
      <el-form label-width="90px" class="batch-head-form">
        <el-form-item label="入库原因">
          <el-input v-model="batchReason" maxlength="255" placeholder="默认「批量录入初始库存」" />
        </el-form-item>
      </el-form>
      <el-table :data="batchRows" border size="small" max-height="360">
        <el-table-column label="库存点" min-width="180">
          <template #default="{ row }">
            <el-select v-model="row.locationId" placeholder="选择库存点" class="full-width">
              <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="SKU ID" min-width="170">
          <template #default="{ row }">
            <el-input v-model="row.skuId" placeholder="正整数 SKU ID" />
          </template>
        </el-table-column>
        <el-table-column label="初始数量" width="140">
          <template #default="{ row }">
            <el-input-number v-model="row.quantity" :min="1" :precision="0" controls-position="right" class="full-width" />
          </template>
        </el-table-column>
        <el-table-column label="预警值（选填）" width="140">
          <template #default="{ row }">
            <el-input-number v-model="row.warnThreshold" :min="0" :precision="0" controls-position="right" class="full-width" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="70" align="center">
          <template #default="{ $index }">
            <el-button link type="danger" :disabled="batchRows.length <= 1" @click="removeBatchRow($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="batch-add">
        <el-button plain size="small" :disabled="batchRows.length >= 200" @click="addBatchRow">+ 添加一行（{{ batchRows.length }}/200）</el-button>
      </div>
      <template #footer>
        <el-button @click="batchVisible = false">取消</el-button>
        <el-button type="primary" :loading="batchSubmitting" @click="submitBatchInit">确认批量入库</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.inventory-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.page-title {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.page-sub {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.head-actions {
  display: flex;
  gap: 8px;
}

.readonly-banner {
  border-radius: 6px;
}

.main-card {
  border-radius: 8px;
}

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.filter-select {
  width: 180px;
}

.filter-input {
  width: 190px;
}

.inline-error {
  margin: 0 0 12px;
  font-size: 12px;
  color: var(--el-color-danger);
}

.data-table {
  width: 100%;
}

.qty-val {
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.qty-low {
  color: var(--el-color-danger);
}

.qty-in {
  font-weight: 600;
  color: var(--el-color-success);
}

.qty-out {
  font-weight: 600;
  color: var(--el-color-danger);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.dialog-alert {
  margin-bottom: 14px;
}

.full-width {
  width: 100%;
}

.field-hint {
  margin-left: 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.batch-head-form {
  margin-bottom: 8px;
}

.batch-add {
  margin-top: 10px;
}
</style>
