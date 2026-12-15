<script setup lang="ts">
import { showFailToast, showLoadingToast, showSuccessToast } from 'vant'
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api'
import { LICENSE_FILE_REQUIRED, LICENSE_TYPES, STORAGE_UNAVAILABLE, onboardingApi, type ApplicationInput } from '@/api/onboarding'
import OnboardingTabs from './OnboardingTabs.vue'
import { licenseFileError, normalizeLicenseNo, normalizePhone, validateApplication, type FormErrors } from './validate'

const route = useRoute()
const router = useRouter()

// 从进度查询页点「修改并重新提交」过来时带着手机号和驳回原因
const rejectedReason = typeof route.query.reason === 'string' ? route.query.reason : ''
const form = reactive<ApplicationInput>({
  shopName: '',
  companyName: '',
  licenseNo: '',
  businessMode: 'SINGLE',
  licenseFileKey: null,
  contactName: '',
  contactPhone: typeof route.query.phone === 'string' ? route.query.phone : '',
})
const errors = ref<FormErrors>({})
const submitting = ref(false)

const fileInput = ref<HTMLInputElement>()
const licenseName = ref('')
const uploading = ref(false)
/** 文件服务没配置（本地开发环境）时不收营业执照 */
const storageAvailable = ref(true)
const resubmitting = computed(() => !!rejectedReason)

const modes = [
  { value: 'SINGLE', label: '单店经营', desc: '1 家门店即开即卖' },
  { value: 'CHAIN', label: '连锁多门店', desc: '多门店统一管理' },
] as const

async function onFileChosen(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) {
    return
  }
  const problem = licenseFileError(file)
  if (problem) {
    showFailToast(problem)
    return
  }
  uploading.value = true
  try {
    form.licenseFileKey = await onboardingApi.uploadLicense(file)
    licenseName.value = file.name
    errors.value.licenseFileKey = undefined
  } catch (e) {
    if (e instanceof ApiError && e.code === STORAGE_UNAVAILABLE) {
      storageAvailable.value = false
      form.licenseFileKey = null
      errors.value.licenseFileKey = undefined
    } else {
      showFailToast(e instanceof ApiError ? e.message : '营业执照上传失败，请重试')
    }
  } finally {
    uploading.value = false
  }
}

