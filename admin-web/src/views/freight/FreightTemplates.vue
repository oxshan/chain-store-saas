<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { ApiError, type ValidationErrors } from '@/api'
import {
  freightApi,
  listProvinces,
  type FreightPreviewView,
  type FreightTemplateSummary,
  type RegionView,
} from '@/api/freight'
import RegionPicker from './RegionPicker.vue'
import {
  emptyForm,
  formatFen,
  nextKey,
  summaryText,
  takenCodes,
  toForm,
  toRequest,
  unitLabel,
  validateForm,
  yuanToFen,
  type TemplateForm,
} from './freight'

const templates = ref<FreightTemplateSummary[]>([])
const total = ref(0)
const provinces = ref<RegionView[]>([])
const listLoading = ref(false)
const formLoading = ref(false)
const saving = ref(false)

/** 当前编辑的模板：已有模板的 ID，'new' 为新建，null 为未选择 */
const currentId = ref<string | null>(null)
const form = ref<TemplateForm>(emptyForm())
const snapshot = ref('')
const dirty = computed(() => currentId.value !== null && JSON.stringify(form.value) !== snapshot.value)
const labels = computed(() => unitLabel(form.value.chargeType))
const provinceName = computed(() => new Map(provinces.value.map((p) => [p.code, p.name])))

function names(codes: string[]): string[] {
  return codes.map((c) => provinceName.value.get(c) ?? c)
}

async function loadList() {
  listLoading.value = true
  try {
    const page = await freightApi.list()
    templates.value = page.list
    total.value = page.total
  } finally {
    listLoading.value = false
  }
}

function resetForm(next: TemplateForm) {
  form.value = next
  snapshot.value = JSON.stringify(next)
  preview.result = null
}

async function confirmDiscard(): Promise<boolean> {
  if (!dirty.value) {
    return true
  }
  try {
    await ElMessageBox.confirm('当前模板有未保存的修改，确定放弃吗？', '提示', { type: 'warning', confirmButtonText: '放弃修改' })
    return true
  } catch {
    return false
  }
}

async function select(id: string) {
  if (id === currentId.value || !(await confirmDiscard())) {
    return
  }
  formLoading.value = true
  try {
    const view = await freightApi.get(id)
    currentId.value = id
    resetForm(toForm(view))
  } finally {
    formLoading.value = false
  }
}

async function createNew() {
  if (!(await confirmDiscard())) {
    return
  }
  currentId.value = 'new'
  resetForm(emptyForm())
}

function addRegionRule() {
  const d = form.value.defaultRule
  form.value.regionRules.push({
    key: nextKey(),
    regionCodes: [],
    firstUnit: d.firstUnit ?? 1,
    firstFee: d.firstFee ?? 0,
    additionalUnit: d.additionalUnit ?? 1,
    additionalFee: d.additionalFee ?? 0,
  })
  openPicker(form.value.regionRules[form.value.regionRules.length - 1].key)
}

function removeRegionRule(key: number) {
  form.value.regionRules = form.value.regionRules.filter((r) => r.key !== key)
}

// ---------- 地区选择 ----------

const picker = reactive({ visible: false, target: 'undeliverable' as number | 'undeliverable' })
const pickerSelected = computed(() =>
  picker.target === 'undeliverable'
    ? form.value.undeliverableCodes
    : (form.value.regionRules.find((r) => r.key === picker.target)?.regionCodes ?? []),
)
const pickerTaken = computed(() => takenCodes(form.value, picker.target))

function openPicker(target: number | 'undeliverable') {
  picker.target = target
  picker.visible = true
}

function applyPicker(codes: string[]) {
  if (picker.target === 'undeliverable') {
    form.value.undeliverableCodes = codes
    return
  }
  const rule = form.value.regionRules.find((r) => r.key === picker.target)
  if (rule) {
    rule.regionCodes = codes
  }
}

// ---------- 保存 / 删除 ----------

function showError(e: unknown) {
  if (e instanceof ApiError) {
    const errors = (e.data as ValidationErrors | null)?.errors
    ElMessage.error(errors?.length ? errors[0].message : e.message)
  }
}

