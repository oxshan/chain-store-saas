<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { branchProductApi } from '@/api/product'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { BranchLocationRsp, BranchProductListRsp, ProductStatus } from '@/types/product'
import { formatDateTime } from '@/utils/format'
import { priceRangeText } from './product'
import { SYNC_STATUS_LABEL, SYNC_STATUS_TAG, fieldLabel } from './syncLabels'

// 门店商品列表（原型 05 门店价格与上下架）
const router = useRouter()
const store = useMerchantContextStore()

const locations = ref<BranchLocationRsp[]>([])
const locationId = ref('')
const keyword = ref('')
const page = reactive({ pageNo: 1, pageSize: 20 })
const rows = ref<BranchProductListRsp[]>([])
const total = ref(0)
const loading = ref(false)
const busyId = ref<string | null>(null)

async function load() {
  if (!locationId.value) {
    rows.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    const res = await branchProductApi.list({
      locationId: locationId.value,
      pageNo: page.pageNo,
      pageSize: page.pageSize,
      keyword: keyword.value.trim() || undefined,
    })
    rows.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.pageNo = 1
  void load()
}

function edit(id: string) {
  void router.push({ name: 'merchant-branch-product-edit', params: { id } })
}

async function toggleStatus(row: BranchProductListRsp, next: ProductStatus) {
  busyId.value = row.id
  try {
    await branchProductApi.update(row.id, { status: next })
    ElMessage.success(next === 'ON_SALE' ? '门店商品已上架' : '门店商品已下架')
    await load()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '操作失败')
  } finally {
    busyId.value = null
  }
}

async function followHq(row: BranchProductListRsp) {
  await ElMessageBox.confirm(`确认将「${row.title}」的所有自定义字段恢复为总部当前值吗？`, '恢复跟随总部', {
    confirmButtonText: '确认恢复',
    cancelButtonText: '取消',
    type: 'warning',
  })
  busyId.value = row.id
  try {
    await branchProductApi.followHq(row.id)
    ElMessage.success('已恢复跟随总部')
    await load()
  } finally {
    busyId.value = null
  }
}

watch(
  () => store.currentStoreId,
  (id) => {
    if (id && locations.value.some((l) => l.locationId === id) && locationId.value !== id) {
      locationId.value = id
      page.pageNo = 1
      void load()
    }
  },
)

onMounted(async () => {
  locations.value = await branchProductApi.locations().catch(() => [])
  if (store.currentStoreId && locations.value.some((l) => l.locationId === store.currentStoreId)) {
    locationId.value = store.currentStoreId
  } else if (locations.value.length) {
    locationId.value = locations.value[0].locationId
  }
  await load()
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <h2>门店商品</h2>
      <div class="filters">
        <el-select v-model="locationId" placeholder="选择门店" style="width: 200px" @change="search">
          <el-option v-for="loc in locations" :key="loc.locationId" :value="loc.locationId" :label="`${loc.name}（${loc.code}）`" />
        </el-select>
        <el-input v-model="keyword" placeholder="搜索商品标题" clearable style="width: 220px" @keyup.enter="search" @clear="search" />
        <el-button @click="search">查询</el-button>
      </div>
    </div>

    <el-card shadow="never">
      <el-table v-loading="loading" :data="rows" row-key="id">
        <el-table-column label="商品信息" min-width="260">
          <template #default="{ row }">
            <div class="goods">
              <img v-if="row.mainImageUrl" :src="row.mainImageUrl" alt="" class="thumb" />
              <div v-else class="thumb placeholder">无图</div>
              <div>
                <div class="title">{{ row.title }}</div>
                <div class="sub">{{ row.categoryName }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="门店售价 / 总部价" width="180">
          <template #default="{ row }">
            <div>{{ priceRangeText(row.minPrice, row.maxPrice) }}</div>
            <div class="sub">总部：{{ priceRangeText(row.hqMinPrice, row.hqMaxPrice) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="售卖状态" width="140">
          <template #default="{ row }">
            <el-tag v-if="row.hqStatus === 'OFF_SHELF'" size="small" type="info">总部已下架</el-tag>
            <el-tag v-else size="small" :type="row.onSale ? 'success' : 'warning'">
              {{ row.onSale ? '出售中' : '门店下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="自定义字段" min-width="160">
          <template #default="{ row }">
            <template v-if="row.overriddenFields?.length">
              <el-tag v-for="f in row.overriddenFields" :key="f" size="small" type="warning" effect="plain" class="field-tag">
                {{ fieldLabel(f) }}
              </el-tag>
            </template>
            <span v-else class="sub">跟随总部</span>
          </template>
        </el-table-column>
        <el-table-column label="同步状态" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.syncStatus" size="small" :type="SYNC_STATUS_TAG[row.syncStatus as keyof typeof SYNC_STATUS_TAG]">
              {{ SYNC_STATUS_LABEL[row.syncStatus as keyof typeof SYNC_STATUS_LABEL] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="edit(row.id)">编辑</el-button>
            <el-button
              v-if="row.hqStatus === 'ON_SALE' && row.status === 'ON_SALE'"
              link
              type="primary"
              :loading="busyId === row.id"
              @click="toggleStatus(row, 'OFF_SHELF')"
            >
              下架
            </el-button>
            <el-button
              v-else-if="row.hqStatus === 'ON_SALE'"
              link
              type="primary"
              :loading="busyId === row.id"
              @click="toggleStatus(row, 'ON_SALE')"
            >
              上架
            </el-button>
            <el-button
              v-if="row.overriddenFields?.length"
              link
              type="warning"
              :loading="busyId === row.id"
              @click="followHq(row)"
            >
              恢复总部
            </el-button>
          </template>
        </el-table-column>
        <template #empty>{{ locationId ? '该门店暂无已下发商品' : '暂无可管理的门店' }}</template>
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
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
  gap: 12px;
  flex-wrap: wrap;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.filters {
  display: flex;
  align-items: center;
  gap: 8px;
}
.goods {
  display: flex;
  align-items: center;
  gap: 10px;
}
.thumb {
  width: 44px;
  height: 44px;
  border-radius: 6px;
  object-fit: cover;
  flex: none;
}
.placeholder {
  display: grid;
  place-items: center;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.title {
  font-weight: 500;
}
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.field-tag {
  margin-right: 4px;
  margin-bottom: 2px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
