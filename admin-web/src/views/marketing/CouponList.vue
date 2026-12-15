<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { ApiError } from '@/api'
import { marketingApi } from '@/api/marketing'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { ActivityStatus, CouponTemplateRsp, CouponType } from '@/types/marketing'
import {
  ACTIVITY_STATUS_LABEL,
  COUPON_TYPE_LABEL,
  createEmptyCouponForm,
  formatCouponBenefit,
  formatCouponValidity,
  formatStoreScope,
  toFormState,
  validateAndBuildCouponPayload,
  type CouponFormState,
} from './coupon'

// 优惠券列表与新建（原型「商户后台 · 核心流程」13；店长只读态见 15）
const contextStore = useMerchantContextStore()
const canEdit = computed(() => contextStore.can('marketing:edit'))
const stores = computed(() => contextStore.context?.stores ?? [])
const storeNameMap = computed(() => new Map(stores.value.map((s) => [s.id, s.name])))

// ---------- 列表 ----------
const filters = reactive<{
  status: ActivityStatus | ''
  type: CouponType | ''
  keyword: string
}>({
  status: '',
  type: '',
  keyword: '',
})
const page = reactive({ pageNo: 1, pageSize: 20 })
const coupons = ref<CouponTemplateRsp[]>([])
const total = ref(0)
const loading = ref(false)

