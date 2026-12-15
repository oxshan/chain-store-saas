<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { branchProductApi } from '@/api/product'
import type { BranchProductRsp, BranchProductUpdateReq, ProductStatus } from '@/types/product'
import { FULFILLMENT_LABEL, fenToYuanText, yuanToFen } from './product'
import { SYNC_STATUS_LABEL, SYNC_STATUS_TAG, fieldLabel } from './syncLabels'

// 门店商品编辑（原型 05c 门店商品编辑）
const props = defineProps<{ id: string }>()
const router = useRouter()

const loading = ref(false)
const saving = ref(false)
const error = ref('')
const detail = ref<BranchProductRsp | null>(null)

const title = ref('')
const detailHtml = ref('')
const presaleLeadMinutes = ref(0)
const status = ref<ProductStatus>('ON_SALE')
const skuPrices = ref<Record<string, string>>({})

const editable = computed(() => new Set(detail.value?.editableFields ?? []))
const overridden = computed(() => new Set(detail.value?.overriddenFields ?? []))

function fill(data: BranchProductRsp) {
  detail.value = data
  title.value = data.title
  detailHtml.value = data.detailHtml ?? ''
  presaleLeadMinutes.value = data.presaleLeadMinutes
  status.value = data.status
  const map: Record<string, string> = {}
  for (const s of data.skus) {
    map[s.hqSkuId] = (s.price / 100).toFixed(2)
  }
  skuPrices.value = map
}

async function load() {
  loading.value = true
  try {
    fill(await branchProductApi.get(props.id))
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!detail.value) {
    return
  }
  error.value = ''
  const req: BranchProductUpdateReq = {}

  if (editable.value.has('title') && title.value.trim() !== detail.value.title) {
    req.title = title.value.trim()
  }
  if (editable.value.has('detail_html') && detailHtml.value !== (detail.value.detailHtml ?? '')) {
    req.detailHtml = detailHtml.value
  }
  if (editable.value.has('presale_lead_minutes') && presaleLeadMinutes.value !== detail.value.presaleLeadMinutes) {
    req.presaleLeadMinutes = presaleLeadMinutes.value
  }
  if (editable.value.has('status') && status.value !== detail.value.status) {
    req.status = status.value
  }
  if (editable.value.has('price')) {
    const changedSkus: { hqSkuId: string; price: number }[] = []
    for (const s of detail.value.skus) {
      const fen = yuanToFen(skuPrices.value[s.hqSkuId] ?? '')
      if (fen === null || fen < 1) {
        error.value = `规格「${s.specText || '默认'}」售价格式不正确`
        return
      }
      if (fen !== s.price) {
        changedSkus.push({ hqSkuId: s.hqSkuId, price: fen })
      }
    }
    if (changedSkus.length) {
      req.skus = changedSkus
    }
  }

  if (Object.keys(req).length === 0) {
    ElMessage.info('未做任何修改')
    return
  }

  saving.value = true
  try {
    fill(await branchProductApi.update(props.id, req))
    ElMessage.success('门店商品已保存')
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '保存失败'
  } finally {
    saving.value = false
  }
}

