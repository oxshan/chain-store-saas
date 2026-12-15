<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { ApiError } from '@/api'
import { marketingApi } from '@/api/marketing'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { ActivityStatus, FullReductionRsp } from '@/types/marketing'
import { formatStoreScope } from './coupon'
import {
  createEmptyFullReductionForm,
  formatProductScope,
  formatShortDateTime,
  formatTierTag,
  FULL_REDUCTION_STATUS_LABEL,
  MAX_TIERS,
  toFullReductionFormState,
  validateAndBuildFullReductionPayload,
  type FullReductionFormState,
} from './fullReduction'

// 满减活动列表与新建（原型「商户后台 · 核心流程」13b；店长只读态见 15）
const contextStore = useMerchantContextStore()
const canEdit = computed(() => contextStore.can('marketing:edit'))
const stores = computed(() => contextStore.context?.stores ?? [])
const storeNameMap = computed(() => new Map(stores.value.map((s) => [s.id, s.name])))

// ---------- 列表 ----------
const filters = reactive<{ status: ActivityStatus | ''; keyword: string }>({
  status: '',
  keyword: '',
})
const page = reactive({ pageNo: 1, pageSize: 20 })
const activities = ref<FullReductionRsp[]>([])
const total = ref(0)
const loading = ref(false)

