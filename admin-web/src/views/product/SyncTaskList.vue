<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { syncTaskApi } from '@/api/product'
import type { SyncTaskDetailRsp, SyncTaskRsp } from '@/types/product'
import { formatDateTime } from '@/utils/format'
import { SYNC_STATUS_LABEL, SYNC_STATUS_TAG, TASK_STATUS_LABEL, TASK_STATUS_TAG, TASK_TYPE_LABEL } from './syncLabels'

// 同步任务（原型 05b 同步任务）
const loading = ref(false)
const page = reactive({ pageNo: 1, pageSize: 20 })
const rows = ref<SyncTaskRsp[]>([])
const total = ref(0)

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<SyncTaskDetailRsp | null>(null)
const retryingId = ref<string | null>(null)

async function load() {
  loading.value = true
  try {
    const res = await syncTaskApi.list(page.pageNo, page.pageSize)
    rows.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

async function openDetail(id: string) {
  drawerVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await syncTaskApi.get(id)
  } finally {
    detailLoading.value = false
  }
}

async function retry(id: string) {
  retryingId.value = id
  try {
    await syncTaskApi.retry(id)
    ElMessage.success('已重新投递失败的门店')
    await load()
    if (drawerVisible.value && detail.value?.id === id) {
      detail.value = await syncTaskApi.get(id)
    }
  } finally {
    retryingId.value = null
  }
}

function titlesText(task: SyncTaskRsp): string {
  const joined = task.productTitles.filter((t) => t).join('、')
  if (!joined) {
    return `${task.productCount} 个商品`
  }
  return task.productCount > task.productTitles.length ? `${joined} 等 ${task.productCount} 个` : joined
}

onMounted(() => {
  void load()
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <h2>同步任务</h2>
      <el-button @click="load">刷新</el-button>
    </div>

    <el-card shadow="never">
      <el-table v-loading="loading" :data="rows" row-key="id">
        <el-table-column label="任务类型" width="120">
          <template #default="{ row }">
            <el-tag size="small" :type="row.taskType === 'FORCE_OVERWRITE' ? 'warning' : 'primary'" effect="plain">
              {{ TASK_TYPE_LABEL[row.taskType as keyof typeof TASK_TYPE_LABEL] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="涉及商品" min-width="240">
          <template #default="{ row }">{{ titlesText(row) }}</template>
        </el-table-column>
        <el-table-column prop="locationCount" label="门店数" width="90" />
        <el-table-column label="进度（成功/失败/总数）" width="180">
          <template #default="{ row }">
            <span>{{ row.success }}</span>
            <span class="sep">/</span>
            <span :class="{ danger: row.failed > 0 }">{{ row.failed }}</span>
            <span class="sep">/</span>
            <span>{{ row.total }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="TASK_STATUS_TAG[row.status as keyof typeof TASK_STATUS_TAG]">
              {{ TASK_STATUS_LABEL[row.status as keyof typeof TASK_STATUS_LABEL] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发起时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row.id)">查看明细</el-button>
            <el-button
              v-if="row.failed > 0"
              link
              type="warning"
              :loading="retryingId === row.id"
              @click="retry(row.id)"
            >
              重试失败
            </el-button>
          </template>
        </el-table-column>
        <template #empty>暂无同步任务</template>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="page.pageNo"
          :page-size="page.pageSize"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="load"
        />
      </div>
    </el-card>

    <el-drawer v-model="drawerVisible" title="同步任务明细" size="640px">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <div class="detail-head">
            <el-tag :type="TASK_STATUS_TAG[detail.status]">{{ TASK_STATUS_LABEL[detail.status] }}</el-tag>
            <span>{{ TASK_TYPE_LABEL[detail.taskType] }} · 成功 {{ detail.success }} / 失败 {{ detail.failed }} / 共 {{ detail.total }}</span>
            <el-button
              v-if="detail.failed > 0"
              size="small"
              type="warning"
              :loading="retryingId === detail.id"
              @click="retry(detail.id)"
            >
              重试失败项
            </el-button>
          </div>

          <el-table :data="detail.results" size="small" style="margin-top: 14px">
            <el-table-column prop="productTitle" label="商品" min-width="150" />
            <el-table-column prop="locationName" label="门店" width="120" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="SYNC_STATUS_TAG[row.syncStatus as keyof typeof SYNC_STATUS_TAG]">
                  {{ SYNC_STATUS_LABEL[row.syncStatus as keyof typeof SYNC_STATUS_LABEL] }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="failReason" label="失败原因" min-width="160">
              <template #default="{ row }">
                <span v-if="row.failReason" class="danger">{{ row.failReason }}</span>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </el-drawer>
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
.sep {
  margin: 0 3px;
  color: var(--el-text-color-secondary);
}
.danger {
  color: var(--el-color-danger);
  font-weight: 500;
}
.muted {
  color: var(--el-text-color-secondary);
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
.detail-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
</style>
