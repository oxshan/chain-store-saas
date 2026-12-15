<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { ApiError, type ValidationErrors } from '@/api'
import { memberApi } from '@/api/member'
import type { MemberRsp, PointsLedgerRsp } from '@/types/member'
import { getToken } from '@/api/session'
import { formatDate, formatDateTime } from '@/utils/format'
import {
  BIZ_TYPE_LABEL,
  canAdjustPoints,
  formatPointsChange,
  formatYuan,
  phoneFilterError,
  rolesFromToken,
  validateAdjust,
  type AdjustForm,
} from './member'

// 会员列表与详情（原型「商户后台 · 核心流程」12；店长只读态见 15）
const canAdjust = computed(() => canAdjustPoints(rolesFromToken(getToken('merchant'))))

// ---------- 列表 ----------
const filters = reactive({ phone: '', joined: null as [string, string] | null })
const phoneError = ref('')
const page = reactive({ pageNo: 1, pageSize: 20 })
const members = ref<MemberRsp[]>([])
const total = ref(0)
const listLoading = ref(false)

async function loadList() {
  phoneError.value = phoneFilterError(filters.phone)
  if (phoneError.value) {
    return
  }
  listLoading.value = true
  try {
    const result = await memberApi.list({
      pageNo: page.pageNo,
      pageSize: page.pageSize,
      phone: filters.phone.trim() || undefined,
      joinedFrom: filters.joined?.[0],
      joinedTo: filters.joined?.[1],
    })
    members.value = result.list
    total.value = result.total
  } finally {
    listLoading.value = false
  }
}

function search() {
  page.pageNo = 1
  void loadList()
}

function changePage(pageNo: number) {
  page.pageNo = pageNo
  void loadList()
}

// ---------- 详情与流水 ----------
const current = ref<MemberRsp | null>(null)
const ledger = ref<PointsLedgerRsp[]>([])
const ledgerTotal = ref(0)
const ledgerPage = ref(1)
const ledgerLoading = ref(false)
const LEDGER_PAGE_SIZE = 10

async function select(member: MemberRsp, openAdjust = false) {
  current.value = member
  ledgerPage.value = 1
  await Promise.all([refreshCurrent(), loadLedger()])
  if (openAdjust) {
    openAdjustDialog()
  }
}

async function refreshCurrent() {
  if (!current.value) {
    return
  }
  const fresh = await memberApi.get(current.value.id)
  current.value = fresh
  const index = members.value.findIndex((m) => m.id === fresh.id)
  if (index >= 0) {
    members.value[index] = fresh
  }
}

async function loadLedger() {
  if (!current.value) {
    return
  }
  ledgerLoading.value = true
  try {
    const result = await memberApi.ledger(current.value.id, ledgerPage.value, LEDGER_PAGE_SIZE)
    ledger.value = result.list
    ledgerTotal.value = result.total
  } finally {
    ledgerLoading.value = false
  }
}

function changeLedgerPage(pageNo: number) {
  ledgerPage.value = pageNo
  void loadLedger()
}

// ---------- 手动调整 ----------
const adjustVisible = ref(false)
const adjusting = ref(false)
const adjustError = ref('')
const adjustForm = reactive<AdjustForm>({ direction: 'INCREASE', points: null, remark: '' })
/** 同一次调整（含失败后重试）复用同一个幂等 key；打开弹窗时换新的 */
let adjustKey = ''

function openAdjustDialog() {
  adjustForm.direction = 'INCREASE'
  adjustForm.points = null
  adjustForm.remark = ''
  adjustError.value = ''
  adjustKey = crypto.randomUUID()
  adjustVisible.value = true
}

