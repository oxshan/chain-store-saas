<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { platformApi, type AuditLog, type MerchantDetail, type PlanAssignment } from '@/api/platform'
import {
  BUSINESS_MODE_LABEL,
  INVENTORY_MODE_LABEL,
  auditActionLabel,
  auditDetailText,
  formatDate,
  formatDateTime,
  merchantStateLabel,
  merchantStateType,
} from '@/utils/format'
import ChangePlanDialog from './ChangePlanDialog.vue'

const props = defineProps<{ id: string }>()
const router = useRouter()

const detail = ref<MerchantDetail>()
const loading = ref(false)
const planDialog = ref(false)
const submitting = ref(false)

async function load() {
  loading.value = true
  try {
    detail.value = await platformApi.merchant(props.id)
  } finally {
    loading.value = false
  }
}

async function changePlan(assignment: PlanAssignment) {
  submitting.value = true
  try {
    detail.value = await platformApi.changeMerchantPlan(props.id, assignment)
    planDialog.value = false
    ElMessage.success('套餐已更新')
  } catch {
    // 错误提示由请求层给出
  } finally {
    submitting.value = false
  }
}

async function suspend() {
  const result = await ElMessageBox.prompt(
    '停用后该商户的商城不可访问、商户后台不可登录（已登录的会被强制退出）。',
    '停用商户',
    { inputPlaceholder: '停用原因（选填）', confirmButtonText: '确认停用', cancelButtonText: '取消', type: 'warning' },
  ).catch(() => null)
  if (!result) {
    return
  }
  detail.value = await platformApi.suspend(props.id, result.value ?? '').catch(() => detail.value)
}

async function resume() {
  const confirmed = await ElMessageBox.confirm('恢复后该商户的商城和商户后台重新可用。', '恢复商户', {
    confirmButtonText: '确认恢复',
    cancelButtonText: '取消',
  }).catch(() => null)
  if (!confirmed) {
    return
  }
  detail.value = await platformApi.resume(props.id).catch(() => detail.value)
}

function actorLabel(log: AuditLog): string {
  if (log.actorType === 'PLATFORM') {
    return log.actorName ?? '平台管理员'
  }
  // 重新提交是申请人自己在 H5 上操作的（免登录，没有操作人 ID）
  return log.action === 'APPLICATION_RESUBMIT' ? '申请人' : '系统'
}

function percent(used: number | null, max: number | null): number {
  return used == null || !max ? 0 : Math.min(100, Math.round((used / max) * 100))
}

const storesOver = computed(() => {
  const d = detail.value
  return !!d && d.usage.locationCount != null && d.maxStores != null && d.usage.locationCount > d.maxStores
})
const productsOver = computed(() => {
  const d = detail.value
  return !!d && d.usage.productCount != null && d.maxProducts != null && d.usage.productCount > d.maxProducts
})

onMounted(load)
watch(() => props.id, load)
</script>

