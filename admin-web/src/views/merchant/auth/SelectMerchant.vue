<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { clearPendingLogin, getPendingLogin, safeMerchantRedirect } from '@/api/loginTicket'
import { merchantAuthApi, ROLE_LABELS, type MerchantOption } from '@/api/merchantAuth'
import { useMerchantContext } from '@/stores/merchantContext'
import AuthShell from './AuthShell.vue'

const route = useRoute()
const router = useRouter()
const store = useMerchantContext()
const pending = getPendingLogin()
const choosing = ref('')
const error = ref('')

if (!pending) {
  void router.replace({ name: 'merchant-login' })
}

async function choose(option: MerchantOption) {
  if (!pending || !option.selectable || choosing.value) {
    return
  }
  choosing.value = option.merchantId
  error.value = ''
  try {
    const session = await merchantAuthApi.selectMerchant(pending.ticket, option.merchantId)
    clearPendingLogin()
    store.startSession(session)
    const redirect = safeMerchantRedirect(route.query.redirect)
    await router.replace(session.passwordSet ? redirect : { name: 'merchant-set-password', query: { redirect } })
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '进入失败，请稍后再试'
    if (e instanceof ApiError && e.code === 121005) {
      // 凭证过期：回登录页重新登录
      clearPendingLogin()
      setTimeout(() => void router.replace({ name: 'merchant-login' }), 1200)
    }
  } finally {
    choosing.value = ''
  }
}

function back() {
  clearPendingLogin()
  void router.replace({ name: 'merchant-login' })
}
</script>

<template>
  <AuthShell title="选择要进入的商户" subtitle="你的手机号是以下商户的员工，选择一个进入；进入后可在顶部随时切换。">
    <ul v-if="pending" class="list">
      <li v-for="option in pending.merchants" :key="option.merchantId">
        <button
          type="button"
          class="item"
          :class="{ disabled: !option.selectable }"
          :disabled="!option.selectable || !!choosing"
          @click="choose(option)"
        >
          <span class="avatar">{{ option.name.slice(0, 1) }}</span>
          <span class="info">
            <span class="name">{{ option.name }}</span>
            <span class="meta">
              {{ ROLE_LABELS[option.role] }} · 店铺编码 {{ option.shopCode }}
              <el-tag v-if="option.planExpired && option.selectable" size="small" type="warning" effect="plain">套餐已到期</el-tag>
            </span>
            <span v-if="option.reason" class="reason">{{ option.reason }}</span>
          </span>
          <span class="go">{{ choosing === option.merchantId ? '进入中…' : option.selectable ? '进入' : '不可进入' }}</span>
        </button>
      </li>
    </ul>
    <el-alert v-if="error" class="error" type="error" :title="error" :closable="false" show-icon />
    <el-button text @click="back">返回登录</el-button>
  </AuthShell>
</template>

<style scoped>
.list {
  list-style: none;
  margin: 0 0 12px;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 16px;
  border: 1px solid #ebedf0;
  border-radius: 8px;
  background: #fff;
  text-align: left;
  cursor: pointer;
}
.item:hover:not(.disabled) {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.item.disabled {
  cursor: not-allowed;
  background: #f7f8fa;
}
.avatar {
  width: 40px;
  height: 40px;
  flex: none;
  border-radius: 8px;
  background: var(--el-color-primary);
  color: #fff;
  font-weight: 600;
  display: grid;
  place-items: center;
}
.item.disabled .avatar {
  background: #c8c9cc;
}
.info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.name {
  font-size: 15px;
  font-weight: 600;
  color: #323233;
}
.meta {
  font-size: 12px;
  color: #969799;
  display: flex;
  align-items: center;
  gap: 6px;
}
.reason {
  font-size: 12px;
  color: #ee0a24;
}
.go {
  font-size: 13px;
  color: var(--el-color-primary);
}
.item.disabled .go {
  color: #c8c9cc;
}
.error {
  margin-bottom: 12px;
}
</style>