async function save() {
  const error = validateForm(form.value)
  if (error) {
    ElMessage.warning(error)
    return
  }
  saving.value = true
  try {
    const body = toRequest(form.value)
    const saved = currentId.value === 'new' || currentId.value === null
      ? await freightApi.create(body)
      : await freightApi.update(currentId.value, body)
    currentId.value = saved.id
    resetForm(toForm(saved))
    ElMessage.success('已保存')
    await loadList()
  } catch (e) {
    showError(e)
  } finally {
    saving.value = false
  }
}

async function cancel() {
  if (currentId.value && currentId.value !== 'new') {
    const id = currentId.value
    currentId.value = null
    snapshot.value = JSON.stringify(form.value)
    await select(id)
  } else {
    currentId.value = null
  }
}

async function remove() {
  const id = currentId.value
  if (!id || id === 'new') {
    return
  }
  try {
    await ElMessageBox.confirm(`确定删除运费模板「${form.value.name}」吗？`, '删除模板', { type: 'warning', confirmButtonText: '删除' })
  } catch {
    return
  }
  await freightApi.remove(id)
  ElMessage.success('已删除')
  currentId.value = null
  await loadList()
}

// ---------- 试算 ----------

const preview = reactive({
  provinceCode: '330000',
  quantity: 1,
  weightGrams: 1000,
  goodsAmount: 50 as number | null,
  loading: false,
  result: null as FreightPreviewView | null,
})

async function runPreview() {
  const error = validateForm(form.value)
  if (error) {
    ElMessage.warning(error)
    return
  }
  preview.loading = true
  try {
    preview.result = await freightApi.preview({
      template: toRequest(form.value),
      provinceCode: preview.provinceCode,
      quantity: preview.quantity,
      weightGrams: preview.weightGrams,
      goodsAmount: yuanToFen(preview.goodsAmount) ?? 0,
    })
  } catch (e) {
    showError(e)
  } finally {
    preview.loading = false
  }
}

const previewText = computed(() => {
  const r = preview.result
  if (!r) {
    return ''
  }
  if (!r.deliverable) {
    return `${r.provinceName}不配送`
  }
  if (r.freeShipping) {
    return `${r.provinceName}：满额包邮，运费 ${formatFen(0)}`
  }
  return `${r.provinceName}：运费 ${formatFen(r.freightAmount)}（${r.matchedRule === 'REGION' ? '指定地区运费' : '默认运费'}）`
})

onMounted(async () => {
  const [, regionList] = await Promise.all([loadList(), listProvinces()])
  provinces.value = regionList
  if (templates.value.length > 0) {
    await select(templates.value[0].id)
  }
})
</script>