<template>
  <div v-loading="loading">
    <div class="toolbar">
      <el-button @click="router.push({ name: 'platform-merchants' })">返回列表</el-button>
      <span class="spacer" />
      <template v-if="detail">
        <el-button type="primary" @click="planDialog = true">更换套餐 / 续期</el-button>
        <el-button v-if="detail.status === 'ACTIVE'" type="danger" plain @click="suspend">停用商户</el-button>
        <el-button v-else type="success" plain @click="resume">恢复商户</el-button>
      </template>
    </div>

    <template v-if="detail">
      <el-alert
        v-if="detail.planExpired && detail.status === 'ACTIVE'"
        class="expired-alert"
        type="warning"
        :closable="false"
        show-icon
        title="套餐已到期：C 端商城暂停营业，商户后台仍可登录。续期后立即恢复，不需要再点「恢复商户」。"
      />
      <el-row :gutter="16">
        <el-col :span="14">
          <el-card shadow="never" class="card">
            <template #header><span class="card-title">商户基本信息</span></template>
            <el-descriptions :column="2">
              <el-descriptions-item label="商户名称">{{ detail.name }}</el-descriptions-item>
              <el-descriptions-item label="店铺入口">/s/{{ detail.shopCode }}</el-descriptions-item>
              <el-descriptions-item label="经营模式 / 库存模式">
                {{ BUSINESS_MODE_LABEL[detail.businessMode] }}模式 · {{ INVENTORY_MODE_LABEL[detail.inventoryMode]
                }}{{ detail.inventoryModeLocked ? '（已锁定）' : '（未设置）' }}
              </el-descriptions-item>
              <el-descriptions-item label="当前状态">
                <el-tag :type="merchantStateType(detail)" size="small" disable-transitions>{{ merchantStateLabel(detail) }}</el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="微信子商户号">{{ detail.wxSubMchid ?? '—' }}（模拟分配）</el-descriptions-item>
              <el-descriptions-item label="当前套餐与有效期">
                {{ detail.planName ?? '—' }} · 至 {{ formatDate(detail.planExpireAt) }}
                <span v-if="detail.planExpired" class="expired">已到期</span>
              </el-descriptions-item>
              <el-descriptions-item label="履约方式">
                快递{{ detail.expressEnabled ? '已开启' : '未开启' }} · 自提{{ detail.pickupEnabled ? '已开启' : '未开启' }}
              </el-descriptions-item>
              <el-descriptions-item label="开通时间">{{ formatDateTime(detail.createdAt) }}</el-descriptions-item>
            </el-descriptions>
          </el-card>
        </el-col>
        <el-col :span="10">
          <el-card shadow="never" class="card">
            <template #header><span class="card-title">套餐资源用量</span></template>
            <div class="usage-row">
              <span>门店 + 仓库总数</span>
              <span :class="{ over: storesOver }">
                {{ detail.usage.locationCount ?? '—' }} / {{ detail.maxStores ?? '—' }} 家上限{{ storesOver ? '（已超限）' : '' }}
              </span>
            </div>
            <el-progress
              :percentage="percent(detail.usage.locationCount, detail.maxStores)"
              :status="storesOver ? 'warning' : undefined"
              :show-text="false"
            />
            <div class="usage-row">
              <span>商品总数</span>
              <span :class="{ over: productsOver }">
                {{ detail.usage.productCount ?? '—' }} / {{ detail.maxProducts ?? '—' }} 个上限{{ productsOver ? '（已超限）' : '' }}
              </span>
            </div>
            <el-progress
              :percentage="percent(detail.usage.productCount, detail.maxProducts)"
              :status="productsOver ? 'warning' : undefined"
              :show-text="false"
            />
            <el-alert
              v-if="storesOver || productsOver"
              class="over-alert"
              type="warning"
              :closable="false"
              title="当前用量超出套餐上限，不能再新增（存量保留正常经营）。可点击右上角「更换套餐 / 续期」升级。"
            />
          </el-card>
        </el-col>
      </el-row>

      <el-card shadow="never">
        <template #header><span class="card-title">平台操作记录（审计日志）</span></template>
        <el-table :data="detail.auditLogs" empty-text="暂无操作记录">
          <el-table-column label="操作时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作人" width="140">
            <template #default="{ row }">
              {{ actorLabel(row) }}
            </template>
          </el-table-column>
          <el-table-column label="操作动作" width="180">
            <template #default="{ row }">{{ auditActionLabel(row.action) }}</template>
          </el-table-column>
          <el-table-column label="变更详情" min-width="320">
            <template #default="{ row }">{{ auditDetailText(row.action, row.detail) }}</template>
          </el-table-column>
        </el-table>
      </el-card>

      <ChangePlanDialog
        v-model="planDialog"
        :title="`更换套餐 / 续期 · ${detail.name}`"
        confirm-text="确认更换套餐"
        :submitting="submitting"
        :current-plan-id="detail.planId"
        :current-plan-name="detail.planName"
        :current-expire-at="detail.planExpireAt"
        :location-count="detail.usage.locationCount"
        :product-count="detail.usage.productCount"
        @confirm="changePlan"
      />
    </template>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}
.spacer {
  flex: 1;
}
.card {
  margin-bottom: 16px;
  min-height: 250px;
}
.card-title {
  padding-left: 10px;
  border-left: 3px solid var(--el-color-primary);
  font-weight: 600;
}
.usage-row {
  display: flex;
  justify-content: space-between;
  margin: 14px 0 6px;
  font-size: 13px;
  color: var(--el-text-color-primary);
}
.usage-row:first-child {
  margin-top: 0;
}
.over {
  color: var(--cs-warn-text);
  font-weight: 600;
}
.expired-alert {
  margin-bottom: 16px;
}
.over-alert {
  margin-top: 16px;
}
.expired {
  margin-left: 6px;
  color: var(--el-color-danger);
}
</style>
