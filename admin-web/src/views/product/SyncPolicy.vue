<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { syncPolicyApi } from '@/api/product'
import type { RevokedFieldAction, SyncFieldRsp } from '@/types/product'
import { fieldLabel } from './syncLabels'

// 商品同步策略（原型 14 店铺设置 · 商品同步策略 + PRD 4.1 收紧弹窗二选一）
const router = useRouter()
const loading = ref(false)
const saving = ref(false)

const availableFields = ref<SyncFieldRsp[]>([])
const initialFields = ref<string[]>([])
const selectedFields = ref<string[]>([])
const autoDistributeNew = ref(false)

// 收紧策略确认弹窗
const confirmVisible = ref(false)
const revokedFields = ref<string[]>([])
const overrideInfo = ref({ locationCount: 0, productCount: 0 })
const revokedAction = ref<RevokedFieldAction>('KEEP')

const revokedLabels = computed(() => revokedFields.value.map(fieldLabel).join('、'))

async function load() {
  loading.value = true
  try {
    const res = await syncPolicyApi.get()
    availableFields.value = res.availableFields
    initialFields.value = [...res.branchEditableFields]
    selectedFields.value = [...res.branchEditableFields]
    autoDistributeNew.value = res.autoDistributeNew
  } finally {
    loading.value = false
  }
}

async function onSaveClick() {
  const revoked = initialFields.value.filter((f) => !selectedFields.value.includes(f))
  if (revoked.length > 0) {
    const stats = await syncPolicyApi.overrides(revoked)
    if (stats.productCount > 0) {
      revokedFields.value = revoked
      overrideInfo.value = stats
      revokedAction.value = 'KEEP'
      confirmVisible.value = true
      return
    }
  }
  await doSave('KEEP')
}

async function doSave(action: RevokedFieldAction) {
  saving.value = true
  try {
    const res = await syncPolicyApi.save({
      branchEditableFields: selectedFields.value,
      autoDistributeNew: autoDistributeNew.value,
      revokedFieldAction: action,
    })
    initialFields.value = [...res.policy.branchEditableFields]
    selectedFields.value = [...res.policy.branchEditableFields]
    autoDistributeNew.value = res.policy.autoDistributeNew
    confirmVisible.value = false
    if (res.forceTaskId) {
      ElMessage.success('同步策略已保存，已生成强制恢复任务')
    } else {
      ElMessage.success('同步策略已保存')
    }
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  void load()
})
</script>

<template>
  <div v-loading="loading" class="page">
    <div class="page-head">
      <h2>商品同步策略</h2>
      <el-button link type="primary" @click="router.push({ name: 'merchant-sync-tasks' })">查看同步任务</el-button>
    </div>

    <el-card shadow="never">
      <el-form label-width="150px">
        <el-form-item label="允许门店自定义字段">
          <div class="field-block">
            <el-checkbox-group v-model="selectedFields">
              <el-checkbox v-for="f in availableFields" :key="f.key" :value="f.key">{{ f.label }}</el-checkbox>
            </el-checkbox-group>
            <p class="hint">
              门店只能修改勾选的字段；修改过的字段在总部普通更新时不会被覆盖（总部勾选「强制覆盖」除外）。
            </p>
          </div>
        </el-form-item>

        <el-form-item label="新商品自动下发">
          <div class="field-block">
            <el-switch v-model="autoDistributeNew" />
            <p class="hint">开启后，总部每新建一个商品都会自动下发到全部营业中的门店。</p>
          </div>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="saving" @click="onSaveClick">保存策略</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-dialog v-model="confirmVisible" title="收紧门店可改字段确认" width="520px">
      <p class="dialog-msg">
        您取消了门店对「<strong>{{ revokedLabels }}</strong>」的修改权限。目前有
        <strong>{{ overrideInfo.locationCount }}</strong> 家门店的
        <strong>{{ overrideInfo.productCount }}</strong> 个商品已自定义该字段，请选择处理方式：
      </p>
      <el-radio-group v-model="revokedAction" class="action-group">
        <el-radio value="KEEP">
          <span class="opt-title">保留门店现值（默认）</span>
          <span class="opt-desc">门店已有自定义值保持不变，仅禁止今后继续修改。</span>
        </el-radio>
        <el-radio value="RESTORE_HQ">
          <span class="opt-title">全部恢复总部值</span>
          <span class="opt-desc">立即生成强制覆盖同步任务，把这些门店的该字段恢复为总部值。</span>
        </el-radio>
      </el-radio-group>
      <template #footer>
        <el-button @click="confirmVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="doSave(revokedAction)">确认保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.field-block {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.hint {
  margin: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.dialog-msg {
  margin: 0 0 14px;
  line-height: 1.6;
}
.action-group {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 12px;
}
.opt-title {
  font-weight: 500;
  margin-right: 8px;
}
.opt-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
