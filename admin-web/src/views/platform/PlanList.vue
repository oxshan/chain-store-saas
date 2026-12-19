<script setup lang="ts">
import type { FormInstance, FormRules } from 'element-plus'
import { ElMessage, ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { platformApi, type EnableStatus, type Plan } from '@/api/platform'

const rows = ref<Plan[]>([])
const total = ref(0)
const loading = ref(false)
const pageNo = ref(1)
const pageSize = ref(20)

const dialog = ref(false)
const editingId = ref<string | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({ name: '', maxStores: 1, maxProducts: 100, status: 'ACTIVE' as EnableStatus })
const rules: FormRules = {
  name: [{ required: true, whitespace: true, message: '请输入套餐名称', trigger: 'blur' }],
  maxStores: [{ required: true, message: '请输入门店 + 仓库总数上限', trigger: 'blur' }],
  maxProducts: [{ required: true, message: '请输入商品数上限', trigger: 'blur' }],
}
const submitting = ref(false)

async function load() {
  loading.value = true
  try {
    const page = await platformApi.plans({ pageNo: pageNo.value, pageSize: pageSize.value })
    rows.value = page.list
    total.value = page.total
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, { name: '', maxStores: 1, maxProducts: 100, status: 'ACTIVE' })
  dialog.value = true
}

function openEdit(plan: Plan) {
  editingId.value = plan.id
  Object.assign(form, { name: plan.name, maxStores: plan.maxStores, maxProducts: plan.maxProducts, status: plan.status })
  dialog.value = true
}

async function save() {
  if (!(await formRef.value?.validate().catch(() => false))) {
    return
  }
  submitting.value = true
  try {
    const input = { name: form.name.trim(), maxStores: form.maxStores, maxProducts: form.maxProducts, status: form.status }
    if (editingId.value) {
      await platformApi.updatePlan(editingId.value, input)
    } else {
      await platformApi.createPlan(input)
    }
    dialog.value = false
    ElMessage.success('套餐已保存')
    await load()
  } catch {
    // 错误提示由请求层给出
  } finally {
    submitting.value = false
  }
}

async function toggle(plan: Plan) {
  const next: EnableStatus = plan.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  if (next === 'DISABLED') {
    const confirmed = await ElMessageBox.confirm(
      `停用后「${plan.name}」不能再分配给商户；正在使用它的 ${plan.merchantCount} 家商户不受影响。`,
      '停用套餐',
      { confirmButtonText: '确认停用', cancelButtonText: '取消', type: 'warning' },
    ).catch(() => null)
    if (!confirmed) {
      return
    }
  }
  await platformApi.changePlanStatus(plan.id, next).catch(() => null)
  await load()
}

onMounted(load)
</script>

<template>
  <el-card shadow="never">
    <div class="head">
      <span class="title">全部套餐 ({{ total }})</span>
      <el-button type="primary" @click="openCreate">+ 新建套餐</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" empty-text="还没有套餐，先新建一个">
      <el-table-column label="套餐名称" min-width="180">
        <template #default="{ row }"><span class="strong">{{ row.name }}</span></template>
      </el-table-column>
      <el-table-column label="门店 + 仓库上限" width="160">
        <template #default="{ row }">{{ row.maxStores.toLocaleString() }} 家</template>
      </el-table-column>
      <el-table-column label="商品数上限" width="140">
        <template #default="{ row }">{{ row.maxProducts.toLocaleString() }} 个</template>
      </el-table-column>
      <el-table-column label="在用商户" width="120">
        <template #default="{ row }">{{ row.merchantCount }} 家</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ACTIVE' ? 'primary' : 'info'" size="small" disable-transitions>
            {{ row.status === 'ACTIVE' ? '启用' : '已停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link :type="row.status === 'ACTIVE' ? 'danger' : 'primary'" @click="toggle(row)">
            {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="pageNo"
      v-model:page-size="pageSize"
      class="pager"
      layout="total, prev, pager, next"
      :total="total"
      @current-change="load"
    />

    <el-dialog v-model="dialog" :title="editingId ? '编辑套餐' : '新建套餐'" width="480px">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="套餐名称" prop="name">
          <el-input v-model="form.name" maxlength="64" placeholder="例如：连锁标准版" />
        </el-form-item>
        <el-form-item label="门店 + 仓库总数上限" prop="maxStores">
          <el-input-number v-model="form.maxStores" :min="1" :max="10000" :precision="0" controls-position="right" />
          <span class="unit">家</span>
        </el-form-item>
        <el-form-item label="商品数上限" prop="maxProducts">
          <el-input-number v-model="form.maxProducts" :min="1" :max="1000000" :precision="0" controls-position="right" />
          <span class="unit">个</span>
        </el-form-item>
        <el-form-item label="套餐状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio value="ACTIVE">启用</el-radio>
            <el-radio value="DISABLED">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="save">保存套餐</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<style scoped>
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}
.title {
  font-size: 16px;
  font-weight: 600;
}
.strong {
  font-weight: 600;
}
.unit {
  margin-left: 8px;
  color: var(--el-text-color-secondary);
}
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