async function submit() {
  form.licenseNo = normalizeLicenseNo(form.licenseNo)
  form.contactPhone = normalizePhone(form.contactPhone)
  // 营业执照是否必传由后端决定（文件服务没配置的环境不收文件），这里只在已经知道可用且用户选过文件后才要求
  errors.value = validateApplication(form, false)
  const first = Object.values(errors.value).find(Boolean)
  if (first) {
    showFailToast(first)
    return
  }
  submitting.value = true
  const loading = showLoadingToast({ message: '提交中…', forbidClick: true, duration: 0 })
  try {
    await onboardingApi.submit({ ...form })
    loading.close()
    showSuccessToast('已提交，等待平台审核')
    await router.replace({ name: 'apply-progress', query: { phone: form.contactPhone } })
  } catch (e) {
    loading.close()
    if (e instanceof ApiError && e.data && typeof e.data === 'object' && 'errors' in e.data) {
      // 后端校验没通过：就地标到对应字段
      const fieldErrors: FormErrors = {}
      for (const item of (e.data as { errors: { field: string | null; message: string }[] }).errors) {
        if (item.field) {
          fieldErrors[item.field as keyof ApplicationInput] = item.message
        }
      }
      errors.value = fieldErrors
    }
    if (e instanceof ApiError && e.code === LICENSE_FILE_REQUIRED) {
      errors.value = { licenseFileKey: '请上传营业执照' }
    }
    showFailToast(e instanceof ApiError ? e.message : '提交失败，请稍后再试')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="page">
    <van-nav-bar title="商户入驻申请" right-text="查进度" @click-right="router.push({ name: 'apply-progress' })" />
    <OnboardingTabs active="apply" />

    <div v-if="resubmitting" class="rejected" role="alert">
      <b>上次申请已驳回</b>
      <p>驳回原因：{{ rejectedReason }}</p>
      <p>请按原因修改后重新填写并提交。</p>
    </div>

    <section class="card">
      <h2>主体与经营模式</h2>
      <van-field
        v-model="form.shopName"
        label="品牌 / 店铺名称"
        label-align="top"
        required
        maxlength="64"
        placeholder="例如：橘子蛋糕"
        :error-message="errors.shopName"
      />
      <van-field
        v-model="form.companyName"
        label="企业主体全称"
        label-align="top"
        required
        maxlength="128"
        placeholder="与营业执照上的名称一致"
        :error-message="errors.companyName"
      />
      <van-field
        v-model="form.licenseNo"
        label="统一社会信用代码"
        label-align="top"
        required
        maxlength="18"
        placeholder="18 位数字或大写字母"
        :error-message="errors.licenseNo"
      />
      <div class="field-label"><span class="req">*</span>经营模式</div>
      <div class="modes" role="radiogroup" aria-label="经营模式">
        <button
          v-for="mode in modes"
          :key="mode.value"
          type="button"
          class="mode"
          :class="{ on: form.businessMode === mode.value }"
          role="radio"
          :aria-checked="form.businessMode === mode.value"
          @click="form.businessMode = mode.value"
        >
          <span class="mode-name">{{ mode.label }}</span>
          <span class="mode-desc">{{ mode.desc }}</span>
        </button>
      </div>
      <p class="tip">连锁商户的库存模式（共享 / 独立）在开店后的店铺设置里选择。</p>
    </section>

    <section class="card">
      <h2>资质与联系人</h2>
      <template v-if="storageAvailable">
        <div class="field-label">
          <span><span class="req">*</span>营业执照照片</span>
          <span class="aside">JPG / PNG / PDF，≤ 5MB</span>
        </div>
        <div class="upload" :class="{ error: errors.licenseFileKey }">
          <div class="upload-text">
            <b>{{ licenseName || '未上传' }}</b>
            <span>请确保四角完整、公章及字迹清晰可辨</span>
          </div>
          <van-button round size="small" plain type="primary" :loading="uploading" @click="fileInput?.click()">
            {{ form.licenseFileKey ? '重新上传' : '上传' }}
          </van-button>
          <input ref="fileInput" class="file" type="file" :accept="LICENSE_TYPES.join(',')" @change="onFileChosen" />
        </div>
        <p v-if="errors.licenseFileKey" class="field-error">{{ errors.licenseFileKey }}</p>
      </template>
      <p v-else class="tip">当前环境未开通文件服务，本次申请不需要上传营业执照。</p>
      <van-field
        v-model="form.contactName"
        label="联系人姓名"
        label-align="top"
        required
        maxlength="64"
        placeholder="开店后将成为店铺老板"
        :error-message="errors.contactName"
      />
      <van-field
        v-model="form.contactPhone"
        label="联系手机号"
        label-align="top"
        required
        type="tel"
        maxlength="13"
        placeholder="用于查询审核进度和登录商户后台"
        :error-message="errors.contactPhone"
      />
    </section>

    <div class="submit-bar">
      <van-button round block type="primary" :loading="submitting" :disabled="uploading" @click="submit">
        {{ resubmitting ? '修改并重新提交申请' : '提交入驻申请' }}
      </van-button>
    </div>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  padding-bottom: 96px;
  background: var(--bg, #f2f3f5);
  color: var(--text, #1f2329);
  /* 配色引用 mall-h5 的全局 token（F4 的 styles/tokens.css）；它合并前用后面的兜底值 */
  --van-button-primary-background: var(--brand, #e8432e);
  --van-button-primary-border-color: var(--brand, #e8432e);
  --van-nav-bar-text-color: var(--brand, #e8432e);
}
.rejected {
  margin: 0 12px 12px;
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--danger-soft, #fdedea);
  color: var(--danger, #e8432e);
  font-size: 13px;
  line-height: 1.6;
}
.rejected p {
  margin: 2px 0 0;
}
.card {
  margin: 0 12px 12px;
  padding: 14px 0 8px;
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
.field-label {
  display: flex;
  justify-content: space-between;
  margin: 10px 16px 8px;
  color: var(--text2, #4e5969);
  font-size: 14px;
}
.req {
  margin-right: 2px;
  color: var(--danger, #e8432e);
}
.aside {
  color: var(--sub, #86909c);
  font-size: 12px;
}
.modes {
  display: flex;
  gap: 10px;
  margin: 0 16px;
}
.mode {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 10px 6px;
  border: 1px solid var(--line, #e5e6eb);
  border-radius: 10px;
  background: var(--fill, #f7f8fa);
  color: var(--text2, #4e5969);
  font: inherit;
}
.mode.on {
  border-color: var(--brand, #e8432e);
  background: var(--brand-soft, #fdedea);
  color: var(--brand, #e8432e);
}
.mode-name {
  font-size: 14px;
  font-weight: 600;
}
.mode-desc {
  font-size: 11px;
  opacity: 0.8;
}
.tip {
  margin: 10px 16px 6px;
  color: var(--sub, #86909c);
  font-size: 12px;
  line-height: 1.5;
}
.upload {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 0 16px;
  padding: 12px;
  border: 1px dashed var(--line, #e5e6eb);
  border-radius: 10px;
  background: var(--fill, #f7f8fa);
}
.upload.error {
  border-color: var(--danger, #e8432e);
}
.upload-text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
  color: var(--sub, #86909c);
}
.upload-text b {
  overflow: hidden;
  color: var(--text, #1f2329);
  font-size: 14px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.file {
  display: none;
}
.field-error {
  margin: 6px 16px 0;
  color: var(--danger, #e8432e);
  font-size: 12px;
}
.submit-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 12px 16px calc(12px + env(safe-area-inset-bottom));
  background: var(--card, #fff);
  box-shadow: 0 -2px 8px rgba(0, 0, 0, 0.04);
}
</style>