async function loadList() {
  loading.value = true
  try {
    const res = await marketingApi.listFullReductions({
      pageNo: page.pageNo,
      pageSize: page.pageSize,
      status: filters.status || undefined,
      keyword: filters.keyword.trim() || undefined,
    })
    activities.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.pageNo = 1
  void loadList()
}

function resetFilters() {
  filters.status = ''
  filters.keyword = ''
  search()
}

function changePage(pageNo: number) {
  page.pageNo = pageNo
  void loadList()
}

// ---------- 新建 / 编辑抽屉 ----------
const drawerVisible = ref(false)
const submitting = ref(false)
const formError = ref('')
const editing = ref<FullReductionRsp | null>(null)
const form = reactive<FullReductionFormState>(createEmptyFullReductionForm())

const isEditMode = computed(() => editing.value !== null)

function assignForm(next: FullReductionFormState) {
  form.name = next.name
  form.tiers = next.tiers.map((t) => ({ ...t }))
  form.storeScope = next.storeScope
  form.storeIds = [...next.storeIds]
  form.productScope = next.productScope
  form.productIdsText = next.productIdsText
  form.timeRange = next.timeRange ? [next.timeRange[0], next.timeRange[1]] : null
}

function openCreate() {
  editing.value = null
  formError.value = ''
  assignForm(createEmptyFullReductionForm())
  drawerVisible.value = true
}

function openEdit(row: FullReductionRsp) {
  editing.value = row
  formError.value = ''
  assignForm(toFullReductionFormState(row))
  drawerVisible.value = true
}

function addTier() {
  if (form.tiers.length >= MAX_TIERS) return
  form.tiers.push({ thresholdYuan: null, reduceYuan: null })
}

function removeTier(index: number) {
  if (form.tiers.length <= 1) return
  form.tiers.splice(index, 1)
}

async function submitForm() {
  formError.value = ''
  const { payload, error } = validateAndBuildFullReductionPayload(form)
  if (error || !payload) {
    formError.value = error ?? '请检查表单填写'
    return
  }
  submitting.value = true
  try {
    if (editing.value) {
      await marketingApi.updateFullReduction(editing.value.id, payload)
      ElMessage.success('满减活动已更新')
    } else {
      await marketingApi.createFullReduction(payload)
      ElMessage.success('满减活动已发布')
    }
    drawerVisible.value = false
    await loadList()
  } catch (err) {
    if (err instanceof ApiError) {
      formError.value = err.message
    } else {
      throw err
    }
  } finally {
    submitting.value = false
  }
}

async function confirmStop(row: FullReductionRsp) {
  try {
    await ElMessageBox.confirm(`确定停用满减活动「${row.name}」吗？停用后下单将不再参与该活动。`, '停用确认', {
      type: 'warning',
      confirmButtonText: '确认停用',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  await marketingApi.stopFullReduction(row.id)
  ElMessage.success('已停用')
  await loadList()
}

onMounted(() => {
  void loadList()
})
</script>

<template>
  <div class="fr-page">
    <div class="page-head">
      <h2 class="page-title">满减活动列表与新建</h2>
      <el-button v-if="canEdit" type="primary" data-testid="create-fr-btn" @click="openCreate">
        + 新建满减活动
      </el-button>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="叠加规则：同一商品同一时间仅参与一个满减活动，可与 1 张优惠券及积分叠加（计价顺序：商品价 → 满减 → 优惠券 → 积分 → 运费）。"
    />

    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-toolbar">
          <div class="title-group">
            <span class="card-title">全部满减活动（{{ total }}）</span>
            <span class="card-sub">按阶梯自动命中最高档位</span>
          </div>
          <div class="filter-bar">
            <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 120px" @change="search">
              <el-option label="进行中" value="ACTIVE" />
              <el-option label="已停用" value="STOPPED" />
            </el-select>
            <el-input
              v-model="filters.keyword"
              placeholder="搜索活动名称"
              clearable
              style="width: 200px"
              @keyup.enter="search"
              @clear="search"
            />
            <el-button @click="search">查询</el-button>
            <el-button @click="resetFilters">重置</el-button>
          </div>
        </div>
      </template>

      <el-table v-loading="loading" :data="activities" stripe>
        <el-table-column label="活动名称" min-width="180">
          <template #default="{ row }">
            <div class="activity-name">{{ row.name }}</div>
            <div class="activity-id">ID: {{ row.id }}</div>
          </template>
        </el-table-column>

        <el-table-column label="阶梯规则" min-width="160">
          <template #default="{ row }">
            <div class="tier-tags">
              <el-tag
                v-for="(tier, idx) in row.tiers"
                :key="idx"
                :type="row.status === 'ACTIVE' ? 'primary' : 'info'"
                effect="light"
                size="small"
              >
                {{ formatTierTag(tier) }}
              </el-tag>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="适用门店" min-width="130">
          <template #default="{ row }">
            {{ formatStoreScope(row, storeNameMap, stores.length) }}
          </template>
        </el-table-column>

        <el-table-column label="适用商品" min-width="120">
          <template #default="{ row }">
            {{ formatProductScope(row) }}
          </template>
        </el-table-column>

        <el-table-column label="活动时间" min-width="160">
          <template #default="{ row }">
            <div class="time-cell">
              <div>{{ formatShortDateTime(row.startAt) }}</div>
              <div class="time-to">至 {{ formatShortDateTime(row.endAt) }}</div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="96" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'primary' : 'info'" size="small">
              {{ FULL_REDUCTION_STATUS_LABEL[row.status as ActivityStatus] }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column v-if="canEdit" label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="row.status === 'ACTIVE'"
              link
              type="danger"
              size="small"
              @click="confirmStop(row)"
            >
              停用
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          background
          layout="total, prev, pager, next"
          :total="total"
          :page-size="page.pageSize"
          :current-page="page.pageNo"
          @current-change="changePage"
        />
      </div>
    </el-card>

    <el-drawer
      v-model="drawerVisible"
      :title="isEditMode ? '编辑满减活动' : '新建满减活动'"
      size="500px"
      destroy-on-close
    >
      <el-alert
        v-if="formError"
        type="error"
        :closable="false"
        show-icon
        :title="formError"
        style="margin-bottom: 16px"
      />

      <el-form label-position="top">
        <el-form-item label="活动名称" required>
          <el-input v-model="form.name" maxlength="64" placeholder="例如：圣诞暖冬蛋糕满额立减" />
        </el-form-item>

        <el-form-item label="阶梯配置（按满足条件自动匹配最高一档）" required>
          <div class="tiers-box">
            <div v-for="(tier, idx) in form.tiers" :key="idx" class="tier-row">
              <span class="tier-label">档位 {{ idx + 1 }}</span>
              <span class="tier-sep">满</span>
              <el-input-number
                v-model="tier.thresholdYuan"
                :min="0.01"
                :precision="2"
                :step="50"
                :controls="false"
                placeholder="门槛"
                style="width: 100px"
              />
              <span class="tier-sep">元，减</span>
              <el-input-number
                v-model="tier.reduceYuan"
                :min="0.01"
                :precision="2"
                :step="10"
                :controls="false"
                placeholder="减额"
                style="width: 90px"
              />
              <span class="tier-sep">元</span>
              <el-button
                link
                type="danger"
                size="small"
                :disabled="form.tiers.length <= 1"
                @click="removeTier(idx)"
              >
                删除
              </el-button>
            </div>

            <el-button
              v-if="form.tiers.length < MAX_TIERS"
              plain
              type="primary"
              size="small"
              class="add-tier-btn"
              @click="addTier"
            >
              + 添加满减档位（最多 {{ MAX_TIERS }} 档）
            </el-button>
          </div>
        </el-form-item>

        <el-form-item label="适用门店" required>
          <el-radio-group v-model="form.storeScope">
            <el-radio value="ALL">全部门店（{{ stores.length }} 家）</el-radio>
            <el-radio value="SPECIFIED">指定门店</el-radio>
          </el-radio-group>
          <el-select
            v-if="form.storeScope === 'SPECIFIED'"
            v-model="form.storeIds"
            multiple
            placeholder="请选择适用门店"
            style="width: 100%; margin-top: 8px"
          >
            <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>

        <el-form-item label="适用商品" required>
          <el-radio-group v-model="form.productScope">
            <el-radio value="ALL">全部商品</el-radio>
            <el-radio value="SPECIFIED">指定商品</el-radio>
          </el-radio-group>
          <el-input
            v-if="form.productScope === 'SPECIFIED'"
            v-model="form.productIdsText"
            placeholder="输入总部商品 ID，多个用逗号分隔"
            style="margin-top: 8px"
          />
        </el-form-item>

        <el-form-item label="活动起止时间" required>
          <el-date-picker
            v-model="form.timeRange"
            type="datetimerange"
            range-separator="至"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            value-format="YYYY-MM-DDTHH:mm:ss+08:00"
            style="width: 100%"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="drawerVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" data-testid="submit-fr-btn" @click="submitForm">
          {{ isEditMode ? '保存修改' : '发布活动' }}
        </el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.fr-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.page-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.list-card {
  border-radius: 10px;
}

.card-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.title-group {
  display: flex;
  align-items: baseline;
  gap: 10px;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
}

.card-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.filter-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.activity-name {
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.activity-id {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.tier-tags {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
}

.time-cell {
  font-size: 13px;
  line-height: 1.5;
}

.time-to {
  color: var(--el-text-color-secondary);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.tiers-box {
  width: 100%;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-fill-color-blank);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.tier-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.tier-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  min-width: 40px;
}

.tier-sep {
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.add-tier-btn {
  align-self: flex-start;
  border-style: dashed;
}
</style>