async function restore(fields?: string[]) {
  const label = fields?.length ? fields.map(fieldLabel).join('、') : '全部字段'
  await ElMessageBox.confirm(`确认将「${label}」恢复为总部当前值吗？恢复后将重新跟随总部同步。`, '恢复跟随总部', {
    confirmButtonText: '确认恢复',
    cancelButtonText: '取消',
    type: 'warning',
  })
  saving.value = true
  try {
    fill(await branchProductApi.followHq(props.id, fields))
    ElMessage.success(`已将 ${label} 恢复为总部值`)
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
      <div class="head-left">
        <el-button @click="router.push({ name: 'merchant-branch-products' })">← 返回门店商品</el-button>
        <h2>门店商品编辑</h2>
        <el-tag v-if="detail" size="small" :type="SYNC_STATUS_TAG[detail.syncStatus]">
          {{ SYNC_STATUS_LABEL[detail.syncStatus] }}（v{{ detail.syncedVersion }} / 总部 v{{ detail.hqVersion }}）
        </el-tag>
      </div>
      <div v-if="detail" class="head-right">
        <el-button v-if="detail.overriddenFields.length" type="warning" plain :loading="saving" @click="restore()">
          全部恢复跟随总部
        </el-button>
        <el-button type="primary" :loading="saving" @click="save">保存修改</el-button>
      </div>
    </div>

    <el-alert v-if="error" type="error" :title="error" show-icon :closable="false" style="margin-bottom: 14px" />

    <template v-if="detail">
      <el-alert
        v-if="detail.hqStatus === 'OFF_SHELF'"
        type="warning"
        show-icon
        :closable="false"
        title="总部已下架此商品，当前所有门店均不可售，门店无法单独上架。"
        style="margin-bottom: 14px"
      />

      <el-card shadow="never" class="section">
        <template #header>
          <div class="card-head">
            <span>基本信息</span>
            <span class="meta">分类：{{ detail.categoryName }} · {{ FULFILLMENT_LABEL[detail.fulfillmentType] }}</span>
          </div>
        </template>

        <el-form label-width="110px">
          <el-form-item label="商品标题">
            <div class="field-row">
              <el-input v-model="title" :disabled="!editable.has('title')" maxlength="128" style="max-width: 440px" />
              <el-tag v-if="!editable.has('title')" size="small" type="info">总部统一维护</el-tag>
              <template v-else-if="overridden.has('title')">
                <el-tag size="small" type="warning">已自定义</el-tag>
                <el-button link type="primary" @click="restore(['title'])">恢复总部值</el-button>
              </template>
            </div>
            <div v-if="detail.title !== detail.hqTitle" class="hq-ref">总部值：{{ detail.hqTitle }}</div>
          </el-form-item>

          <el-form-item label="门店上下架">
            <div class="field-row">
              <el-radio-group v-model="status" :disabled="!editable.has('status') || detail.hqStatus === 'OFF_SHELF'">
                <el-radio value="ON_SALE">出售中</el-radio>
                <el-radio value="OFF_SHELF">门店下架</el-radio>
              </el-radio-group>
              <el-tag v-if="!editable.has('status')" size="small" type="info">总部统一维护</el-tag>
              <template v-else-if="overridden.has('status')">
                <el-tag size="small" type="warning">已自定义</el-tag>
                <el-button link type="primary" @click="restore(['status'])">恢复跟随总部</el-button>
              </template>
            </div>
          </el-form-item>

          <el-form-item label="提前预订(分)">
            <div class="field-row">
              <el-input-number v-model="presaleLeadMinutes" :min="0" :max="43200" :disabled="!editable.has('presale_lead_minutes')" />
              <el-tag v-if="!editable.has('presale_lead_minutes')" size="small" type="info">总部统一维护</el-tag>
              <template v-else-if="overridden.has('presale_lead_minutes')">
                <el-tag size="small" type="warning">已自定义</el-tag>
                <el-button link type="primary" @click="restore(['presale_lead_minutes'])">恢复总部值</el-button>
              </template>
            </div>
            <div v-if="detail.presaleLeadMinutes !== detail.hqPresaleLeadMinutes" class="hq-ref">
              总部值：{{ detail.hqPresaleLeadMinutes }} 分钟
            </div>
          </el-form-item>

          <el-form-item label="商品详情 HTML">
            <div class="field-col">
              <el-input
                v-model="detailHtml"
                type="textarea"
                :rows="5"
                :disabled="!editable.has('detail_html')"
                placeholder="商品图文详情"
              />
              <div class="field-row" style="margin-top: 6px">
                <el-tag v-if="!editable.has('detail_html')" size="small" type="info">总部统一维护</el-tag>
                <template v-else-if="overridden.has('detail_html')">
                  <el-tag size="small" type="warning">已自定义</el-tag>
                  <el-button link type="primary" @click="restore(['detail_html'])">恢复总部详情</el-button>
                </template>
              </div>
            </div>
          </el-form-item>
        </el-form>
      </el-card>

      <el-card shadow="never" class="section">
        <template #header>
          <div class="card-head">
            <span>规格与门店售价</span>
            <div>
              <el-tag v-if="!editable.has('price')" size="small" type="info">总部统一维护</el-tag>
              <el-button v-else-if="overridden.has('price')" link type="primary" @click="restore(['price'])">
                全部售价恢复总部价
              </el-button>
            </div>
          </div>
        </template>

        <el-table :data="detail.skus" row-key="id">
          <el-table-column label="规格" min-width="180">
            <template #default="{ row }">{{ row.specText || '默认规格' }}</template>
          </el-table-column>
          <el-table-column label="总部售价" width="130">
            <template #default="{ row }">{{ fenToYuanText(row.hqPrice) }}</template>
          </el-table-column>
          <el-table-column label="门店售价（元）" width="180">
            <template #default="{ row }">
              <el-input
                v-model="skuPrices[row.hqSkuId]"
                size="small"
                :disabled="!editable.has('price') || row.status !== 'ACTIVE'"
              />
            </template>
          </el-table-column>
          <el-table-column label="状态" width="140">
            <template #default="{ row }">
              <el-tag v-if="row.status !== 'ACTIVE'" size="small" type="info">已停用</el-tag>
              <el-tag v-else-if="row.priceOverridden" size="small" type="warning">门店改价</el-tag>
              <span v-else class="meta">跟随总部</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </template>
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
.head-left,
.head-right {
  display: flex;
  align-items: center;
  gap: 10px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.section {
  margin-bottom: 16px;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.field-row {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
}
.field-col {
  width: 100%;
  max-width: 640px;
}
.hq-ref {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 4px;
}
</style>
