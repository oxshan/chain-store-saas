<script setup lang="ts">
import { computed, inject, watch } from 'vue'
import { routeLocationKey } from 'vue-router'
import { parseAfterSaleLocationQuery, parseAfterSaleStatusQuery, statusLabels, useAfterSales } from '@/composables/useAfterSales'
import { formatDateTime } from '@/utils/format'
import { formatYuan } from './order'
import AfterSaleApproveDialog from './AfterSaleApproveDialog.vue'
import AfterSaleConfirmReceiptDialog from './AfterSaleConfirmReceiptDialog.vue'
import AfterSaleDetail from './AfterSaleDetail.vue'

const route = inject(routeLocationKey, null)
const initialStatus = parseAfterSaleStatusQuery(route?.query.status)
const initialLocationId = parseAfterSaleLocationQuery(route?.query.locationId)

const {
  accessible, filters, status, pageNo, pageSize, rows, total, pending, countFailed, loading, error,
  selected, detail, detailError, select, load, search, reset,
  action, reason, validReason, confirming, submitting, submit, rejectError, notice, noticeFailed,
  canApprove, approveDialogOpen, returnAddress, trimmedReturnAddress,
  approveTouched, approveValidationError, approveSubmitting, approveError,
  openApproveDialog, closeApproveDialog, submitApprove,
  canConfirmReceipt, confirmReceiptDialogOpen, confirmReceiptSubmitting, confirmReceiptError,
  openConfirmReceiptDialog, closeConfirmReceiptDialog, submitConfirmReceipt,
} = useAfterSales({ initialStatus, initialLocationId })

watch(
  () => route?.query.status,
  (nextStatus) => {
    const parsed = parseAfterSaleStatusQuery(nextStatus)
    if (parsed !== status.value) {
      status.value = parsed
      void search()
    }
  },
)
const actionLabel = computed(() => action.value === 'REJECT' ? '拒绝申请' : '拒收退货')
function handleReturnAddressInput(value: string) {
  returnAddress.value = value
  approveTouched.value = true
}
</script>