<template>
  <div class="page">
    <div class="page-header">
      <h1>运费模板</h1>
      <el-button type="primary" @click="createNew">新建模板</el-button>
    </div>

    <div class="layout">
      <section v-loading="listLoading" class="list" aria-label="模板列表">
        <div class="list-count">共 {{ total }} 个模板</div>
        <button
          v-for="t in templates"
          :key="t.id"
          type="button"
          class="tpl"
          :class="{ active: t.id === currentId }"
          @click="select(t.id)"
        >
          <span class="tpl-name">{{ t.name }}</span>
          <span class="tpl-desc">{{ summaryText(t) }}</span>
        </button>
        <div v-if="currentId === 'new'" class="tpl active">
          <span class="tpl-name">{{ form.name.trim() || '新模板' }}</span>
          <span class="tpl-desc">未保存</span>
        </div>
        <el-empty v-if="!listLoading && templates.length === 0 && currentId !== 'new'" description="还没有运费模板" :image-size="64" />
      </section>

      <section v-if="currentId" v-loading="formLoading" class="editor" aria-label="编辑模板">
        <el-form label-width="96px" label-position="right" @submit.prevent>
          <el-form-item label="模板名称" required>
            <el-input v-model="form.name" maxlength="64" placeholder="例如：全国包邮（偏远地区另计）" class="w-280" />
          </el-form-item>
          <el-form-item label="计费方式" required>
            <el-radio-group v-model="form.chargeType">
              <el-radio value="BY_PIECE">按件数</el-radio>
              <el-radio value="BY_WEIGHT">按重量</el-radio>
            </el-radio-group>
          </el-form-item>

          <el-form-item label="运费规则" required>
            <div class="rules">
              <table class="rule-table">
                <thead>
                  <tr>
                    <th class="col-region">可配送区域</th>
                    <th>{{ labels.first }}（{{ labels.unit }}）</th>
                    <th>首费（元）</th>
                    <th>{{ labels.additional }}（{{ labels.unit }}）</th>
                    <th>续费（元）</th>
                    <th class="col-op">操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr>
                    <td class="col-region">
                      <div class="region-title">默认运费</div>
                      <div class="region-sub">除指定地区外的其他地区</div>
                    </td>
                    <template v-if="form.defaultRule.deliverable">
                      <td><el-input-number v-model="form.defaultRule.firstUnit" :min="1" :step="1" step-strictly :controls="false" size="small" /></td>
                      <td><el-input-number v-model="form.defaultRule.firstFee" :min="0" :precision="2" :controls="false" size="small" /></td>
                      <td><el-input-number v-model="form.defaultRule.additionalUnit" :min="1" :step="1" step-strictly :controls="false" size="small" /></td>
                      <td><el-input-number v-model="form.defaultRule.additionalFee" :min="0" :precision="2" :controls="false" size="small" /></td>
                    </template>
                    <td v-else colspan="4" class="muted">其他地区不配送，只配送下面指定的地区</td>
                    <td class="col-op">
                      <el-checkbox v-model="form.defaultRule.deliverable" size="small">配送</el-checkbox>
                    </td>
                  </tr>
                  <tr v-for="rule in form.regionRules" :key="rule.key">
                    <td class="col-region">
                      <div class="tags">
                        <el-tag v-for="n in names(rule.regionCodes)" :key="n" size="small" type="info">{{ n }}</el-tag>
                        <span v-if="rule.regionCodes.length === 0" class="muted">未选择地区</span>
                        <el-button link type="primary" size="small" @click="openPicker(rule.key)">编辑</el-button>
                      </div>
                    </td>
                    <td><el-input-number v-model="rule.firstUnit" :min="1" :step="1" step-strictly :controls="false" size="small" /></td>
                    <td><el-input-number v-model="rule.firstFee" :min="0" :precision="2" :controls="false" size="small" /></td>
                    <td><el-input-number v-model="rule.additionalUnit" :min="1" :step="1" step-strictly :controls="false" size="small" /></td>
                    <td><el-input-number v-model="rule.additionalFee" :min="0" :precision="2" :controls="false" size="small" /></td>
                    <td class="col-op"><el-button link type="danger" size="small" @click="removeRegionRule(rule.key)">删除</el-button></td>
                  </tr>
                </tbody>
              </table>
              <el-button link type="primary" class="add-rule" @click="addRegionRule">+ 为指定地区设置运费</el-button>
              <div class="hint">
                {{ form.chargeType === 'BY_WEIGHT' ? '重量单位为克；超出首重的部分每满续重收一次续费，不足按一次算' : '超出首件的部分每满续件收一次续费，不足按一次算' }}
              </div>
            </div>
          </el-form-item>

          <el-form-item label="包邮条件">
            <el-checkbox v-model="form.freeShippingEnabled">商品金额满</el-checkbox>
            <el-input-number v-model="form.freeThreshold" :min="0.01" :precision="2" :controls="false" :disabled="!form.freeShippingEnabled" size="small" class="threshold" />
            <span class="unit">元包邮</span>
            <span class="hint inline">按使用本模板的商品金额合计判断；不配送地区不包邮</span>
          </el-form-item>

          <el-form-item label="不配送地区">
            <div class="undeliverable tags">
              <el-tag v-for="n in names(form.undeliverableCodes)" :key="n" size="small" type="info">{{ n }}</el-tag>
              <span v-if="form.undeliverableCodes.length === 0" class="muted">无</span>
              <el-button link type="primary" size="small" @click="openPicker('undeliverable')">编辑</el-button>
            </div>
            <div class="hint">这些地区的买家下单时会提示「该地址暂不支持配送」</div>
          </el-form-item>

          <el-form-item label="运费试算">
            <div class="preview">
              <el-select v-model="preview.provinceCode" filterable size="small" class="w-160" aria-label="收货省份">
                <el-option v-for="p in provinces" :key="p.code" :label="p.name" :value="p.code" />
              </el-select>
              <template v-if="form.chargeType === 'BY_PIECE'">
                <el-input-number v-model="preview.quantity" :min="1" :step="1" step-strictly :controls="false" size="small" class="w-80" aria-label="件数" />
                <span class="unit">件</span>
              </template>
              <template v-else>
                <el-input-number v-model="preview.weightGrams" :min="0" :step="1" step-strictly :controls="false" size="small" class="w-100" aria-label="重量" />
                <span class="unit">克</span>
              </template>
              <span class="unit">商品金额</span>
              <el-input-number v-model="preview.goodsAmount" :min="0" :precision="2" :controls="false" size="small" class="w-100" aria-label="商品金额" />
              <span class="unit">元</span>
              <el-button size="small" :loading="preview.loading" @click="runPreview">试算</el-button>
              <span v-if="preview.result" class="preview-result" :class="{ bad: !preview.result.deliverable }">{{ previewText }}</span>
            </div>
          </el-form-item>
        </el-form>

        <div class="footer">
          <div>
            <el-button type="primary" :loading="saving" @click="save">保存</el-button>
            <el-button @click="cancel">取消</el-button>
          </div>
          <el-button v-if="currentId !== 'new'" type="danger" plain @click="remove">删除模板</el-button>
        </div>
      </section>

      <section v-else class="editor placeholder">
        <el-empty description="选择左侧的模板进行编辑，或新建一个模板" />
      </section>
    </div>

    <RegionPicker
      v-model="picker.visible"
      :title="picker.target === 'undeliverable' ? '选择不配送地区' : '选择指定地区'"
      :provinces="provinces"
      :selected="pickerSelected"
      :taken="pickerTaken"
      @confirm="applyPicker"
    />
  </div>