async function submitAdjust() {
  if (!current.value) {
    return
  }
  const checked = validateAdjust(adjustForm, current.value.pointsBalance)
  if ('error' in checked) {
    adjustError.value = checked.error
    return
  }
  adjustError.value = ''
  adjusting.value = true
  try {
    const entry = await memberApi.adjust(current.value.id, { points: checked.points, remark: adjustForm.remark.trim() }, adjustKey)
    adjustVisible.value = false
    ElMessage.success(`已调整，当前余额 ${entry.balanceAfter.toLocaleString('en-US')} 积分`)
    ledgerPage.value = 1
    await Promise.all([refreshCurrent(), loadLedger()])
  } catch (e) {
    if (e instanceof ApiError) {
      const errors = (e.data as ValidationErrors | null)?.errors
      adjustError.value = errors?.length ? errors.map((x) => x.message).join('；') : e.message
      // 业务失败（余额不足等）不会生效，下次提交换一个 key
      adjustKey = crypto.randomUUID()
    } else {
      throw e
    }
  } finally {
    adjusting.value = false
  }
}

onMounted(loadList)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <h2>会员列表</h2>
      <span class="hint">会员按商户隔离、跨门店通用</span>
    </div>
    <div class="layout">
      <el-card class="list-card" shadow="never">
        <el-form class="filters" inline @submit.prevent="search">
          <el-form-item :error="phoneError">
            <el-input v-model="filters.phone" placeholder="手机号 / 后四位" clearable style="width: 180px" @clear="search" />
          </el-form-item>
          <el-form-item>
            <el-date-picker
              v-model="filters.joined"
              type="daterange"
              value-format="YYYY-MM-DD"
              start-placeholder="入会开始日期"
              end-placeholder="结束日期"
              style="width: 260px"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" native-type="submit">查询</el-button>
          </el-form-item>
        </el-form>

        <el-table v-loading="listLoading" :data="members" row-key="id" highlight-current-row empty-text="暂无会员" @row-click="(row: MemberRsp) => select(row)">
          <el-table-column label="会员信息" min-width="150">
            <template #default="{ row }">
              <div class="name">{{ row.nickname || '未设置昵称' }}</div>
              <div class="sub">{{ row.phone || '—' }}</div>
            </template>
          </el-table-column>
          <el-table-column label="当前积分" width="100" align="right">
            <template #default="{ row }">
              <span class="points">{{ row.pointsBalance.toLocaleString('en-US') }}</span>
            </template>
          </el-table-column>
          <el-table-column label="累计消费" width="120" align="right">
            <template #default="{ row }">{{ formatYuan(row.totalPaidAmount) }}</template>
          </el-table-column>
          <el-table-column prop="orderCount" label="订单数" width="80" align="right" />
          <el-table-column label="入会时间" width="110">
            <template #default="{ row }">{{ formatDate(row.joinedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="130">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="select(row)">详情</el-button>
              <el-button v-if="canAdjust" link type="primary" @click.stop="select(row, true)">调积分</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-if="total > page.pageSize"
          class="pager"
          layout="total, prev, pager, next"
          :total="total"
          :page-size="page.pageSize"
          :current-page="page.pageNo"
          @current-change="changePage"
        />
      </el-card>

      <el-card v-if="current" class="detail-card" shadow="never">
        <div class="detail-head">
          <div>
            <span class="detail-name">{{ current.nickname || '未设置昵称' }}</span>
            <span class="sub">{{ current.phone }}</span>
          </div>
          <el-tag v-if="!canAdjust" type="info" size="small">只读</el-tag>
        </div>
        <div class="stats">
          <div class="stat">
            <div class="stat-value primary">{{ current.pointsBalance.toLocaleString('en-US') }}</div>
            <div class="stat-label">当前可用积分</div>
          </div>
          <div class="stat">
            <div class="stat-value">{{ formatYuan(current.totalPaidAmount) }}</div>
            <div class="stat-label">累计消费</div>
          </div>
          <div class="stat">
            <div class="stat-value">{{ current.orderCount }}</div>
            <div class="stat-label">订单数</div>
          </div>
        </div>
        <div class="meta">
          入会 {{ formatDateTime(current.joinedAt) }} · 最近下单 {{ formatDateTime(current.lastOrderAt) }}
        </div>
        <el-button v-if="canAdjust" type="primary" plain class="adjust-btn" @click="openAdjustDialog">手动调整积分</el-button>
        <el-alert v-else type="info" :closable="false" show-icon title="店长对会员只读，调整积分请联系老板或总部管理员" />

        <div class="section-title">积分流水</div>
        <el-table v-loading="ledgerLoading" :data="ledger" row-key="id" size="small" empty-text="暂无积分流水">
          <el-table-column label="时间" width="96">
            <template #default="{ row }">
              <span :title="formatDateTime(row.createdAt)">{{ formatDateTime(row.createdAt).slice(5) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="变动" width="70" align="right">
            <template #default="{ row }">
              <span :class="row.changePoints > 0 ? 'plus' : row.changePoints < 0 ? 'minus' : ''">{{ formatPointsChange(row.changePoints) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="余额" width="64" align="right">
            <template #default="{ row }">{{ row.balanceAfter.toLocaleString('en-US') }}</template>
          </el-table-column>
          <el-table-column label="说明" min-width="140">
            <template #default="{ row }">
              <div>{{ BIZ_TYPE_LABEL[row.bizType as PointsLedgerRsp['bizType']] }}</div>
              <div class="sub wrap">{{ row.remark || row.bizNo }}</div>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-if="ledgerTotal > LEDGER_PAGE_SIZE"
          class="pager"
          small
          layout="prev, pager, next"
          :total="ledgerTotal"
          :page-size="LEDGER_PAGE_SIZE"
          :current-page="ledgerPage"
          @current-change="changeLedgerPage"
        />
      </el-card>
      <el-card v-else class="detail-card empty" shadow="never">
        <el-empty description="选择一位会员查看详情与积分流水" />
      </el-card>
    </div>

    <el-dialog v-model="adjustVisible" title="手动调整积分" width="440px" :close-on-click-modal="false">
      <el-form label-width="72px" @submit.prevent="submitAdjust">
        <el-form-item label="会员">
          <span>{{ current?.nickname || '未设置昵称' }}（当前 {{ current?.pointsBalance.toLocaleString('en-US') }} 积分）</span>
        </el-form-item>
        <el-form-item label="方式">
          <el-radio-group v-model="adjustForm.direction">
            <el-radio-button value="INCREASE">增加</el-radio-button>
            <el-radio-button value="DECREASE">扣减</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="积分">
          <el-input-number v-model="adjustForm.points" :min="1" :max="1000000" :precision="0" controls-position="right" placeholder="积分数" />
        </el-form-item>
        <el-form-item label="原因">
          <el-input v-model="adjustForm.remark" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="必填，记入审计日志，例如：老客生日月关怀赠送" />
        </el-form-item>
        <el-alert v-if="adjustError" type="error" :closable="false" :title="adjustError" class="adjust-error" />
      </el-form>
      <template #footer>
        <el-button @click="adjustVisible = false">取消</el-button>
        <el-button type="primary" :loading="adjusting" @click="submitAdjust">确认调整</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 16px;
}
.page-head h2 {
  margin: 0;
  font-size: 18px;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.layout {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}
.list-card {
  flex: 1;
  min-width: 0;
}
.detail-card {
  width: 420px;
  flex: none;
}
.detail-card.empty {
  min-height: 320px;
}
.filters :deep(.el-form-item) {
  margin-right: 12px;
}
.name {
  font-weight: 500;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-left: 0;
}
.wrap {
  white-space: normal;
  word-break: break-all;
}
.points {
  color: var(--el-color-primary);
  font-weight: 600;
}
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}
.detail-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}
.detail-name {
  font-size: 16px;
  font-weight: 600;
  margin-right: 8px;
}
.stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}
.stat {
  background: var(--el-fill-color-light);
  border-radius: 6px;
  padding: 12px 8px;
  text-align: center;
}
.stat-value {
  font-size: 20px;
  font-weight: 600;
}
.stat-value.primary {
  color: var(--el-color-primary);
}
.stat-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 4px;
}
.meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin: 12px 0;
}
.adjust-btn {
  width: 100%;
}
.section-title {
  font-weight: 600;
  margin: 20px 0 8px;
}
.plus {
  color: var(--el-color-primary);
  font-weight: 600;
}
.minus {
  color: var(--el-color-danger);
  font-weight: 600;
}
.adjust-error {
  margin-top: 4px;
}
</style>
