<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { categoryApi, hqProductApi } from '@/api/product'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { CategoryRsp, HqProductListRsp, ProductStatus } from '@/types/product'
import { formatDateTime } from '@/utils/format'
import DistributeDialog from './DistributeDialog.vue'
import { FULFILLMENT_LABEL, categoryOptions, presaleText, priceRangeText } from './product'

// 总部商品库（原型「商户后台 · 核心流程」03 商品列表）
const router = useRouter()
const store = useMerchantContextStore()

const distributeVisible = ref(false)
const distributeIds = ref<string[]>([])
const distributeSummary = ref('')

const tab = ref<ProductStatus>('ON_SALE')
const counts = reactive<Record<ProductStatus, number>>({ ON_SALE: 0, OFF_SHELF: 0 })
const filters = reactive({ keyword: '', categoryId: '' })
const page = reactive({ pageNo: 1, pageSize: 20 })
const rows = ref<HqProductListRsp[]>([])
const total = ref(0)
const loading = ref(false)
const selected = ref<HqProductListRsp[]>([])
const categories = ref<CategoryRsp[]>([])
const cascaderOptions = computed(() => categoryOptions(categories.value))

function query(status: ProductStatus, pageNo: number, pageSize: number) {
  return hqProductApi.list({
    pageNo,
    pageSize,
    status,
    keyword: filters.keyword.trim() || undefined,
    categoryId: filters.categoryId || undefined,
  })
}