</template>

<style scoped>
.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}
.page-header h1 {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
}
.layout {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}
.list {
  width: 280px;
  flex: none;
  background: var(--el-color-white);
  border-radius: 4px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-height: 160px;
}
.list-count {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.tpl {
  text-align: left;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  background: var(--el-color-white);
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  cursor: pointer;
  font: inherit;
}
.tpl:hover {
  border-color: var(--el-color-primary-light-5);
}
.tpl.active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.tpl-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.tpl-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.editor {
  flex: 1;
  min-width: 0;
  background: var(--el-color-white);
  border-radius: 4px;
  padding: 24px 24px 16px;
}
.editor.placeholder {
  padding: 48px 0;
}
.w-280 {
  width: 280px;
}
.w-160 {
  width: 160px;
}
.w-100 {
  width: 100px;
}
.w-80 {
  width: 80px;
}
.rules {
  width: 100%;
}
.rule-table {
  width: 100%;
  table-layout: fixed;
  border-collapse: collapse;
  border: 1px solid var(--el-border-color-lighter);
  font-size: 13px;
}
.rule-table th {
  background: var(--el-fill-color-light);
  font-weight: 500;
  color: var(--el-text-color-regular);
  text-align: left;
  padding: 8px 12px;
  white-space: nowrap;
}
.rule-table td {
  border-top: 1px solid var(--el-border-color-lighter);
  padding: 10px 12px;
  vertical-align: middle;
}
.rule-table .el-input-number {
  width: 100%;
  max-width: 110px;
}
.col-region {
  width: 32%;
}
.col-op {
  width: 76px;
}
.region-title {
  font-weight: 500;
  line-height: 20px;
}
.region-sub,
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 18px;
}
.tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 6px;
}
.tags .el-button {
  margin-left: 2px;
}
.add-rule {
  margin-top: 8px;
}
.hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 20px;
}
.hint.inline {
  margin-left: 12px;
}
.threshold {
  width: 96px;
  margin: 0 8px;
}
.unit {
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.undeliverable {
  width: 100%;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  padding: 6px 10px;
  min-height: 34px;
}
.preview {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.preview-result {
  font-size: 13px;
  color: var(--el-color-primary);
  font-weight: 500;
}
.preview-result.bad {
  color: var(--el-color-danger);
}
.footer {
  display: flex;
  justify-content: space-between;
  border-top: 1px solid var(--el-border-color-lighter);
  padding-top: 16px;
  margin-top: 8px;
}
</style>
