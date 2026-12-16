<script setup lang="ts">
import { showConfirmDialog, showToast } from 'vant'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { staffGetMeContext, staffLogout } from '@/api/staffAuth'
import { listPickupRecords } from '@/api/staffPickup'
import {
  clearStaffToken,
  getCachedStaffContext,
  setCachedStaffContext,
} from '@/api/staffSession'
import type { MeContext, PickupRecord } from '@/types/staff'
import {
  extractPickupCodeFromScan,
  formatPickupCode,
  formatTimeOnly,
  formatTodayShanghai,
  normalizePickupCode,
  staffRoleLabel,
} from '@/utils/orderDisplay'

const props = defineProps<{ shopCode: string }>()

const router = useRouter()

const context = ref<MeContext | null>(getCachedStaffContext())
const codeInput = ref('')
const scanMode = ref(false)
const scanPayload = ref('')
const todayTotal = ref(0)
const recentRecords = ref<PickupRecord[]>([])
const loading = ref(true)

let activeController: AbortController | null = null
let unmounted = false

const storeHeadline = computed(() => {
  const ctx = context.value
  if (!ctx) return '核销工作台'
  if (ctx.stores.length === 1) return ctx.stores[0].name
  if (ctx.allLocations) return `${ctx.merchant.name} · 全部门店`
  if (ctx.stores.length > 1) return `${ctx.stores[0].name} 等 ${ctx.stores.length} 店`
  return ctx.merchant.name
})

const staffSubtitle = computed(() => {
  const ctx = context.value
  if (!ctx) return '加载员工信息...'
  return `${ctx.merchant.name} · ${staffRoleLabel(ctx.staff.role)}-${ctx.staff.name}`
})

const normalizedCode = computed(() => normalizePickupCode(codeInput.value))
const canQuery = computed(() => normalizedCode.value.length === 12)

function abortActive() {
  if (activeController) {
    activeController.abort()
    activeController = null
  }
}

async function loadHome() {
  abortActive()
  loading.value = true
  const controller = new AbortController()
  activeController = controller
  const today = formatTodayShanghai()

  try {
    const [ctx, recordsPage] = await Promise.all([
      staffGetMeContext(controller.signal),
      listPickupRecords({ from: today, to: today, pageNo: 1, pageSize: 3 }, controller.signal),
    ])
    if (unmounted || controller.signal.aborted) return
    context.value = ctx
    setCachedStaffContext(ctx)
    todayTotal.value = recordsPage.total
    recentRecords.value = recordsPage.list
  } catch {
    // 401 已由 staffHttp 跳转；其他错误保持界面可用
  } finally {
    if (!unmounted && activeController === controller) {
      loading.value = false
    }
  }
}

function handleCodeInput(event: Event) {
  const target = event.target as HTMLInputElement
  const digits = normalizePickupCode(target.value)
  codeInput.value = formatPickupCode(digits)
}

function submitManualCode() {
  const code = normalizedCode.value
  if (code.length !== 12) {
    showToast('请输入完整的 12 位数字核销码')
    return
  }
  void router.push({
    name: 'staff-verify',
    params: { shopCode: props.shopCode, code },
  })
}

function submitScanPayload() {
  const extracted = extractPickupCodeFromScan(scanPayload.value)
  if (!extracted) {
    showToast('未能识别到 12 位核销码，请重新扫码或手工输入')
    return
  }
  scanMode.value = false
  scanPayload.value = ''
  void router.push({
    name: 'staff-verify',
    params: { shopCode: props.shopCode, code: extracted },
  })
}

function goRecords() {
  void router.push({ name: 'staff-records', params: { shopCode: props.shopCode } })
}

async function handleLogout() {
  try {
    await showConfirmDialog({
      title: '退出登录',
      message: '确定退出当前店员核销账号吗？',
    })
  } catch {
    return
  }
  try {
    await staffLogout()
  } catch {
    // 忽略登出接口异常，始终清理本地店员 token
  }
  clearStaffToken()
  void router.replace({ name: 'staff-login', params: { shopCode: props.shopCode } })
}

watch(
  () => props.shopCode,
  () => {
    void loadHome()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  unmounted = true
  abortActive()
})
</script>

