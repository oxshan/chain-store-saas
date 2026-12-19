<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { platformApi, type ApplicationDetail, type PlanAssignment } from '@/api/platform'
import { APPLICATION_STATUS_LABEL, BUSINESS_MODE_LABEL, formatDateTime, maskPhone } from '@/utils/format'
import ChangePlanDialog from './ChangePlanDialog.vue'

const props = defineProps<{ id: string }>()
const router = useRouter()

const detail = ref<ApplicationDetail>()
const loading = ref(false)
const approveOpen = ref(false)
const rejectOpen = ref(false)
const rejectReason = ref('')
const submitting = ref(false)

async function load() {
  loading.value = true
  try {
    detail.value = await platformApi.application(props.id)
  } finally {
    loading.value = false
  }
}

async function approve(assignment: PlanAssignment) {
  submitting.value = true
  try {
    const result = await platformApi.approve(props.id, assignment)
    approveOpen.value = false
    ElMessage.success(`已通过并建店，店铺编码 ${result.shopCode}`)
    await router.replace({ name: 'platform-merchant-detail', params: { id: result.merchantId } })
  } catch {
    // 错误提示由请求层给出；可能是别人刚审核过，刷新成最新状态
    await load()
  } finally {
    submitting.value = false
  }
}

async function reject() {
  submitting.value = true
  try {
    await platformApi.reject(props.id, rejectReason.value.trim())
    rejectOpen.value = false
    ElMessage.success('已驳回，申请人可凭手机号查询驳回原因')
  } catch {
    // 错误提示由请求层给出
  } finally {
    submitting.value = false
    await load()
  }
}

function openReject() {
  rejectReason.value = ''
  rejectOpen.value = true
}

const statusType = { PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger' } as const

onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <div class="toolbar">
      <el-button @click="router.push({ name: 'platform-home' })">返回列表</el-button>
      <span class="spacer" />
      <template v-if="detail?.status === 'PENDING'">
        <el-button type="danger" plain @click="openReject">驳回申请</el-button>
        <el-button type="primary" @click="approveOpen = true">审核通过</el-button>
      </template>
    </div>

    <el-card v-if="detail" shadow="never">
      <template #header>
        <span class="card-title">申请主体与资质信息</span>
        <el-tag :type="statusType[detail.status]" disable-transitions>{{ APPLICATION_STATUS_LABEL[detail.status] }}</el-tag>
      </template>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="申请编号">{{ detail.id }}</el-descriptions-item>
        <el-descriptions-item label="提交时间">{{ formatDateTime(detail.submittedAt) }}</el-descriptions-item>
        <el-descriptions-item label="企业主体名称">{{ detail.companyName }}</el-descriptions-item>
        <el-descriptions-item label="统一社会信用代码">{{ detail.licenseNo }}</el-descriptions-item>
        <el-descriptions-item label="拟开店铺名称">{{ detail.shopName }}</el-descriptions-item>
        <el-descriptions-item label="申请经营模式">{{ BUSINESS_MODE_LABEL[detail.businessMode] }}模式</el-descriptions-item>
        <el-descriptions-item label="联系人与手机号">{{ detail.contactName }} · {{ detail.contactPhone }}</el-descriptions-item>
        <el-descriptions-item label="营业执照">
          <a v-if="detail.licenseFileUrl" :href="detail.licenseFileUrl" target="_blank" rel="noopener noreferrer">
            查看原件（临时链接 15 分钟有效）
          </a>
          <span v-else class="muted">未上传</span>
        </el-descriptions-item>
        <template v-if="detail.status !== 'PENDING'">
          <el-descriptions-item label="审核人">{{ detail.reviewedByName ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="审核时间">{{ formatDateTime(detail.reviewedAt) }}</el-descriptions-item>
        </template>
        <el-descriptions-item v-if="detail.status === 'REJECTED'" label="驳回原因" :span="2">
          {{ detail.rejectReason }}
        </el-descriptions-item>
        <el-descriptions-item v-if="detail.merchantId" label="已开通商户" :span="2">
          <router-link :to="{ name: 'platform-merchant-detail', params: { id: detail.merchantId } }">
            /s/{{ detail.shopCode }}（查看商户详情）
          </router-link>
        </el-descriptions-item>
      </el-descriptions>
    </el-card>

    <ChangePlanDialog
      v-model="approveOpen"
      title="审核通过 · 分配套餐与有效期"
      confirm-text="确认通过并建店"
      :submitting="submitting"
      :hint="
        detail
          ? `通过后系统将自动：创建商户与唯一 shopCode、分配模拟微信子商户号、创建老板账号（${maskPhone(detail.contactPhone)}）${detail.businessMode === 'SINGLE' ? '和默认门店' : ''}，并记入审计日志。`
          : ''
      "
      @confirm="approve"
    />

    <el-dialog v-model="rejectOpen" title="驳回申请" width="480px">
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="驳回原因（申请人可见）" required>
          <el-input
            v-model="rejectReason"
            type="textarea"
            :rows="4"
            maxlength="255"
            show-word-limit
            placeholder="例如：营业执照照片模糊，请重新上传清晰彩色扫描件"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectOpen = false">取消</el-button>
        <el-button type="danger" :disabled="!rejectReason.trim()" :loading="submitting" @click="reject">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}
.spacer {
  flex: 1;
}
.card-title {
  margin-right: 12px;
  font-weight: 600;
}
.muted {
  color: var(--el-text-color-secondary);
}
</style>
