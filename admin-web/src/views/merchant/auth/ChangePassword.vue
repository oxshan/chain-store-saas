<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import PasswordForm from './PasswordForm.vue'

const store = useMerchantContextStore()

function done() {
  ElMessage.success('密码已修改，其他设备上的登录已失效')
}
</script>

<template>
  <el-card shadow="never" class="card">
    <template #header>修改密码</template>
    <p class="tip">账号 {{ store.context?.staff.phone }}。修改后该账号在所有商户、所有设备上的登录都会失效，当前页面保持登录。</p>
    <div class="form">
      <PasswordForm :need-old="store.context?.passwordSet ?? true" submit-text="保存新密码" @done="done" />
    </div>
  </el-card>
</template>

<style scoped>
.card {
  max-width: 640px;
}
.tip {
  margin: 0 0 16px;
  color: var(--el-text-color-regular);
  font-size: 13px;
}
.form {
  max-width: 360px;
}
</style>
