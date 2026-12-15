<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { shopSetupApi } from '@/api/shopSetup'
import { ROLE_LABELS } from '@/utils/staff'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { ShopSetupProgress } from '@/types/shopSetup'
import { pendingStepTitles, progressPercent, SHOP_SETUP_DEFERRED_KEY } from './shopSetup/shopSetup'

// 经营概况随各功能分支加入；这里展示开店进度横幅（F18）、当前身份、门店范围和各模块的权限
const router = useRouter()
const store = useMerchantContextStore()
const context = computed(() => store.context)
const setupProgress = ref<ShopSetupProgress | null>(null)

onMounted(async () => {
  const data = await shopSetupApi.progress().catch(() => null)
  setupProgress.value = data
  if (
    data &&
    !data.completed &&
    store.can('shop-settings:edit') &&
    sessionStorage.getItem(SHOP_SETUP_DEFERRED_KEY) !== '1'
  ) {
    void router.replace({ name: 'merchant-shop-setup' })
  }
})

const pendingText = computed(() => (setupProgress.value ? pendingStepTitles(setupProgress.value) : ''))
const setupPercent = computed(() => (setupProgress.value ? progressPercent(setupProgress.value) : 0))

function continueSetup() {
  void router.push({ name: 'merchant-shop-setup' })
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
</script>

<template>
  <div v-if="context" class="home">
    <div v-if="setupProgress && !setupProgress.completed" class="setup-banner">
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

    <el-card shadow="never">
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

    <el-card shadow="never">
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
    <el-card shadow="never">
      <el-empty description="经营数据随订单、商品等功能加入" :image-size="80" />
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
</style>
