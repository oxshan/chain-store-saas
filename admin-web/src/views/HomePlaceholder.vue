<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { merchantApi } from '@/api/merchant'
import { planExpiredNotice } from '@/utils/format'
import { clearToken, type Portal } from '@/api/session'

const props = defineProps<{ portal: Portal; title: string }>()
const router = useRouter()

// 商户后台：套餐到期后仍可登录，顶部提示联系平台续期（issue #1）。F2 做正式的商户后台布局时把这条提示搬过去。
const planNotice = ref('')
onMounted(async () => {
  if (props.portal !== 'merchant') {
    return
  }
  const shop = await merchantApi.shopStatus().catch(() => null)
  planNotice.value = shop ? planExpiredNotice(shop) : ''
})

function logout() {
  clearToken(props.portal)
  void router.replace({ name: `${props.portal}-login` })
}
</script>

<template>
  <el-container class="page">
    <el-header class="header">
      <span class="brand">{{ title }}</span>
      <el-button text @click="logout">退出登录</el-button>
    </el-header>
    <el-alert v-if="planNotice" type="warning" :closable="false" show-icon :title="planNotice" />
    <el-main>
      <el-empty description="占位首页：业务页面随各功能分支加入">
        <p class="hint">请求层已就绪：<code>src/api</code>（401 跳登录、code≠0 提示 msg）</p>
      </el-empty>
    </el-main>
  </el-container>
</template>

<style scoped>
.page {
  min-height: 100vh;
}
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid var(--el-border-color-light);
}
.brand {
  font-size: 16px;
  font-weight: 600;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