async function loadList() {
  loading.value = true
  try {
    const res = await marketingApi.listCoupons({
      pageNo: page.pageNo,
      pageSize: page.pageSize,
      status: filters.status || undefined,
      type: filters.type || undefined,
      keyword: filters.keyword.trim() || undefined,
    })
    coupons.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.pageNo = 1
  void loadList()
}

function resetFilters() {
  filters.status = ''
  filters.type = ''
  filters.keyword = ''
  search()
}

function changePage(pageNo: number) {
  page.pageNo = pageNo
  void loadList()
}

// ---------- 新建 / 编辑抽屉 ----------
const drawerVisible = ref(false)
const submitting = ref(false)
const formError = ref('')
const editingCoupon = ref<CouponTemplateRsp | null>(null)
const form = reactive<CouponFormState>(createEmptyCouponForm())

const isEditMode = computed(() => editingCoupon.value !== null)
const ruleLocked = computed(() => (editingCoupon.value?.issuedQty ?? 0) > 0)
const minTotalQty = computed(() => Math.max(1, editingCoupon.value?.issuedQty ?? 1))

function assignForm(next: CouponFormState) {
  form.name = next.name
  form.type = next.type
  form.thresholdYuan = next.thresholdYuan
  form.discountYuan = next.discountYuan
  form.discountRate = next.discountRate
  form.maxDiscountYuan = next.maxDiscountYuan
  form.storeScope = next.storeScope
  form.storeIds = [...next.storeIds]
  form.productScope = next.productScope
  form.productIdsText = next.productIdsText
  form.validType = next.validType
  form.validRange = next.validRange ? [next.validRange[0], next.validRange[1]] : null
  form.validDays = next.validDays
  form.totalQty = next.totalQty
  form.perCustomerLimit = next.perCustomerLimit
}

function openCreate() {
  editingCoupon.value = null
  formError.value = ''
  assignForm(createEmptyCouponForm())
  drawerVisible.value = true
}

function openEdit(row: CouponTemplateRsp) {
  editingCoupon.value = row
  formError.value = ''
  assignForm(toFormState(row))
  drawerVisible.value = true
}

async function submitForm() {
  formError.value = ''
  const { payload, error } = validateAndBuildCouponPayload(form, minTotalQty.value)
  if (error || !payload) {
    formError.value = error ?? '请检查表单填写'
    return
  }
  submitting.value = true
  try {
    if (editingCoupon.value) {
      await marketingApi.updateCoupon(editingCoupon.value.id, payload)
      ElMessage.success('优惠券已更新')
    } else {
      await marketingApi.createCoupon(payload)
      ElMessage.success('优惠券已发布')
    }
    drawerVisible.value = false
    await loadList()
  } catch (err) {
    if (err instanceof ApiError) {
      formError.value = err.message
    } else {
      throw err
    }
  } finally {
    submitting.value = false
  }
}

async function confirmStop(row: CouponTemplateRsp) {
  try {
    await ElMessageBox.confirm(
      `确定停发「${row.name}」吗？停发后顾客不可再新领，已领出的优惠券在有效期内仍可使用。`,
      '停发确认',
      { type: 'warning', confirmButtonText: '确认停发', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  await marketingApi.stopCoupon(row.id)
  ElMessage.success('已停发')
  await loadList()
}

onMounted(() => {
  void loadList()
})
</script>

<template>
  <div class="coupon-page">
    <div class="page-head">
      <div>
        <h2 class="page-title">优惠券列表</h2>
        <p class="page-hint">规则 M9：单笔订单限用 1 张券（券不可叠加），可与满减和积分同时使用</p>
      </div>
      <el-button v-if="canEdit" type="primary" data-testid="create-coupon-btn" @click="openCreate">
        + 新建优惠券
      </el-button>
    </div>

    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-toolbar">
          <span class="card-title">全部优惠券（{{ total }}）</span>
          <div class="filter-bar">
            <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 120px" @change="search">
              <el-option label="发放中" value="ACTIVE" />
              <el-option label="已停发" value="STOPPED" />
            </el-select>
            <el-select v-model="filters.type" placeholder="全部类型" clearable style="width: 120px" @change="search">
              <el-option label="满减券" value="AMOUNT_OFF" />
              <el-option label="折扣券" value="DISCOUNT" />
            </el-select>
            <el-input
              v-model="filters.keyword"
              placeholder="搜索券名称"
              clearable
              style="width: 200px"
              @keyup.enter="search"
              @clear="search"
            />
            <el-button @click="search">查询</el-button>
            <el-button @click="resetFilters">重置</el-button>
          </div>
        </div>
      </template>

      <el-table v-loading="loading" :data="coupons" stripe>
        <el-table-column label="券名称 / 类型" min-width="200">
          <template #default="{ row }">
            <div class="coupon-name">{{ row.name }}</div>
            <div class="coupon-sub">
              {{ COUPON_TYPE_LABEL[row.type as CouponType] }} · 限领 {{ row.perCustomerLimit }} 张/人
            </div>
          </template>
        </el-table-column>

        <el-table-column label="面额与门槛" min-width="180">
          <template #default="{ row }">
            <span class="benefit-text">{{ formatCouponBenefit(row) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="适用门店" min-width="140">
          <template #default="{ row }">
            {{ formatStoreScope(row, storeNameMap, stores.length) }}
          </template>
        </el-table-column>

        <el-table-column label="有效期" min-width="180">
          <template #default="{ row }">
            {{ formatCouponValidity(row) }}
          </template>
        </el-table-column>

        <el-table-column label="已领 / 总量" width="130" align="right">
          <template #default="{ row }">
            {{ row.issuedQty.toLocaleString() }} / {{ row.totalQty.toLocaleString() }}
          </template>
        </el-table-column>

        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'primary' : 'info'" size="small">
              {{ ACTIVITY_STATUS_LABEL[row.status as ActivityStatus] }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column v-if="canEdit" label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="row.status === 'ACTIVE'"
              link
              type="danger"
              size="small"
              @click="confirmStop(row)"
            >
              停发
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          background
          layout="total, prev, pager, next"
          :total="total"
          :page-size="page.pageSize"
          :current-page="page.pageNo"
          @current-change="changePage"
        />
      </div>
    </el-card>

    <el-drawer
      v-model="drawerVisible"
      :title="isEditMode ? '编辑优惠券' : '新建优惠券'"
      size="480px"
      destroy-on-close
    >
      <el-alert
        v-if="ruleLocked"
        type="info"
        :closable="false"
        show-icon
        title="该优惠券已有用户领取，仅支持修改名称、增发总量及每人限领张数。"
        style="margin-bottom: 16px"
      />
      <el-alert
        v-if="formError"
        type="error"
        :closable="false"
        show-icon
        :title="formError"
        style="margin-bottom: 16px"
      />

      <el-form label-position="top">
        <el-form-item label="优惠券名称" required>
          <el-input v-model="form.name" maxlength="64" placeholder="例如：冬日生日蛋糕专享满200减30券" />
        </el-form-item>

        <el-form-item label="优惠券类型" required>
          <el-radio-group v-model="form.type" :disabled="ruleLocked">
            <el-radio value="AMOUNT_OFF">满减券</el-radio>
            <el-radio value="DISCOUNT">折扣券</el-radio>
          </el-radio-group>
        </el-form-item>

        <div class="two-col">
          <el-form-item label="使用门槛（元，0 表示无门槛）" required>
            <el-input-number
              v-model="form.thresholdYuan"
              :min="0"
              :precision="2"
              :step="10"
              :disabled="ruleLocked"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>

          <el-form-item v-if="form.type === 'AMOUNT_OFF'" label="减免面额（元）" required>
            <el-input-number
              v-model="form.discountYuan"
              :min="0.01"
              :precision="2"
              :step="5"
              :disabled="ruleLocked"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>

          <el-form-item v-else label="折扣率（1-99，如 88 = 8.8 折）" required>
            <el-input-number
              v-model="form.discountRate"
              :min="1"
              :max="99"
              :step="1"
              :disabled="ruleLocked"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
        </div>

        <el-form-item v-if="form.type === 'DISCOUNT'" label="最高抵扣封顶（元，选填）">
          <el-input-number
            v-model="form.maxDiscountYuan"
            :min="0.01"
            :precision="2"
            :step="10"
            :disabled="ruleLocked"
            controls-position="right"
            placeholder="不填则不封顶"
            style="width: 100%"
          />
        </el-form-item>

        <el-form-item label="适用门店" required>
          <el-radio-group v-model="form.storeScope" :disabled="ruleLocked">
            <el-radio value="ALL">全部门店</el-radio>
            <el-radio value="SPECIFIED">指定门店</el-radio>
          </el-radio-group>
          <el-select
            v-if="form.storeScope === 'SPECIFIED'"
            v-model="form.storeIds"
            multiple
            placeholder="请选择适用门店"
            :disabled="ruleLocked"
            style="width: 100%; margin-top: 8px"
          >
            <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>

        <el-form-item label="适用商品" required>
          <el-radio-group v-model="form.productScope" :disabled="ruleLocked">
            <el-radio value="ALL">全部商品</el-radio>
            <el-radio value="SPECIFIED">指定商品</el-radio>
          </el-radio-group>
          <el-input
            v-if="form.productScope === 'SPECIFIED'"
            v-model="form.productIdsText"
            :disabled="ruleLocked"
            placeholder="输入总部商品 ID，多个用逗号分隔"
            style="margin-top: 8px"
          />
        </el-form-item>

        <el-form-item label="有效期" required>
          <el-radio-group v-model="form.validType" :disabled="ruleLocked">
            <el-radio value="RELATIVE">领取后 N 天内有效</el-radio>
            <el-radio value="FIXED">固定起止时间</el-radio>
          </el-radio-group>
          <div v-if="form.validType === 'RELATIVE'" style="margin-top: 8px; width: 100%">
            <el-input-number
              v-model="form.validDays"
              :min="1"
              :max="3650"
              :disabled="ruleLocked"
              controls-position="right"
              style="width: 180px"
            />
            <span class="unit-text">天内有效</span>
          </div>
          <el-date-picker
            v-else
            v-model="form.validRange"
            type="datetimerange"
            range-separator="至"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            value-format="YYYY-MM-DDTHH:mm:ss+08:00"
            :disabled="ruleLocked"
            style="width: 100%; margin-top: 8px"
          />
        </el-form-item>

        <div class="two-col">
          <el-form-item label="发放总量（张）" required>
            <el-input-number
              v-model="form.totalQty"
              :min="minTotalQty"
              :step="100"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>

          <el-form-item label="每人限领（张）" required>
            <el-input-number
              v-model="form.perCustomerLimit"
              :min="1"
              :step="1"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
        </div>
      </el-form>

      <template #footer>
        <el-button @click="drawerVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" data-testid="submit-coupon-btn" @click="submitForm">
          {{ isEditMode ? '保存修改' : '发布优惠券' }}
        </el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.coupon-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.page-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.page-hint {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.list-card {
  border-radius: 10px;
}

.card-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
}

.filter-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.coupon-name {
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.coupon-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.benefit-text {
  font-weight: 600;
  color: var(--el-color-primary);
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.unit-text {
  margin-left: 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
