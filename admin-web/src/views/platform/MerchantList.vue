<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import {
  platformApi,
  type BusinessMode,
  type InventoryMode,
  type MerchantListItem,
  type MerchantStatus,
  type Plan,
  type PlanAssignment,
} from '@/api/platform'
import { BUSINESS_MODE_LABEL, INVENTORY_MODE_LABEL, formatDate, merchantStateLabel, merchantStateType } from '@/utils/format'
import ChangePlanDialog from './ChangePlanDialog.vue'

const query = reactive({ keyword: '', status: '' as MerchantStatus | '', planId: '', pageNo: 1, pageSize: 20 })
const rows = ref<MerchantListItem[]>([])
const total = ref(0)
const loading = ref(false)
const plans = ref<Plan[]>([])

const planDialog = ref(false)
const editing = ref<MerchantListItem>()
const usage = ref<{ locationCount: number | null; productCount: number | null }>({ locationCount: null, productCount: null })
const submitting = ref(false)

async function load() {
  loading.value = true
  try {
    const page = await platformApi.merchants({
      keyword: query.keyword.trim() || undefined,
      status: query.status || undefined,
      planId: query.planId || undefined,
      pageNo: query.pageNo,
      pageSize: query.pageSize,
    })
    rows.value = page.list
    total.value = page.total
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNo = 1
  void load()
}

async function openPlanDialog(row: MerchantListItem) {
  // 取一次详情拿到当前用量，用于降配超限提醒
  usage.value = (await platformApi.merchant(row.id)).usage
  editing.value = row
  planDialog.value = true
}

async function changePlan(assignment: PlanAssignment) {
  if (!editing.value) {
    return
  }
  submitting.value = true
  try {
    await platformApi.changeMerchantPlan(editing.value.id, assignment)
    planDialog.value = false
    ElMessage.success('套餐已更新')
    await load()
  } catch {
    // 错误提示由请求层给出
  } finally {
    submitting.value = false
  }
}

async function suspend(row: MerchantListItem) {
  const result = await ElMessageBox.prompt(
    `停用后「${row.name}」的商城不可访问、商户后台不可登录（已登录的会被强制退出）。`,
    '停用商户',
    { inputPlaceholder: '停用原因（选填）', confirmButtonText: '确认停用', cancelButtonText: '取消', type: 'warning' },
  ).catch(() => null)
  if (!result) {
    return
  }
  await platformApi.suspend(row.id, result.value ?? '').catch(() => null)
  await load()
}

async function resume(row: MerchantListItem) {
  const confirmed = await ElMessageBox.confirm(`恢复后「${row.name}」的商城和商户后台重新可用。`, '恢复商户', {
    confirmButtonText: '确认恢复',
    cancelButtonText: '取消',
  }).catch(() => null)
  if (!confirmed) {
    return
  }
  await platformApi.resume(row.id).catch(() => null)
  await load()
}

onMounted(async () => {
  void load()
  plans.value = (await platformApi.plans({ pageSize: 100 })).list
})
</script>

<template>
  <el-card shadow="never">
    <div class="filters">
      <el-input
        v-model="query.keyword"
        placeholder="搜索商户名 / shopCode"
        clearable
        style="width: 240px"
        @keyup.enter="search"
        @clear="search"
      />
      <el-select v-model="query.status" placeholder="状态：全部" clearable style="width: 140px" @change="search">
        <el-option value="ACTIVE" label="正常" />
        <el-option value="SUSPENDED" label="已停用" />
      </el-select>
      <el-select v-model="query.planId" placeholder="套餐：全部" clearable style="width: 180px" @change="search">
        <el-option v-for="plan in plans" :key="plan.id" :value="plan.id" :label="plan.name" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" empty-text="没有符合条件的商户">
      <el-table-column label="商户名称 / shopCode" min-width="220">
        <template #default="{ row }">
          <div class="strong">{{ row.name }}</div>
          <div class="muted">/s/{{ row.shopCode }}</div>
        </template>
      </el-table-column>
      <el-table-column label="模式 / 库存" min-width="170">
        <template #default="{ row }">
          <el-tag :type="row.businessMode === 'CHAIN' ? 'primary' : 'info'" size="small" disable-transitions>
            {{ BUSINESS_MODE_LABEL[row.businessMode as BusinessMode] }}
          </el-tag>
          {{ INVENTORY_MODE_LABEL[row.inventoryMode as InventoryMode] }}
        </template>
      </el-table-column>
      <el-table-column label="套餐与到期" min-width="180">
        <template #default="{ row }">
          <div>{{ row.planName ?? '—' }}</div>
          <div :class="row.planExpired ? 'expired' : 'muted'">
            {{ formatDate(row.planExpireAt) }}{{ row.planExpired ? ' 已到期' : '' }}
          </div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="merchantStateType(row)" size="small" disable-transitions>{{ merchantStateLabel(row) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <router-link class="action" :to="{ name: 'platform-merchant-detail', params: { id: row.id } }">详情</router-link>
          <el-button link type="primary" @click="openPlanDialog(row)">改套餐</el-button>
          <el-button v-if="row.status === 'ACTIVE'" link type="danger" @click="suspend(row)">停用</el-button>
          <el-button v-else link type="primary" @click="resume(row)">恢复</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="query.pageNo"
      v-model:page-size="query.pageSize"
      class="pager"
      layout="total, sizes, prev, pager, next"
      :page-sizes="[20, 50, 100]"
      :total="total"
      @current-change="load"
      @size-change="search"
    />

    <ChangePlanDialog
      v-model="planDialog"
      :title="`更换套餐 · ${editing?.name ?? ''}`"
      confirm-text="确认更换套餐"
      :submitting="submitting"
      :current-plan-id="editing?.planId"
      :current-plan-name="editing?.planName"
      :current-expire-at="editing?.planExpireAt"
      :location-count="usage.locationCount"
      :product-count="usage.productCount"
      @confirm="changePlan"
    />
  </el-card>
</template>

<style scoped>
.filters {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}
.strong {
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.expired {
  color: var(--el-color-danger);
  font-size: 12px;
}
.action {
  margin-right: 12px;
  color: var(--el-color-primary);
  text-decoration: none;
}
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
