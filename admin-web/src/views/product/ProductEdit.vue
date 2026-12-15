<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, type ValidationErrors } from '@/api'
import { freightApi, type FreightTemplateSummary } from '@/api/freight'
import { categoryApi, hqProductApi } from '@/api/product'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { CategoryRsp } from '@/types/product'
import ImageUploader from './ImageUploader.vue'
import {
  FULFILLMENT_LABEL,
  MAX_SPEC_DIMS,
  categoryOptions,
  emptyProductForm,
  rebuildRows,
  specText,
  toProductForm,
  toSaveReq,
  validateProductForm,
  type ProductForm,
} from './product'

// 总部商品编辑（原型「商户后台 · 核心流程」04 商品编辑）
const props = defineProps<{ id?: string }>()
const router = useRouter()
const store = useMerchantContextStore()

const form = ref<ProductForm>(emptyProductForm())
const forceOverwrite = ref(false)
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const contentVersion = ref(0)
const categories = ref<CategoryRsp[]>([])
const templates = ref<FreightTemplateSummary[]>([])
const cascaderOptions = computed(() => categoryOptions(categories.value))
const dimNames = computed(() => form.value.dims.map((d) => d.name.trim()).filter((n) => n))
const needsFreight = computed(() => form.value.fulfillmentType !== 'PICKUP_ONLY')

onMounted(async () => {
  loading.value = true
  try {
    const [tree, freight] = await Promise.all([categoryApi.tree(), freightApi.list().catch(() => null)])
    categories.value = tree
    templates.value = freight?.list ?? []
    if (props.id) {
      const product = await hqProductApi.get(props.id)
      form.value = toProductForm(product)
      contentVersion.value = product.contentVersion
    }
  } finally {
    loading.value = false
  }
})

function rebuild() {
  const next = rebuildRows(form.value.dims, form.value.rows, form.value.disabledRows)
  form.value.rows = next.rows
  form.value.disabledRows = next.disabled
}

function addDim() {
  if (form.value.dims.length < MAX_SPEC_DIMS) {
    form.value.dims.push({ name: '', values: [] })
  }
}

function removeDim(index: number) {
  form.value.dims.splice(index, 1)
  rebuild()
}

function addOption() {
  form.value.options.push({ name: '', type: 'SELECT', required: false, choices: [] })
}

function onImages(keys: string[], urls: (string | null)[]) {
  form.value.imageKeys = keys
  form.value.imageUrls = urls
}

/** 批量填写：把第一行的价格应用到所有行 */
function fillDown() {
  const [first, ...rest] = form.value.rows
  if (!first) {
    return
  }
  for (const row of rest) {
    row.price = first.price
    row.originalPrice = first.originalPrice
    row.weightGrams = first.weightGrams
  }
}