async function load() {
  loading.value = true
  try {
    const other: ProductStatus = tab.value === 'ON_SALE' ? 'OFF_SHELF' : 'ON_SALE'
    const [result, otherResult] = await Promise.all([query(tab.value, page.pageNo, page.pageSize), query(other, 1, 1)])
    rows.value = result.list
    total.value = result.total
    counts[tab.value] = result.total
    counts[other] = otherResult.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.pageNo = 1
  void load()
}

function switchTab() {
  page.pageNo = 1
  selected.value = []
  void load()
}

function changePage(pageNo: number) {
  page.pageNo = pageNo
  void load()
}

async function setStatus(ids: string[], status: ProductStatus) {
  if (ids.length === 0) {
    return
  }
  const result = await hqProductApi.updateStatus(ids, status)
  ElMessage.success(`已${status === 'ON_SALE' ? '上架' : '下架'} ${result.updatedCount} 个商品`)
  selected.value = []
  await load()
}

function edit(id?: string) {
  void router.push(id ? { name: 'merchant-product-edit', params: { id } } : { name: 'merchant-product-create' })
}

function openDistribute(list: HqProductListRsp[]) {
  if (!list.length) {
    return
  }
  distributeIds.value = list.map((r) => r.id)
  distributeSummary.value = list.length === 1 ? list[0].title : `${list[0].title} 等`
  distributeVisible.value = true
}

onMounted(async () => {
  categories.value = await categoryApi.tree().catch(() => [])
  await load()
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <h2>商品列表</h2>
      <el-button type="primary" @click="edit()">+ 新建总部商品</el-button>
    </div>

    <el-card shadow="never">
      <el-tabs v-model="tab" @tab-change="switchTab">
        <el-tab-pane :label="`出售中 (${counts.ON_SALE})`" name="ON_SALE" />
        <el-tab-pane :label="`已下架 (${counts.OFF_SHELF})`" name="OFF_SHELF" />
      </el-tabs>

      <div class="toolbar">
        <div class="batch">
          <el-button v-if="tab === 'OFF_SHELF'" :disabled="!selected.length" @click="setStatus(selected.map((r) => r.id), 'ON_SALE')">
            批量上架
          </el-button>
          <el-button v-else :disabled="!selected.length" @click="setStatus(selected.map((r) => r.id), 'OFF_SHELF')">批量下架</el-button>
          <el-button v-if="store.isChainCopyMode" type="primary" plain :disabled="!selected.length" @click="openDistribute(selected)">
            批量下发到门店
          </el-button>
          <span v-if="selected.length" class="hint">已选 {{ selected.length }} 个</span>
        </div>
        <div class="filters">
          <el-cascader
            v-model="filters.categoryId"
            :options="cascaderOptions"
            :props="{ checkStrictly: true, emitPath: false }"
            clearable
            placeholder="全部分类"
            @change="search"
          />
          <el-input v-model="filters.keyword" placeholder="搜索商品标题" clearable style="width: 220px" @keyup.enter="search" @clear="search" />
          <el-button @click="search">查询</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="rows" row-key="id" @selection-change="(v: HqProductListRsp[]) => (selected = v)">
        <el-table-column type="selection" width="44" />
        <el-table-column label="商品信息" min-width="300">
          <template #default="{ row }">
            <div class="goods">
              <img v-if="row.mainImageUrl" :src="row.mainImageUrl" alt="" class="thumb" />
              <div v-else class="thumb placeholder">无图</div>
              <div class="goods-text">
                <div class="title">{{ row.title }}</div>
                <div class="sub">
                  {{ row.specSummary || '单规格' }} · {{ row.activeSkuCount }} 个 SKU · {{ presaleText(row.presaleLeadMinutes) }}
                </div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="categoryName" label="分类" min-width="140" />
        <el-table-column label="总部售价" width="160">
          <template #default="{ row }">{{ priceRangeText(row.minPrice, row.maxPrice) }}</template>
        </el-table-column>
        <el-table-column label="履约方式" width="120">
          <template #default="{ row }">
            <el-tag size="small" :type="row.fulfillmentType === 'PICKUP_ONLY' ? 'warning' : 'primary'" effect="plain">
              {{ FULFILLMENT_LABEL[row.fulfillmentType as keyof typeof FULFILLMENT_LABEL] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="store.isChainCopyMode" label="已下发门店" width="140">
          <template #default="{ row }">
            <span>{{ row.distributedCount }} 家</span>
            <el-tag v-if="row.syncFailedCount > 0" size="small" type="danger" style="margin-left: 6px">
              失败 {{ row.syncFailedCount }}
            </el-tag>
            <el-tag v-else-if="row.syncPendingCount > 0" size="small" type="warning" style="margin-left: 6px">
              待同步 {{ row.syncPendingCount }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="sort" label="排序" width="80" />
        <el-table-column label="更新时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" :width="store.isChainCopyMode ? 180 : 140" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="edit(row.id)">编辑</el-button>
            <el-button v-if="store.isChainCopyMode" link type="primary" @click="openDistribute([row])">下发</el-button>
            <el-button v-if="row.status === 'ON_SALE'" link type="primary" @click="setStatus([row.id], 'OFF_SHELF')">下架</el-button>
            <el-button v-else link type="primary" @click="setStatus([row.id], 'ON_SALE')">上架</el-button>
          </template>
        </el-table-column>
        <template #empty>{{ tab === 'ON_SALE' ? '没有出售中的商品' : '没有已下架的商品' }}</template>
      </el-table>

      <div class="pager">
        <el-pagination
          layout="total, prev, pager, next"
          :total="total"
          :page-size="page.pageSize"
          :current-page="page.pageNo"
          @current-change="changePage"
        />
      </div>
    </el-card>
    <DistributeDialog
      v-model:visible="distributeVisible"
      :product-ids="distributeIds"
      :product-summary="distributeSummary"
      @distributed="load"
    />
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
h2 {
  margin: 0;
  font-size: 18px;
}
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
  gap: 12px;
}
.batch,
.filters {
  display: flex;
  align-items: center;
  gap: 8px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.goods {
  display: flex;
  align-items: center;
  gap: 10px;
}
.thumb {
  width: 48px;
  height: 48px;
  border-radius: 4px;
  object-fit: cover;
  flex: none;
}
.thumb.placeholder {
  background: var(--el-fill-color);
  color: var(--el-text-color-placeholder);
  font-size: 12px;
  display: grid;
  place-items: center;
}
.title {
  font-weight: 500;
  color: var(--el-text-color-primary);
}
.sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
