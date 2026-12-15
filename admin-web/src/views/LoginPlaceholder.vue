<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { setToken, type Portal } from '@/api/session'

// 占位登录页：登录接口在 F1（平台）/ F2（商户）实现。在那之前可以粘贴后端 dev profile 启动日志里打印的测试 token。
const props = defineProps<{ portal: Portal; title: string }>()
const route = useRoute()
const router = useRouter()
const token = ref('')

function enter() {
  const value = token.value.trim()
  if (!value) {
    return
  }
  setToken(props.portal, value)
  const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  // 只接受站内路径，避免被带参数的链接跳到别的站点
  void router.replace(redirect.startsWith('/') && !redirect.startsWith('//') ? redirect : `/${props.portal}`)
}
</script>

<template>
  <div class="login">
    <el-card class="card" shadow="never">
      <template #header>{{ title }} · 登录（占位）</template>
      <el-form label-position="top" @submit.prevent="enter">
        <el-form-item label="测试 token">
          <el-input v-model="token" type="textarea" :rows="4" placeholder="粘贴后端 dev profile 启动日志里的 token" />
        </el-form-item>
        <el-button type="primary" native-type="submit" :disabled="!token.trim()">进入</el-button>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.login {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-fill-color-light);
}
.card {
  width: 420px;
}
</style>