async function save() {
  error.value = validateProductForm(form.value)
  if (error.value) {
    return
  }
  saving.value = true
  try {
    const body = toSaveReq(form.value)
    const saved = props.id
      ? await hqProductApi.update(props.id, { ...body, forceOverwrite: forceOverwrite.value })
      : await hqProductApi.create({ ...body, status: 'ON_SALE' })
    ElMessage.success(saved.syncTaskId ? '商品已保存，正在同步到门店' : '商品已保存')
    void router.push({ name: 'merchant-products' })
  } catch (e) {
    if (e instanceof ApiError) {
      const errors = (e.data as ValidationErrors | null)?.errors
      error.value = errors?.length ? errors[0].message : e.message
    } else {
      throw e
    }
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div v-loading="loading" class="page">
    <div class="page-head">
      <h2>
        <router-link :to="{ name: 'merchant-products' }" class="crumb">商品列表</router-link>
        / {{ id ? `编辑商品 · ${form.title}` : '新建总部商品' }}
      </h2>
      <span class="hint">总部视角 · 新商品各门店 / 仓库库存默认为 0<template v-if="id"> · 内容版本 v{{ contentVersion }}</template></span>
    </div>

    <el-form label-width="96px" @submit.prevent="save">
      <el-card shadow="never" class="section">
        <template #header><span class="section-title">基本信息与商品图</span></template>
        <el-row :gutter="24">
          <el-col :span="12">
            <el-form-item label="商品标题" required>
              <el-input v-model="form.title" maxlength="128" show-word-limit placeholder="如：柑橘伯爵鲜奶生日蛋糕" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="商品分类" required>
              <el-cascader
                v-model="form.categoryId"
                :options="cascaderOptions"
                :props="{ checkStrictly: true, emitPath: false }"
                placeholder="选择分类"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="副标题">
              <el-input v-model="form.subtitle" maxlength="255" placeholder="一句话卖点，可不填" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="排序值">
              <el-input-number v-model="form.sort" :min="0" :max="999999" />
              <span class="hint inline">小的在前</span>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="商品图">
              <ImageUploader :keys="form.imageKeys" :urls="form.imageUrls" @change="onImages" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-card>

      <el-card shadow="never" class="section">
        <template #header>
          <span class="section-title">规格与 SKU 明细</span>
          <span v-if="dimNames.length" class="hint inline">{{ form.rows.length }} 个 SKU</span>
        </template>
        <div v-for="(dim, i) in form.dims" :key="i" class="dim">
          <el-input v-model="dim.name" placeholder="规格项，如 尺寸" maxlength="16" style="width: 160px" @change="rebuild" />
          <el-select
            v-model="dim.values"
            multiple
            filterable
            allow-create
            default-first-option
            :reserve-keyword="false"
            placeholder="输入规格值后回车，如 6寸"
            style="flex: 1"
            @change="rebuild"
          />
          <el-button link type="danger" @click="removeDim(i)">删除</el-button>
        </div>
        <el-button v-if="form.dims.length < MAX_SPEC_DIMS" link type="primary" @click="addDim">+ 添加规格项</el-button>
        <span v-if="!form.dims.length" class="hint inline">不添加规格项即为单规格商品</span>

        <el-table :data="form.rows" class="sku-table" size="small">
          <el-table-column v-for="name in dimNames" :key="name" :label="name" min-width="100">
            <template #default="{ row }">{{ row.spec[name] }}</template>
          </el-table-column>
          <el-table-column v-if="!dimNames.length" label="规格" min-width="100">
            <template #default>默认</template>
          </el-table-column>
          <el-table-column min-width="140">
            <template #header>
              售价（元）<el-button v-if="form.rows.length > 1" link type="primary" size="small" @click="fillDown">批量填充</el-button>
            </template>
            <template #default="{ row }"><el-input v-model="row.price" placeholder="0.00" /></template>
          </el-table-column>
          <el-table-column label="划线价（元）" min-width="120">
            <template #default="{ row }"><el-input v-model="row.originalPrice" placeholder="可不填" /></template>
          </el-table-column>
          <el-table-column label="重量（克）" min-width="120">
            <template #default="{ row }"><el-input-number v-model="row.weightGrams" :min="0" :max="1000000" controls-position="right" /></template>
          </el-table-column>
          <el-table-column label="SKU 编码" min-width="140">
            <template #default="{ row }"><el-input v-model="row.skuCode" maxlength="64" :placeholder="specText(row.spec) || 'SKU 编码'" /></template>
          </el-table-column>
        </el-table>
        <p v-if="form.disabledRows.length" class="hint">另有 {{ form.disabledRows.length }} 个已停用的规格（订单和购物车仍可能引用，保留不删）</p>
      </el-card>

      <el-card shadow="never" class="section">
        <template #header><span class="section-title">加购配饰</span><span class="hint inline">如蜡烛、生日牌文字；不加价</span></template>
        <div v-for="(option, i) in form.options" :key="i" class="option">
          <el-input v-model="option.name" placeholder="名称，如 蜡烛" maxlength="32" style="width: 160px" />
          <el-radio-group v-model="option.type">
            <el-radio-button value="SELECT">选择</el-radio-button>
            <el-radio-button value="TEXT">填写文字</el-radio-button>
          </el-radio-group>
          <el-select
            v-if="option.type === 'SELECT'"
            v-model="option.choices"
            multiple
            filterable
            allow-create
            default-first-option
            :reserve-keyword="false"
            placeholder="输入可选值后回车"
            style="flex: 1"
          />
          <span v-else class="hint" style="flex: 1">顾客下单时填写文字</span>
          <el-checkbox v-model="option.required">必填</el-checkbox>
          <el-button link type="danger" @click="form.options.splice(i, 1)">删除</el-button>
        </div>
        <el-button link type="primary" @click="addOption">+ 添加加购项</el-button>
      </el-card>

      <el-card shadow="never" class="section">
        <template #header><span class="section-title">履约方式、预订与售后规则</span></template>
        <el-row :gutter="24">
          <el-col :span="12">
            <el-form-item label="履约方式" required>
              <el-radio-group v-model="form.fulfillmentType">
                <el-radio v-for="(label, value) in FULFILLMENT_LABEL" :key="value" :value="value">{{ label }}</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="提前预订">
              <el-input-number v-model="form.presaleHours" :min="0" :max="720" :step="0.5" />
              <span class="hint inline">小时（0 = 现货；C 端最早可预约时间据此计算）</span>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="运费模板" :required="needsFreight">
              <el-select v-model="form.freightTemplateId" :disabled="!needsFreight" placeholder="选择运费模板" style="width: 100%">
                <el-option v-for="t in templates" :key="t.id" :label="t.name" :value="t.id" />
              </el-select>
              <span v-if="needsFreight && !templates.length" class="hint">
                还没有运费模板，先去 <router-link :to="{ name: 'merchant-freight-templates' }">设置运费模板</router-link>
              </span>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="七天无理由">
              <el-switch v-model="form.sevenDayReturn" />
              <span class="hint inline">{{ form.sevenDayReturn ? '支持（退货运费买家承担）' : '不支持（生鲜现做类建议关闭）' }}</span>
            </el-form-item>
          </el-col>
        </el-row>
      </el-card>

      <el-card shadow="never" class="section">
        <template #header><span class="section-title">商品详情</span><span class="hint inline">支持 HTML；保存时会过滤脚本等不安全内容</span></template>
        <el-input v-model="form.detailHtml" type="textarea" :rows="6" placeholder="<p>新鲜现做，冷藏保存 2 小时内食用</p>" />
      </el-card>

      <el-alert v-if="error" type="error" :closable="false" :title="error" class="error" />
      <div v-if="id && store.isChainCopyMode" class="force-box">
        <el-checkbox v-model="forceOverwrite">强制覆盖门店已修改的字段</el-checkbox>
        <span class="hint inline">默认不勾选，仅同步门店未改过的字段；勾选后所有门店副本恢复为总部值</span>
      </div>
      <div class="footer">
        <el-button @click="router.push({ name: 'merchant-products' })">取消返回</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ id ? '保存商品' : '保存并上架（各库存点库存为 0）' }}</el-button>
      </div>
    </el-form>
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
.crumb {
  color: var(--el-text-color-secondary);
  text-decoration: none;
  font-weight: normal;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.hint.inline {
  margin-left: 8px;
}
.section {
  margin-bottom: 16px;
}
.section-title {
  font-weight: 600;
  border-left: 3px solid var(--el-color-primary);
  padding-left: 8px;
}
.dim,
.option {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.sku-table {
  margin-top: 12px;
}
.error {
  margin-bottom: 12px;
}
.force-box {
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 10px;
}
.footer {
  display: flex;
  justify-content: center;
  gap: 12px;
  padding: 12px 0 24px;
}
</style>