<template>
  <h2>售后列表</h2>
  <el-alert v-if="notice" :title="notice" :type="noticeFailed ? 'warning' : 'success'" @close="notice = ''" />
  <el-alert v-if="!accessible" type="warning" title="暂无可查看售后的门店权限" :closable="false" />
  <div v-else class="columns">
    <el-card shadow="never">
      <form @submit.prevent="search">
        <el-input v-model="filters.afterSaleNo" maxlength="64" clearable placeholder="完整售后单号" aria-label="售后单号" />
        <el-input v-model="filters.orderNo" maxlength="64" clearable placeholder="完整订单号" aria-label="订单号" />
        <el-button type="primary" native-type="submit">查询</el-button>
        <el-button @click="reset">重置</el-button>
      </form>
      <el-tabs v-model="status" @tab-change="search">
        <el-tab-pane label="全部" name="" />
        <el-tab-pane
          v-for="(label, key) in statusLabels"
          :key="key"
          :name="key"
          :label="key === 'PENDING_REVIEW' ? `${label} (${pending ?? '—'})` : label"
        />
      </el-tabs>
      <el-alert v-if="countFailed && !error" title="待审核数量加载失败" type="warning" :closable="false">
        <el-button link type="primary" @click="load(pageNo)">重试</el-button>
      </el-alert>
      <el-alert v-if="error" type="error" :title="error" :closable="false">
        <el-button link type="primary" @click="load(pageNo)">重试</el-button>
      </el-alert>
      <el-table
        v-else
        v-loading="loading"
        :data="rows"
        row-key="id"
        highlight-current-row
        :current-row-key="selected"
        empty-text="暂无符合条件的售后单"
        @row-click="select($event.id)"
      >
        <el-table-column label="售后单号 / 订单号" min-width="190">
          <template #default="{ row }">
            <el-button link type="primary" @click.stop="select(row.id)">{{ row.afterSaleNo }}</el-button>
            <div>{{ row.orderNo }}</div>
            <small>{{ formatDateTime(row.createdAt) }}</small>
          </template>
        </el-table-column>
        <el-table-column label="售后类型 / 门店" min-width="130">
          <template #default="{ row }">
            <div>{{ row.type === 'REFUND_ONLY' ? '仅退款' : '退货退款' }}</div>
            <small>{{ row.locationName || '—' }}</small>
          </template>
        </el-table-column>
        <el-table-column label="退款金额" align="right" min-width="106">
          <template #default="{ row }">{{ formatYuan(row.refundAmount) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="112" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'PENDING_REVIEW' ? 'warning' : 'primary'">
              {{ statusLabels[row.status as keyof typeof statusLabels] }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-if="total"
        v-model:page-size="pageSize"
        :current-page="pageNo"
        :total="total"
        :page-sizes="[10, 20, 50]"
        :pager-count="5"
        layout="total, sizes, prev, pager, next"
        size="small"
        @current-change="load"
        @size-change="load(1)"
      />
    </el-card>
    <el-card v-if="selected" class="detail" shadow="never">
      <el-alert v-if="detailError" type="error" :title="detailError" :closable="false">
        <el-button link type="primary" @click="select(selected)">重试</el-button>
      </el-alert>
      <template v-else-if="detail">
        <AfterSaleDetail :detail="detail" />
        <section v-if="canApprove" class="approval">
          <div>
            <strong>审核同意退货</strong>
            <small>同意后状态变为「待顾客寄回」，需填写退货地址供顾客寄回商品。</small>
          </div>
          <el-button type="primary" @click="openApproveDialog">同意退货</el-button>
        </section>
        <section v-if="canConfirmReceipt" class="confirm-receipt">
          <div>
            <strong>确认收到退货并退款</strong>
            <small>验收顾客寄回商品无误后确认收货，系统将立即发起退款。</small>
          </div>
          <el-button type="primary" @click="openConfirmReceiptDialog">确认收货并退款</el-button>
        </section>
        <section v-if="action" class="rejection">
          <strong>{{ actionLabel }}</strong>
          <template v-if="confirming">
            <div>确认对售后单 {{ detail.summary.afterSaleNo }} 执行「{{ actionLabel }}」？本次售后将结束，不会退款。</div>
            <div class="reason">原因：{{ reason.trim() }}</div>
            <div>
              <el-button :disabled="submitting" @click="confirming = false">返回修改</el-button>
              <el-button type="danger" :loading="submitting" @click="submit">确认{{ actionLabel }}</el-button>
            </div>
          </template>
          <template v-else>
            <el-input
              v-model="reason"
              type="textarea"
              :rows="3"
              :aria-label="`${actionLabel}原因`"
              :placeholder="`请填写${actionLabel}原因（必填，最多 255 个字符）`"
            />
            <small v-if="reason && !validReason" role="alert">{{ reason.trim() ? '原因不能超过 255 个字符' : '请填写原因' }}</small>
            <el-alert v-if="rejectError" type="error" :title="rejectError" :closable="false" />
            <div><el-button type="danger" plain :disabled="!validReason" @click="confirming = true">{{ actionLabel }}</el-button></div>
          </template>
        </section>
      </template>
      <el-skeleton v-else animated />
    </el-card>
    <el-card v-else shadow="never">
      <el-empty description="选择售后单查看详情" :image-size="72" />
    </el-card>
  </div>
  <AfterSaleApproveDialog
    v-if="detail"
    v-model="approveDialogOpen"
    :after-sale-no="detail.summary.afterSaleNo"
    :return-address="returnAddress"
    :trimmed-length="trimmedReturnAddress.length"
    :validation-error="approveValidationError"
    :submitting="approveSubmitting"
    :submit-error="approveError"
    @update:return-address="handleReturnAddressInput"
    @blur="approveTouched = true"
    @close="closeApproveDialog"
    @submit="submitApprove"
  />
  <AfterSaleConfirmReceiptDialog
    v-if="detail"
    v-model="confirmReceiptDialogOpen"
    :detail="detail"
    :submitting="confirmReceiptSubmitting"
    :submit-error="confirmReceiptError"
    @close="closeConfirmReceiptDialog"
    @submit="submitConfirmReceipt"
  />
</template>

<style scoped>
h2 { margin: 0 0 16px; font-size: 18px; }
.columns {
  display: grid;
  grid-template-columns: minmax(0, 1.22fr) minmax(0, 1fr);
  align-items: start;
  gap: 16px;
  container-type: inline-size;
}
.el-card { min-width: 0; }
.detail { border-color: var(--el-color-primary-light-7); }
.approval,
.confirm-receipt {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 16px;
  padding: 12px;
  border-radius: var(--el-border-radius-base);
  background: var(--cs-banner-bg);
  border: 1px solid var(--cs-banner-border);
  font-size: 14px;
  line-height: 1.5;
}
.approval > div,
.confirm-receipt > div { display: grid; gap: 2px; }
.rejection { display: grid; gap: 10px; margin-top: 16px; font-size: 14px; line-height: 1.6; }
.rejection small { color: var(--el-color-danger); }
.reason { white-space: pre-wrap; overflow-wrap: anywhere; }
h2 + .el-alert { margin-bottom: 12px; }
form { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 10px; }
form .el-input { flex: 1 1 160px; }
form .el-button { margin: 0; }
small { color: var(--el-text-color-secondary); }
.el-table :deep(.el-table__row) { cursor: pointer; }
.el-pagination { margin-top: 16px; overflow: auto; }
@container (max-width: 1010px) {
  .el-card { grid-column: 1 / -1; }
}
</style>
