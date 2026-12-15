<script setup lang="ts">
import type { FormInstance, FormRules } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { ApiError } from '@/api'
import { staffApi } from '@/api/merchantAuth'
import type { StaffItem, StaffRole } from '@/types/merchantAuth'
import { ROLE_LABELS } from '@/utils/staff'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'

// 添加员工 / 修改角色与门店。staff 为 null 时是添加
const props = defineProps<{ staff: StaffItem | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()
const store = useMerchantContextStore()

const isManager = computed(() => store.context?.staff.role === 'STORE_MANAGER')
/** 店长只能分配店员；老板、管理员可以分配管理员、店长、店员（老板账号只在入驻时创建） */
const roleOptions = computed<StaffRole[]>(() => (isManager.value ? ['CLERK'] : ['ADMIN', 'STORE_MANAGER', 'CLERK']))
const storeOptions = computed(() => store.context?.stores ?? [])

interface Fields {
  phone: string
  name: string
  role: StaffRole
  storeIds: string[]
}
const formRef = ref<FormInstance>()
const form = reactive<Fields>({ phone: '', name: '', role: 'CLERK', storeIds: [] })
const needsStores = computed(() => form.role === 'STORE_MANAGER' || form.role === 'CLERK')
const rules: FormRules<Fields> = {
  phone: [
    { required: true, message: '请输入手机号', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' },
  ],
  role: [{ required: true, message: '请选择角色', trigger: 'change' }],
  storeIds: [
    {
      validator: (_rule, value: string[], callback: (error?: Error) => void) =>
        !needsStores.value || value.length > 0 ? callback() : callback(new Error('店长、店员至少分配一个门店')),
      trigger: 'change',
    },
  ],
}
const saving = ref(false)
const error = ref('')

watch(visible, (open) => {
  if (!open) {
    return
  }
  error.value = ''
  form.phone = props.staff?.phone ?? ''
  form.name = props.staff?.name ?? ''
  form.role = props.staff?.role ?? roleOptions.value[roleOptions.value.length - 1]
  const defaultStore = store.currentStoreId ? [store.currentStoreId] : []
  form.storeIds = props.staff ? props.staff.stores.map((s) => s.id) : defaultStore
  formRef.value?.clearValidate()
})

async function save() {
  if (!(await formRef.value?.validate().catch(() => false))) {
    return
  }
  saving.value = true
  error.value = ''
  const storeIds = needsStores.value ? form.storeIds : []
  try {
    if (props.staff) {
      await staffApi.update(props.staff.id, form.role, storeIds)
    } else {
      await staffApi.create({ phone: form.phone, name: form.name.trim() || null, role: form.role, storeIds })
    }
    visible.value = false
    emit('saved')
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '保存失败，请稍后再试'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="staff ? '修改员工' : '添加员工'" width="520px" :close-on-click-modal="false">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="88px" @submit.prevent="save">
      <el-form-item label="手机号" prop="phone">
        <el-input v-model="form.phone" maxlength="11" :disabled="!!staff" placeholder="员工用这个手机号登录" />
      </el-form-item>
      <el-form-item label="姓名" prop="name">
        <el-input v-model="form.name" maxlength="32" :disabled="!!staff" placeholder="手机号已在其他商户任职时沿用原姓名" />
      </el-form-item>
      <el-form-item label="角色" prop="role">
        <el-radio-group v-model="form.role">
          <el-radio-button v-for="role in roleOptions" :key="role" :value="role">{{ ROLE_LABELS[role] }}</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item v-if="needsStores" label="所属门店" prop="storeIds">
        <el-select v-model="form.storeIds" multiple placeholder="选择门店" style="width: 100%">
          <el-option v-for="s in storeOptions" :key="s.id" :value="s.id" :label="s.name" />
        </el-select>
      </el-form-item>
      <el-form-item v-else label="门店范围">
        <span class="muted">可访问全部门店</span>
      </el-form-item>
      <p v-if="!staff" class="muted note">新员工没有密码：首次用手机号 + 短信验证码登录，登录后设置密码。</p>
      <p v-else-if="form.role !== staff.role" class="muted note">修改角色后，该员工需要重新登录。</p>
      <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon />
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.note {
  margin: 0 0 12px 88px;
}
</style>
