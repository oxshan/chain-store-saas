<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { staffApi } from '@/api/merchantAuth'
import type { EnableStatus, StaffItem, StaffQuery, StaffRole } from '@/types/merchantAuth'
import { ROLE_LABELS } from '@/utils/staff'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import { formatDateTime } from '@/utils/format'
import StaffDialog from './StaffDialog.vue'

const store = useMerchantContextStore()
const canManage = computed(() => store.can('staff:manage'))
const isManager = computed(() => store.context?.staff.role === 'STORE_MANAGER')

const query = reactive<StaffQuery>({ pageNo: 1, pageSize: 20 })
const rows = ref<StaffItem[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const page = await staffApi.list({
      ...query,
      keyword: query.keyword?.trim() || undefined,
      role: query.role || undefined,
      status: query.status || undefined,
      storeId: query.storeId || undefined,
    })
    rows.value = page.list
    total.value = page.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

function search() {
  query.pageNo = 1
  void load()
}

const dialogOpen = ref(false)
const editing = ref<StaffItem | null>(null)
function openCreate() {
  editing.value = null
  dialogOpen.value = true
}
function openEdit(row: StaffItem) {
  editing.value = row
  dialogOpen.value = true
}

async function toggle(row: StaffItem) {
  const next: EnableStatus = row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  if (next === 'DISABLED') {
    const ok = await ElMessageBox.confirm(`停用后 ${row.name} 将立即退出登录，且不能再进入本商户。`, '停用员工', {
      confirmButtonText: '停用',
      cancelButtonText: '取消',
      type: 'warning',
    }).catch(() => false)
    if (!ok) {
      return
    }
  }
  await staffApi.setStatus(row.id, next)
  ElMessage.success(next === 'ACTIVE' ? '已启用' : '已停用')
  void load()
}

const roleFilterOptions = computed<StaffRole[]>(() => (isManager.value ? ['CLERK'] : ['OWNER', 'ADMIN', 'STORE_MANAGER', 'CLERK']))
</script>

<template>
  <el-card shadow="never">
    <template #header>
      <div class="header">
        <span>员工管理</span>
        <span class="muted">{{ isManager ? '店长只能管理本店店员' : '老板、管理员可访问全部门店；店长、店员只能访问所属门店' }}</span>
        <span class="spacer" />
        <el-button v-if="canManage" type="primary" @click="openCreate">添加员工</el-button>
      </div>
    </template>

    <el-form inline class="filters" @submit.prevent="search">
      <el-form-item>
        <el-input v-model="query.keyword" clearable placeholder="手机号 / 姓名" style="width: 200px" />
      </el-form-item>
      <el-form-item>
        <el-select v-model="query.role" clearable placeholder="全部角色" style="width: 130px">
          <el-option v-for="role in roleFilterOptions" :key="role" :value="role" :label="ROLE_LABELS[role]" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-select v-model="query.storeId" clearable placeholder="全部门店" style="width: 180px">
          <el-option v-for="s in store.context?.stores ?? []" :key="s.id" :value="s.id" :label="s.name" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-select v-model="query.status" clearable placeholder="全部状态" style="width: 120px">
          <el-option value="ACTIVE" label="启用" />
          <el-option value="DISABLED" label="已停用" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" native-type="submit">查询</el-button>
      </el-form-item>
    </el-form>

    <el-table v-loading="loading" :data="rows" row-key="id">
      <el-table-column label="员工" min-width="160">
        <template #default="{ row }">
          <div class="name">{{ row.name }}</div>
          <div class="muted">{{ row.phone }}</div>
        </template>
      </el-table-column>
      <el-table-column label="角色" width="100">
        <template #default="{ row }">
          <el-tag :type="row.role === 'OWNER' ? 'danger' : row.role === 'ADMIN' ? 'primary' : 'info'" effect="plain">
            {{ ROLE_LABELS[row.role as StaffRole] }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="门店范围" min-width="200">
        <template #default="{ row }">
          <span v-if="row.allLocations">全部门店</span>
          <span v-else-if="row.stores.length">{{ row.stores.map((s: { name: string }) => s.name).join('、') }}</span>
          <span v-else class="muted">未分配</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">{{ row.status === 'ACTIVE' ? '启用' : '已停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="登录密码" width="100">
        <template #default="{ row }">
          <span :class="{ muted: !row.passwordSet }">{{ row.passwordSet ? '已设置' : '未设置' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="添加时间" width="170">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column v-if="canManage" label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <template v-if="row.editable">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link :type="row.status === 'ACTIVE' ? 'danger' : 'primary'" @click="toggle(row)">
              {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
            </el-button>
          </template>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="query.pageNo"
      v-model:page-size="query.pageSize"
      class="pager"
      layout="total, prev, pager, next, sizes"
      :total="total"
      :page-sizes="[20, 50, 100]"
      @current-change="load"
      @size-change="search"
    />
    <StaffDialog v-model="dialogOpen" :staff="editing" @saved="load" />
  </el-card>
</template>

<style scoped>
.header {
  display: flex;
  align-items: center;
  gap: 12px;
}
.spacer {
  flex: 1;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.name {
  font-weight: 500;
}
.filters {
  margin-bottom: 4px;
}
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
