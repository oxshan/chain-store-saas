<script setup lang="ts">
import { useRouter } from 'vue-router'
import { clearToken, type Portal } from '@/api/session'

const props = defineProps<{ portal: Portal; title: string }>()
const router = useRouter()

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
