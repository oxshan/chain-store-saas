<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { shopSetupApi } from '@/api/shopSetup'
import {
  formatDashboardYuan,
  useMerchantDashboard,
  type PendingCardItem,
} from '@/composables/useMerchantDashboard'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { ShopSetupProgress } from '@/types/shopSetup'
import { BUSINESS_MODE_LABEL, INVENTORY_MODE_LABEL } from '@/utils/format'
import { ROLE_LABELS } from '@/utils/staff'
import { pendingStepTitles, progressPercent, SHOP_SETUP_DEFERRED_KEY } from './shopSetup/shopSetup'

// 商户后台 02 概况首页（F20-2）：保留 F18 开店引导横幅与自动跳转、接入实时概况接口、保留下方欢迎条与权限区
const router = useRouter()
const store = useMerchantContextStore()
const context = computed(() => store.context)
const setupProgress = ref<ShopSetupProgress | null>(null)

const {
  canViewDashboard,
  allLocations,
  stores,
  canSwitchStore,
  selectedLocationId,
  activeScopeLabel,
  overview,
  loading,
  error,
  lastUpdatedAt,
  pendingCards,
  todayMetrics,
  storeOrders,
  refresh,
  selectLocation,
} = useMerchantDashboard()

// 「全部门店」用固定值表示，避免 el-select 将空字符串当作未选择
const ALL_LOCATIONS = 'ALL'
const locationSelectValue = computed({
  get: () => selectedLocationId.value || ALL_LOCATIONS,
  set: (value: string) => {
    selectLocation(value === ALL_LOCATIONS ? '' : value)
  },
})

const modeSummary = computed(() => {
  const merchant = context.value?.merchant
  if (!merchant) {
    return ''
  }
  const business = BUSINESS_MODE_LABEL[merchant.businessMode]
  const inventory = merchant.inventoryMode ? INVENTORY_MODE_LABEL[merchant.inventoryMode] : ''
  return inventory ? `${business}模式 · ${inventory}` : `${business}模式`
})

async function loadSetupProgress() {
  const data = await shopSetupApi.progress().catch(() => null)
  setupProgress.value = data
  const deferred = typeof globalThis.sessionStorage !== 'undefined' && globalThis.sessionStorage.getItem(SHOP_SETUP_DEFERRED_KEY) === '1'
  if (data && !data.completed && store.can('shop-settings:edit') && !deferred) {
    void router.replace({ name: 'merchant-shop-setup' })
  }
}

onMounted(() => {
  void loadSetupProgress()
})

const pendingText = computed(() => (setupProgress.value ? pendingStepTitles(setupProgress.value) : ''))
const setupPercent = computed(() => (setupProgress.value ? progressPercent(setupProgress.value) : 0))

function continueSetup() {
  void router.push({ name: 'merchant-shop-setup' })
}

function openPendingCard(card: PendingCardItem) {
  if (!card.allowed) {
    return
  }
  void router.push(card.to)
}

const MODULES: { label: string; view: string; edit: string }[] = [
  { label: '门店信息', view: 'store:view', edit: 'store:edit' },
  { label: '自提时段', view: 'store:view', edit: 'store:pickup-settings' },
  { label: '本店商品价格 / 上下架', view: 'product:view', edit: 'product:store-edit' },
  { label: '总部商品与下发', view: 'product:view', edit: 'product:edit' },
  { label: '库存', view: 'inventory:view', edit: 'inventory:edit' },
  { label: '订单 / 发货', view: 'order:view', edit: 'order:manage' },
  { label: '自提核销', view: 'pickup:verify', edit: 'pickup:verify' },
  { label: '售后', view: 'after-sale:view', edit: 'after-sale:manage' },
  { label: '员工', view: 'staff:view', edit: 'staff:manage' },
  { label: '会员 / 积分调整', view: 'member:view', edit: 'member:adjust-points' },
  { label: '优惠券 / 满减', view: 'marketing:view', edit: 'marketing:edit' },
  { label: '店铺设置', view: 'shop-settings:view', edit: 'shop-settings:edit' },
]

