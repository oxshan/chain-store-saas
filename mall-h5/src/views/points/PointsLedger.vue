<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { memberApi } from '@/api/member'
import type { MallMemberRsp, MallPointsLedgerRsp } from '@/types/member'
import { formatChange, formatPoints, formatTime, ledgerTitle } from '@/utils/points'

// 积分明细（原型 08 个人中心的积分入口）：余额卡 + 按时间倒序的无限滚动明细。积分只在本店铺（商户）通用。
const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const api = computed(() => memberApi(props.shopCode))

const member = ref<MallMemberRsp | null>(null)
const memberLoaded = ref(false)
const entries = ref<MallPointsLedgerRsp[]>([])
const cursor = ref<string | null>(null)
const loading = ref(false)
const finished = ref(false)
const failed = ref(false)

onMounted(async () => {
  try {
    member.value = await api.value.member()
  } finally {
    memberLoaded.value = true
  }
})

async function loadMore() {
  try {
    const page = await api.value.ledger(cursor.value)
    entries.value.push(...page.list)
    cursor.value = page.nextCursor
    finished.value = !page.hasMore
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function back() {
  void router.replace({ name: 'profile', params: { shopCode: props.shopCode } })
}
</script>

<template>
  <div class="page">
    <van-nav-bar title="积分明细" left-arrow fixed placeholder @click-left="back" />

    <section class="balance" data-name="Points Balance">
      <div class="balance-label">当前可用积分</div>
      <div class="balance-num">{{ member ? formatPoints(member.pointsBalance) : memberLoaded ? 0 : '--' }}</div>
      <div class="balance-tip">
        {{ member ? '下单时可抵扣现金，仅限本店使用' : memberLoaded ? '在本店登录或下单后自动成为会员' : '' }}
      </div>
    </section>

    <van-list
      v-model:loading="loading"
      v-model:error="failed"
      :finished="finished"
      finished-text="没有更多了"
      error-text="加载失败，点击重试"
      class="list"
      @load="loadMore"
    >
      <div v-for="entry in entries" :key="entry.id" class="row" data-name="Points Row">
        <div class="row-main">
          <div class="row-title">{{ ledgerTitle(entry) }}</div>
          <div class="row-time">{{ formatTime(entry.createdAt) }}</div>
        </div>
        <div class="row-side">
          <div class="row-change" :class="entry.changePoints > 0 ? 'plus' : 'minus'">{{ formatChange(entry.changePoints) }}</div>
          <div class="row-after">余额 {{ formatPoints(entry.balanceAfter) }}</div>
        </div>
      </div>
      <van-empty v-if="finished && entries.length === 0" image="search" description="还没有积分记录" />
    </van-list>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
}
.balance {
  margin: 12px;
  padding: 20px 16px;
  border-radius: 12px;
  color: var(--on-brand);
  background: var(--brand-header-gradient);
}
.balance-label {
  font-size: 13px;
  opacity: 0.9;
}
.balance-num {
  margin: 6px 0 4px;
  font-size: 32px;
  font-weight: 700;
}
.balance-tip {
  font-size: 12px;
  opacity: 0.85;
  min-height: 16px;
}
.list {
  margin: 0 12px 16px;
  border-radius: 12px;
  overflow: hidden;
  background: var(--card);
}
.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 16px;
  border-bottom: 1px solid var(--line);
}
.row:last-of-type {
  border-bottom: 0;
}
.row-main {
  min-width: 0;
}
.row-title {
  font-size: 14px;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.row-time {
  margin-top: 4px;
  font-size: 12px;
  color: var(--sub);
}
.row-side {
  flex: none;
  text-align: right;
}
.row-change {
  font-size: 16px;
  font-weight: 700;
}
.row-change.plus {
  color: var(--brand);
}
.row-change.minus {
  color: var(--text);
}
.row-after {
  margin-top: 4px;
  font-size: 11px;
  color: var(--sub);
}
</style>
