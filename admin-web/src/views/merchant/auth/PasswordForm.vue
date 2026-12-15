<script setup lang="ts">
import type { FormInstance, FormRules } from 'element-plus'
import { reactive, ref } from 'vue'
import { ApiError } from '@/api'
import { merchantAuthApi } from '@/api/merchantAuth'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'

// 设置 / 修改密码表单。needOld = false 用于首次设置（账号还没有密码）
const props = defineProps<{ needOld: boolean; submitText: string }>()
const emit = defineEmits<{ done: [] }>()
const store = useMerchantContextStore()

export interface PasswordFields {
  oldPassword: string
  newPassword: string
  confirm: string
}

const STRONG = /^(?=.*[A-Za-z])(?=.*\d)[\x21-\x7E]{8,32}$/
const formRef = ref<FormInstance>()
const form = reactive<PasswordFields>({ oldPassword: '', newPassword: '', confirm: '' })
const rules: FormRules<PasswordFields> = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { pattern: STRONG, message: '密码为 8–32 位，需同时包含字母和数字', trigger: 'blur' },
  ],
  confirm: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_rule, value: string, callback: (error?: Error) => void) =>
        value === form.newPassword ? callback() : callback(new Error('两次输入的密码不一致')),
      trigger: 'blur',
    },
  ],
}
const submitting = ref(false)
const error = ref('')

async function submit() {
  if (!(await formRef.value?.validate().catch(() => false))) {
    return
  }
  submitting.value = true
  error.value = ''
  try {
    const session = await merchantAuthApi.changePassword(form.newPassword, props.needOld ? form.oldPassword : null)
    // 改密码后其他登录全部失效，当前会话换成新 token
    store.startSession(session)
    await store.load()
    formRef.value?.resetFields()
    emit('done')
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '保存失败，请稍后再试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="submit">
    <el-form-item v-if="needOld" label="原密码" prop="oldPassword">
      <el-input v-model="form.oldPassword" type="password" show-password maxlength="64" autocomplete="current-password" />
    </el-form-item>
    <el-form-item label="新密码" prop="newPassword">
      <el-input v-model="form.newPassword" type="password" show-password maxlength="32" autocomplete="new-password" placeholder="8–32 位，同时包含字母和数字" />
    </el-form-item>
    <el-form-item label="确认新密码" prop="confirm">
      <el-input v-model="form.confirm" type="password" show-password maxlength="32" autocomplete="new-password" />
    </el-form-item>
    <el-alert v-if="error" class="error" type="error" :title="error" :closable="false" show-icon />
    <el-button type="primary" native-type="submit" :loading="submitting">{{ submitText }}</el-button>
  </el-form>
</template>

<style scoped>
.error {
  margin-bottom: 16px;
}
</style>