const rows = computed(() =>
  MODULES.map((m) => ({
    label: m.label,
    level: store.can(m.edit) ? '可操作' : store.can(m.view) ? '只读' : '不可见',
  })),
)

const scopeText = computed(() => {
  const ctx = context.value
  if (!ctx) {
    return ''
  }
  if (ctx.allLocations) {
    return `全部门店（${ctx.stores.length} 家）`
  }
  return ctx.stores.length ? ctx.stores.map((s) => s.name).join('、') : '尚未分配门店，请联系老板或管理员'
})

defineExpose({
  setupProgress,
  loadSetupProgress,
  continueSetup,
  openPendingCard,
  selectLocation,
  refresh,
})
</script>

<template>
  <div v-if="context" class="home">
    <div v-if="setupProgress && !setupProgress.completed" class="setup-banner" data-testid="setup-banner">
      <div class="banner-body">
        <div class="banner-title">
          开店初始化进度 {{ setupProgress.completedStepCount }} / {{ setupProgress.totalStepCount }}
          <span v-if="pendingText">（待完成：{{ pendingText }}）</span>
        </div>
        <div class="banner-desc">完成后 C 端商城将自动解除「店铺筹备中」状态</div>
        <div class="progress-track">
          <div class="progress-fill" :style="{ width: `${setupPercent}%` }" />
        </div>
      </div>
      <el-button type="primary" @click="continueSetup">继续设置</el-button>
    </div>

    <div class="dashboard-toolbar">
      <div class="toolbar-left">
        <h2 class="page-title">经营概况</h2>
        <el-tag v-if="modeSummary" size="small" effect="light" type="primary">{{ modeSummary }}</el-tag>
        <span v-if="!canSwitchStore" class="scope-readonly" data-testid="scope-readonly">
          当前范围：{{ activeScopeLabel }}<template v-if="!allLocations">（仅限本店）</template>
        </span>
      </div>
      <div class="toolbar-right">
        <el-select
          v-if="canSwitchStore"
          v-model="locationSelectValue"
          class="store-filter"
          aria-label="筛选门店"
          data-testid="dashboard-store-select"
        >
          <el-option :value="ALL_LOCATIONS" :label="`全部门店（${stores.length} 家）`" />
          <el-option
            v-for="s in stores"
            :key="s.id"
            :value="s.id"
            :label="s.status === 'ACTIVE' ? s.name : `${s.name}（已停用）`"
          />
        </el-select>
        <span v-if="lastUpdatedAt" class="muted">更新于 {{ lastUpdatedAt }}</span>
        <el-button v-if="canViewDashboard" :loading="loading" data-testid="dashboard-refresh" @click="refresh">
          刷新
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="!canViewDashboard"
      type="info"
      :closable="false"
      show-icon
      title="当前账号暂无经营概况查看权限，请联系管理员配置 dashboard:view 权限。"
    />

    <template v-else>
      <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon data-testid="dashboard-error">
        <template #default>
          <el-button link type="primary" data-testid="dashboard-retry" @click="refresh">重试</el-button>
        </template>
      </el-alert>

      <el-card v-if="loading && !overview" shadow="never" data-testid="dashboard-loading">
        <el-skeleton animated :rows="4" />
      </el-card>

      <template v-else-if="overview">
        <el-card shadow="never" class="section-card" data-testid="pending-section">
          <template #header>
            <div class="card-head">
              <span class="card-title">今日待处理</span>
              <span class="muted">点击卡片直达对应列表并自动带入筛选条件</span>
            </div>
          </template>
          <div class="todo-grid">
            <button
              v-for="card in pendingCards"
              :key="card.key"
              type="button"
              class="todo-card"
              :class="{ disabled: !card.allowed, danger: card.danger }"
              :disabled="!card.allowed"
              :data-testid="`pending-card-${card.key}`"
              :title="card.allowed ? `${card.label}：${card.actionLabel}` : card.disabledReason"
              @click="openPendingCard(card)"
            >
              <div class="todo-top">
                <span class="todo-label">{{ card.label }}</span>
                <span class="todo-action" :class="{ muted: !card.allowed }">
                  {{ card.allowed ? `${card.actionLabel} ›` : '无权限' }}
                </span>
              </div>
              <div class="todo-value" :class="{ danger: card.danger }">{{ card.count }}</div>
              <div
                v-if="card.key === 'pickup' && card.overdueCount > 0"
                class="todo-overdue"
                data-testid="overdue-pickup-badge"
              >
                含 {{ card.overdueCount }} 单超期未取
              </div>
              <div v-else class="todo-hint">
                {{ card.allowed ? card.hint : card.disabledReason }}
              </div>
            </button>
          </div>
        </el-card>

        <el-card shadow="never" class="section-card" data-testid="today-section">
          <template #header>
            <div class="card-head">
              <span class="card-title">今日概况（{{ activeScopeLabel }}）</span>
              <span class="muted">统计口径：今日已支付订单（含快递与自提）；新增会员按商户汇总</span>
            </div>
          </template>
          <div class="kpi-grid">
            <div class="kpi-item" data-testid="kpi-paid-amount">
              <div class="kpi-label">今日实付金额（元）</div>
              <div class="kpi-value primary">{{ todayMetrics.paidAmountText }}</div>
              <div class="kpi-desc">今日已支付订单实付合计</div>
            </div>
            <div class="kpi-item" data-testid="kpi-order-count">
              <div class="kpi-label">今日支付订单数</div>
              <div class="kpi-value">{{ todayMetrics.orderCount }}</div>
              <div class="kpi-desc">含快递配送与到店自提</div>
            </div>
            <div class="kpi-item" data-testid="kpi-avg-order-amount">
              <div class="kpi-label">今日客单价（元）</div>
              <div class="kpi-value">{{ todayMetrics.avgOrderAmountText }}</div>
              <div class="kpi-desc">今日实付金额 / 今日支付订单数</div>
            </div>
            <div class="kpi-item" data-testid="kpi-new-member-count">
              <div class="kpi-label">今日新增会员</div>
              <div class="kpi-value">{{ todayMetrics.newMemberCount }}</div>
              <div class="kpi-desc">商户维度，不按门店过滤</div>
            </div>
          </div>
        </el-card>

        <el-card shadow="never" class="section-card" data-testid="store-orders-section">
          <template #header>
            <div class="card-head">
              <span class="card-title">各门店今日订单数</span>
              <div class="card-head-right">
                <span class="muted">
                  {{ canSwitchStore && !selectedLocationId ? '按今日订单数倒序展示，可一键切入单店视角' : '展示当前可见范围内的门店统计' }}
                </span>
                <el-button
                  v-if="canSwitchStore && selectedLocationId"
                  link
                  type="primary"
                  data-testid="view-all-stores"
                  @click="selectLocation('')"
                >
                  查看全部门店
                </el-button>
              </div>
            </div>
          </template>
          <el-table v-if="storeOrders.length > 0" :data="storeOrders" size="small" row-key="locationId">
            <el-table-column prop="locationName" label="门店名称" min-width="180" />
            <el-table-column label="今日订单数" width="140" align="right">
              <template #default="{ row }">
                <strong class="store-order-count">{{ row.orderCount }}</strong>
              </template>
            </el-table-column>
            <el-table-column label="今日实付金额" width="160" align="right">
              <template #default="{ row }">
                <span>{{ formatDashboardYuan(row.paidAmount) }}</span>
              </template>
            </el-table-column>
            <el-table-column v-if="canSwitchStore && !selectedLocationId" label="操作" width="140" align="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="selectLocation(row.locationId)">切入本店视角</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-else description="暂无门店今日订单数据" :image-size="72" data-testid="store-orders-empty" />
        </el-card>
      </template>
    </template>

    <el-card shadow="never" class="aux-card">
      <div class="welcome">
        <div>
          <div class="title">{{ context.staff.name }}，你好</div>
          <div class="muted">
            {{ context.merchant.name }} · {{ ROLE_LABELS[context.staff.role] }} · 店铺编码 {{ context.merchant.shopCode }}
          </div>
        </div>
        <div class="scope">
          <span class="muted">可访问门店</span>
          <strong>{{ scopeText }}</strong>
          <span v-if="store.currentStore" class="muted">当前门店：{{ store.currentStore.name }}</span>
        </div>
      </div>
    </el-card>

    <el-card shadow="never" class="aux-card">
      <template #header>
        <div class="header">
          <span>我的权限</span>
          <span class="muted">只读的模块不显示新建、编辑和积分调整等按钮</span>
        </div>
      </template>
      <el-table :data="rows" size="small">
        <el-table-column prop="label" label="模块" />
        <el-table-column label="权限" width="160">
          <template #default="{ row }">
            <el-tag :type="row.level === '可操作' ? 'primary' : row.level === '只读' ? 'info' : 'danger'" effect="plain" size="small">
              {{ row.level }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>
.home {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.setup-banner {
  background: var(--cs-banner-bg);
  border: 1px solid var(--cs-banner-border);
  border-radius: 8px;
  padding: 14px 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.banner-body {
  flex: 1;
  min-width: 0;
}

.banner-title {
  font-size: 14px;
  font-weight: 700;
  color: var(--el-text-color-primary);
}

.banner-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 3px;
}

.progress-track {
  width: 100%;
  max-width: 420px;
  height: 6px;
  border-radius: 3px;
  background: var(--cs-track-bg);
  margin-top: 8px;
  overflow: hidden;
}

.progress-fill {
  height: 100%;
  background: var(--el-color-primary);
  border-radius: 3px;
  transition: width 0.25s ease;
}

.dashboard-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.toolbar-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.page-title {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: var(--el-text-color-primary);
}

.scope-readonly {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.toolbar-right {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.store-filter {
  width: 220px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}

.card-head-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.card-title {
  font-size: 15px;
  font-weight: 700;
  color: var(--el-text-color-primary);
}

.todo-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.todo-card {
  appearance: none;
  text-align: left;
  font: inherit;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  cursor: pointer;
  transition: border-color 0.2s ease, background-color 0.2s ease, box-shadow 0.2s ease;
}

.todo-card:hover:not(:disabled) {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
  box-shadow: 0 2px 8px var(--el-fill-color-dark);
}

.todo-card:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}

.todo-card.disabled {
  cursor: not-allowed;
  opacity: 0.65;
  background: var(--el-fill-color-light);
}

.todo-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.todo-label {
  font-size: 13px;
  color: var(--el-text-color-regular);
  font-weight: 500;
}

.todo-action {
  font-size: 12px;
  font-weight: 600;
  color: var(--el-color-primary);
}

.todo-value {
  font-size: 28px;
  font-weight: 800;
  line-height: 1.15;
  color: var(--el-color-primary);
}

.todo-value.danger {
  color: var(--el-color-danger);
}

.todo-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.todo-overdue {
  display: inline-flex;
  align-self: flex-start;
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 600;
  background: var(--el-color-danger-light-9);
  border: 1px solid var(--el-color-danger-light-7);
  color: var(--el-color-danger);
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.kpi-item {
  border-right: 1px solid var(--el-border-color-lighter);
  padding-right: 16px;
}

.kpi-item:last-child {
  border-right: none;
  padding-right: 0;
}

.kpi-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 8px;
}

.kpi-value {
  font-size: 26px;
  font-weight: 800;
  line-height: 1.2;
  color: var(--el-text-color-primary);
  margin-bottom: 6px;
}

.kpi-value.primary {
  color: var(--el-color-primary);
}

.kpi-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.store-order-count {
  font-weight: 700;
  color: var(--el-text-color-primary);
}

.welcome {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 24px;
}

.title {
  font-size: 18px;
  font-weight: 600;
  margin-bottom: 6px;
}

.scope {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}

.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.header {
  display: flex;
  align-items: center;
  gap: 12px;
}

@media (max-width: 960px) {
  .todo-grid,
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .kpi-item {
    border-right: none;
    padding-right: 0;
  }
}

@media (max-width: 600px) {
  .todo-grid,
  .kpi-grid {
    grid-template-columns: 1fr;
  }
}
</style>
