<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { platformApi, type ApplicationListItem, type ApplicationStatus, type BusinessMode } from '@/api/platform'
import { APPLICATION_STATUS_LABEL, BUSINESS_MODE_LABEL, formatDateTime, maskPhone } from '@/utils/format'

const tabs: { status: ApplicationStatus; label: string }[] = [
  { status: 'PENDING', label: '待审核' },
  { status: 'APPROVED', label: '已通过' },
  { status: 'REJECTED', label: '已驳回' },
]
const query = reactive({
  status: 'PENDING' as ApplicationStatus,
  keyword: '',
  businessMode: '' as BusinessMode | '',
  pageNo: 1,
  pageSize: 20,
})
const rows = ref<ApplicationListItem[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const page = await platformApi.applications({
      status: query.status,
      keyword: query.keyword.trim() || undefined,
      businessMode: query.businessMode || undefined,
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

function reset() {
  query.keyword = ''
  query.businessMode = ''
  search()
}

const statusType = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger' } as const

onMounted(load)
</script>

<template>
  <el-card shadow="never">
    <el-tabs v-model="query.status" @tab-change="search">
      <el-tab-pane v-for="tab in tabs" :key="tab.status" :name="tab.status" :label="tab.label" />
    </el-tabs>
    <div class="filters">
      <el-input
        v-model="query.keyword"
        placeholder="搜索主体名称 / 店铺名 / 手机号"
        clearable
        style="width: 260px"
        @keyup.enter="search"
        @clear="search"
      />
      <el-select v-model="query.businessMode" placeholder="经营模式：全部" clearable style="width: 160px" @change="search">
        <el-option value="SINGLE" label="单店模式" />
        <el-option value="CHAIN" label="连锁模式" />
      </el-select>
      <el-button type="primary" @click="search">筛选</el-button>
      <el-button @click="reset">重置</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" empty-text="没有符合条件的入驻申请">
      <el-table-column label="申请编号 / 店铺名" min-width="200">
        <template #default="{ row }">
          <div class="strong">{{ row.id }}</div>
          <div class="link-text">{{ row.shopName }}</div>
        </template>
      </el-table-column>
      <el-table-column label="企业主体与信用代码" min-width="240">
        <template #default="{ row }">
          <div>{{ row.companyName }}</div>
          <div class="muted">{{ row.licenseNo }}</div>
        </template>
      </el-table-column>
      <el-table-column label="经营模式" width="110">
        <template #default="{ row }">
          <el-tag :type="row.businessMode === 'CHAIN' ? 'primary' : 'info'" size="small" disable-transitions>
            {{ BUSINESS_MODE_LABEL[row.businessMode as BusinessMode] }}模式
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="联系人与手机" min-width="170">
        <template #default="{ row }">{{ row.contactName }} · {{ maskPhone(row.contactPhone) }}</template>
      </el-table-column>
      <el-table-column label="申请时间" width="160">
        <template #default="{ row }">{{ formatDateTime(row.submittedAt) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="statusType[row.status as ApplicationStatus]" size="small" disable-transitions>
            {{ APPLICATION_STATUS_LABEL[row.status as ApplicationStatus] }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{ row }">
          <router-link class="action" :to="{ name: 'platform-application-detail', params: { id: row.id } }">
            {{ row.status === 'PENDING' ? '去审核' : '查看' }} &gt;
          </router-link>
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
.link-text {
  color: var(--el-color-primary);
  font-size: 12px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.action {
  color: var(--el-color-primary);
  font-weight: 600;
  text-decoration: none;
}
.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
