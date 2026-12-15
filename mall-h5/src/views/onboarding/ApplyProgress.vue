<script setup lang="ts">
import { showFailToast } from 'vant'
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { APPLICATION_NOT_FOUND, onboardingApi, type ApplicationProgress } from '@/api/onboarding'
import OnboardingTabs from './OnboardingTabs.vue'
import { isPhone, normalizePhone } from './validate'

const route = useRoute()
const router = useRouter()

const phone = ref(typeof route.query.phone === 'string' ? route.query.phone : '')
const loading = ref(false)
const progress = ref<ApplicationProgress>()
const notFound = ref(false)

const time = (iso: string | null) => (iso ? iso.slice(5, 16).replace('T', ' ') : '')
const mask = (value: string) => `${value.slice(0, 3)}****${value.slice(7)}`

async function query() {
  const value = normalizePhone(phone.value)
  if (!isPhone(value)) {
    showFailToast('请填写正确的手机号')
    return
  }
  phone.value = value
  loading.value = true
  notFound.value = false
  try {
    progress.value = await onboardingApi.progress(value)
  } catch (e) {
    progress.value = undefined
    if (e instanceof ApiError && e.code === APPLICATION_NOT_FOUND) {
      notFound.value = true
    } else {
      showFailToast(e instanceof ApiError ? e.message : '查询失败，请稍后再试')
    }
  } finally {
    loading.value = false
  }
}

function resubmit() {
  void router.push({ name: 'apply', query: { phone: phone.value, reason: progress.value?.rejectReason ?? '' } })
}

onMounted(() => {
  // 提交申请后跳过来时直接显示结果
  if (phone.value) {
    void query()
  }
})
</script>

<template>
  <div class="page">
    <van-nav-bar title="入驻进度查询" right-text="去申请" @click-right="router.push({ name: 'apply' })" />
    <OnboardingTabs active="progress" />

    <section class="card">
      <h2>查询审核进度</h2>
      <van-field
        v-model="phone"
        label="申请手机号"
        label-align="top"
        type="tel"
        maxlength="13"
        placeholder="申请时填写的联系手机号"
        @keyup.enter="query"
      />
      <div class="action">
        <van-button round block type="primary" :loading="loading" @click="query">查询进度</van-button>
      </div>
    </section>

    <section v-if="notFound" class="card result">
      <p class="empty">没有查到这个手机号的入驻申请。</p>
      <van-button round size="small" type="primary" plain :to="{ name: 'apply', query: { phone } }">去申请入驻</van-button>
    </section>

    <section v-else-if="progress" class="card result">
      <template v-if="progress.status === 'PENDING'">
        <div class="head">
          <span class="badge pending">审核中</span>
          <span class="when">提交于 {{ time(progress.submittedAt) }}</span>
        </div>
        <h3>{{ progress.shopName }}</h3>
        <p class="note pending">平台正在审核资质，请耐心等待；可随时回到本页查询结果。</p>
      </template>
      <template v-else-if="progress.status === 'APPROVED'">
        <div class="head">
          <span class="badge approved">已通过</span>
          <span class="when">通过于 {{ time(progress.reviewedAt) }}</span>
        </div>
        <h3>{{ progress.shopName }}</h3>
        <p v-if="progress.shopCode" class="meta">店铺入口 <b>/s/{{ progress.shopCode }}</b></p>
        <p class="note approved">店铺已开通，老板账号为 {{ mask(phone) }}，请前往 PC 端商户后台登录并配置门店。</p>
      </template>
      <template v-else>
        <div class="head">
          <span class="badge rejected">已驳回</span>
          <span class="when">驳回于 {{ time(progress.reviewedAt) }}</span>
        </div>
        <h3>{{ progress.shopName }}</h3>
        <p class="note rejected">驳回原因：{{ progress.rejectReason }}</p>
        <div class="resubmit">
          <van-button round size="small" type="primary" @click="resubmit">修改并重新提交</van-button>
        </div>
      </template>
    </section>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  padding-bottom: 24px;
  background: var(--bg, #f2f3f5);
  color: var(--text, #1f2329);
  /* 配色引用 mall-h5 的全局 token（F4 的 styles/tokens.css）；它合并前用后面的兜底值 */
  --van-button-primary-background: var(--brand, #e8432e);
  --van-button-primary-border-color: var(--brand, #e8432e);
  --van-nav-bar-text-color: var(--brand, #e8432e);
}
.card {
  margin: 0 12px 12px;
  padding: 14px 0 12px;
  border-radius: 12px;
  background: var(--card, #fff);
  overflow: hidden;
}
.card h2 {
  margin: 0 16px 6px;
  padding-left: 8px;
  border-left: 3px solid var(--brand, #e8432e);
  font-size: 15px;
  line-height: 1.2;
}
.action {
  padding: 12px 16px 0;
}
.result {
  padding: 14px 16px;
}
.empty {
  margin: 0 0 12px;
  color: var(--text2, #4e5969);
  font-size: 14px;
}
.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.badge {
  padding: 2px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
}
.when {
  color: var(--sub, #86909c);
  font-size: 12px;
}
h3 {
  margin: 10px 0 8px;
  font-size: 15px;
}
.meta {
  margin: 0 0 8px;
  color: var(--text2, #4e5969);
  font-size: 13px;
}
.note {
  margin: 0;
  padding: 10px 12px;
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.6;
}
.pending {
  background: #fff7e8;
  color: #b25e00;
}
.approved {
  background: var(--success-soft, #e8fff3);
  color: var(--success, #00a870);
}
.rejected {
  background: var(--danger-soft, #fdedea);
  color: var(--danger, #e8432e);
}
.resubmit {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