<template>
  <div class="staff-home-page">
    <header class="top-header">
      <div class="header-left">
        <h1 class="store-title">{{ storeHeadline }}</h1>
        <p class="staff-sub">{{ staffSubtitle }}</p>
      </div>
      <button type="button" class="logout-pill" @click="handleLogout">退出登录</button>
    </header>

    <main class="main">
      <!-- 扫码 / 手工输码核销卡 -->
      <section class="card">
        <button
          type="button"
          class="scan-hero-btn"
          data-testid="toggle-scan-btn"
          @click="scanMode = !scanMode"
        >
          <van-icon name="scan" size="30" color="var(--on-brand)" />
          <span>{{ scanMode ? '收起扫码识别框' : '扫码核销' }}</span>
        </button>

        <div v-if="scanMode" class="scan-box" data-testid="scan-input-panel">
          <div class="scan-tip">将扫码枪内容或顾客二维码载荷粘贴到下方立即识别</div>
          <div class="manual-row">
            <input
              v-model="scanPayload"
              type="text"
              placeholder="例如 PICKUP:849261053318"
              class="code-input"
              data-testid="scan-payload-input"
              @keydown.enter.prevent="submitScanPayload"
            />
            <van-button type="primary" class="query-btn" @click="submitScanPayload">识别</van-button>
          </div>
        </div>

        <div class="manual-block">
          <div class="manual-label">或手动输入 12 位核销码</div>
          <form class="manual-row" @submit.prevent="submitManualCode">
            <input
              :value="codeInput"
              type="text"
              inputmode="numeric"
              maxlength="14"
              placeholder="请输入 12 位核销码"
              class="code-input"
              data-testid="manual-code-input"
              @input="handleCodeInput"
            />
            <button
              type="submit"
              class="dark-query-btn"
              :disabled="!canQuery"
              data-testid="manual-query-btn"
            >
              查询
            </button>
          </form>
        </div>
      </section>

      <!-- 今日已核销汇总与最近记录 -->
      <section class="card">
        <div class="today-head">
          <div>
            <div class="today-label">今日已核销（本店）</div>
            <div class="today-count">
              <strong data-testid="today-count">{{ todayTotal }}</strong>
              <span>单</span>
            </div>
          </div>
          <button type="button" class="all-records-link" @click="goRecords">
            全部记录 <van-icon name="arrow" size="12" />
          </button>
        </div>

        <div class="divider" />

        <div class="recent-title">最近核销记录</div>

        <div v-if="loading" class="recent-loading">
          <van-loading size="20">加载中...</van-loading>
        </div>

        <div v-else-if="recentRecords.length === 0" class="recent-empty">
          今日暂无核销记录
        </div>

        <div v-else class="recent-list">
          <div v-for="rec in recentRecords" :key="rec.pickupCodeId" class="recent-item">
            <div class="recent-left">
              <div class="recent-summary">{{ rec.itemSummary || `订单 ${rec.shopOrderNo}` }}</div>
              <div class="recent-meta">
                码 {{ formatPickupCode(rec.code) }} · {{ formatTimeOnly(rec.verifiedAt) }}
              </div>
            </div>
            <span class="verified-tag">已核销</span>
          </div>
        </div>
      </section>
    </main>
  </div>
</template>

<style scoped>
.staff-home-page {
  min-height: 100vh;
  background: var(--bg);
  color: var(--text);
}

.top-header {
  background: var(--brand-header-gradient);
  color: var(--on-brand);
  padding: 24px 16px 46px;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.header-left {
  min-width: 0;
}

.store-title {
  margin: 0;
  font-size: 20px;
  font-weight: 800;
}

.staff-sub {
  margin: 4px 0 0;
  font-size: 12px;
  opacity: 0.92;
}

.logout-pill {
  flex-shrink: 0;
  border: 1px solid rgba(255, 255, 255, 0.35);
  background: rgba(255, 255, 255, 0.16);
  color: var(--on-brand);
  border-radius: 16px;
  padding: 5px 12px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.main {
  margin-top: -28px;
  padding: 0 14px 28px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card {
  background: var(--card);
  border-radius: 14px;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.scan-hero-btn {
  width: 100%;
  height: 104px;
  border: 0;
  border-radius: 14px;
  background: var(--brand-gradient);
  color: var(--on-brand);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 17px;
  font-weight: 700;
  box-shadow: 0 8px 18px var(--brand-shadow);
  cursor: pointer;
}

.scan-box {
  padding: 10px;
  border-radius: 10px;
  background: var(--brand-soft);
  border: 1px dashed var(--brand-border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.scan-tip {
  font-size: 12px;
  color: var(--brand);
}

.manual-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.manual-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--text2);
}

.manual-row {
  display: flex;
  gap: 8px;
}

.code-input {
  flex: 1;
  min-width: 0;
  height: 44px;
  padding: 0 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--fill);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.5px;
  color: var(--text);
  outline: none;
}

.code-input:focus {
  border-color: var(--brand);
  background: var(--card);
}

.dark-query-btn {
  flex-shrink: 0;
  min-width: 74px;
  height: 44px;
  border: 0;
  border-radius: 10px;
  background: var(--text);
  color: var(--on-brand);
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
}

.dark-query-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.query-btn {
  flex-shrink: 0;
  height: 44px;
  border-radius: 10px;
}

.today-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.today-label {
  font-size: 12px;
  color: var(--sub);
}

.today-count {
  margin-top: 4px;
  display: flex;
  align-items: baseline;
  gap: 4px;
}

.today-count strong {
  font-size: 28px;
  font-weight: 800;
  color: var(--brand);
}

.today-count span {
  font-size: 13px;
  color: var(--text2);
}

.all-records-link {
  border: 0;
  background: transparent;
  color: var(--brand);
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  cursor: pointer;
}

.divider {
  height: 1px;
  background: var(--line);
}

.recent-title {
  font-size: 13px;
  font-weight: 700;
  color: var(--text2);
}

.recent-loading,
.recent-empty {
  padding: 16px 0;
  text-align: center;
  font-size: 13px;
  color: var(--sub);
}

.recent-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.recent-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.recent-left {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.recent-summary {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.recent-meta {
  font-size: 12px;
  color: var(--sub);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.verified-tag {
  flex-shrink: 0;
  font-size: 12px;
  font-weight: 600;
  color: var(--success);
}
</style>
