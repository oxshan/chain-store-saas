<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { hqProductApi } from '@/api/product'
import type { DistributeTargetRsp } from '@/types/product'
import { SYNC_MODE_LABEL } from './syncLabels'

const props = defineProps<{
  visible: boolean
  productIds: string[]
  productSummary: string
}>()

const emit = defineEmits<{
  'update:visible': [value: boolean]
  distributed: [taskId: string]
}>()

const router = useRouter()
const loading = ref(false)
const submitting = ref(false)
const targets = ref<DistributeTargetRsp[]>([])
const selectedIds = ref<string[]>([])

const allSelected = computed({
  get: () => targets.value.length > 0 && selectedIds.value.length === targets.value.length,
  set: (checked: boolean) => {
    selectedIds.value = checked ? targets.value.map((t) => t.locationId) : []
  },
})

watch(
  () => props.visible,
  async (open) => {
    if (!open) {
      return
    }
    selectedIds.value = []
    loading.value = true
    try {
      targets.value = await hqProductApi.distributeTargets()
    } catch {
      targets.value = []
    } finally {
      loading.value = false
    }
  },
)

async function submit() {
  if (!props.productIds.length || !selectedIds.value.length) {
    ElMessage.warning('请至少选择一家门店')
    return
  }
  submitting.value = true
  try {
    const res = await hqProductApi.distribute(props.productIds, selectedIds.value)
    ElMessage.success('已发起下发任务，正在同步到门店')
    emit('distributed', res.taskId)
    emit('update:visible', false)
  } finally {
    submitting.value = false
  }
}

function goTasks() {
  emit('update:visible', false)
  void router.push({ name: 'merchant-sync-tasks' })
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="下发商品到门店"
    width="560px"
    @update:model-value="(v: boolean) => emit('update:visible', v)"
  >
    <div class="summary">
      已选商品：<strong>{{ productSummary }}</strong>（共 {{ productIds.length }} 个）
    </div>
    <p class="tip">下发后将为所选门店创建独立商品副本（初始库存为 0），已同步到最新版本的门店会自动跳过。</p>

    <div v-loading="loading" class="target-box">
      <div v-if="targets.length" class="check-all">
        <el-checkbox v-model="allSelected">全选（共 {{ targets.length }} 家营业中门店）</el-checkbox>
      </div>
      <el-checkbox-group v-if="targets.length" v-model="selectedIds" class="target-list">
        <label v-for="t in targets" :key="t.locationId" class="target-row">
          <el-checkbox :value="t.locationId">
            <span class="name">{{ t.name }}</span>
            <span class="code">{{ t.code }}</span>
          </el-checkbox>
          <span class="meta">
            <el-tag size="small" type="info" effect="plain">{{ SYNC_MODE_LABEL[t.productSyncMode] }}</el-tag>
            <span class="count">已下发 {{ t.distributedCount }} 件</span>
          </span>
        </label>
      </el-checkbox-group>
      <el-empty v-else description="暂无可接收下发的营业中门店" :image-size="60" />
    </div>

    <template #footer>
      <div class="footer">
        <el-button link type="primary" @click="goTasks">查看同步任务</el-button>
        <div class="actions">
          <el-button @click="emit('update:visible', false)">取消</el-button>
          <el-button type="primary" :loading="submitting" :disabled="!selectedIds.length" @click="submit">
            确认下发（{{ selectedIds.length }} 家店）
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.summary {
  margin-bottom: 6px;
  font-size: 14px;
}
.tip {
  margin: 0 0 14px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.target-box {
  min-height: 120px;
  max-height: 320px;
  overflow-y: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 10px 12px;
}
.check-all {
  padding-bottom: 8px;
  margin-bottom: 8px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.target-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.target-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.name {
  font-weight: 500;
  margin-right: 6px;
}
.code {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.actions {
  display: flex;
  gap: 8px;
}
</style>
