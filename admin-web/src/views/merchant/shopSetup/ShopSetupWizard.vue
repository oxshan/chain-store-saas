<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import QRCode from 'qrcode'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { freightApi } from '@/api/freight'
import { ApiError } from '@/api/http'
import { shopSetupApi } from '@/api/shopSetup'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { InventoryMode, ShopSetupProgress, ShopSetupStep, ShopSetupStepCode } from '@/types/shopSetup'
import {
  buildMallShopUrl,
  buildQuickFreightRequest,
  resolveInitialStep,
  SHOP_SETUP_DEFERRED_KEY,
  visibleSteps,
} from './shopSetup'

const router = useRouter()
const contextStore = useMerchantContextStore()

const loading = ref(true)
const saving = ref(false)
const uploadingLogo = ref(false)
const progress = ref<ShopSetupProgress | null>(null)
const activeStep = ref<ShopSetupStepCode>('BUSINESS_INFO')
const qrDataUrl = ref('')
const logoFileInput = ref<HTMLInputElement | null>(null)

const businessForm = reactive({
  name: '',
  logoKey: '' as string | null,
  logoPreviewUrl: '' as string | null,
})

const selectedInventoryMode = ref<InventoryMode>('PER_STORE')

const fulfillmentForm = reactive({
  expressEnabled: true,
  pickupEnabled: true,
})

const quickFreightForm = reactive({
  flatFeeYuan: 8,
  freeThresholdYuan: 99,
})

const canEdit = computed(() => contextStore.can('shop-settings:edit'))
const steps = computed<ShopSetupStep[]>(() => (progress.value ? visibleSteps(progress.value) : []))
const activeStepIndex = computed(() => Math.max(0, steps.value.findIndex((s) => s.code === activeStep.value)))
const mallUrl = computed(() =>
  progress.value
    ? buildMallShopUrl(progress.value.shopCode, import.meta.env.VITE_MALL_ORIGIN as string | undefined, window.location.origin)
    : '',
)
const modeLabel = computed(() => (progress.value?.businessMode === 'CHAIN' ? '连锁商户' : '单店商户'))

function syncFormsFromProgress(data: ShopSetupProgress) {
  businessForm.name = data.shopName
  businessForm.logoKey = data.logoKey
  businessForm.logoPreviewUrl = data.logoUrl
  selectedInventoryMode.value = data.inventoryMode
  fulfillmentForm.expressEnabled = data.expressEnabled || (!data.expressEnabled && !data.pickupEnabled)
  fulfillmentForm.pickupEnabled = data.pickupEnabled || (!data.expressEnabled && !data.pickupEnabled)
}

async function generateQrCode(url: string) {
  if (!url) {
    qrDataUrl.value = ''
    return
  }
  try {
    qrDataUrl.value = await QRCode.toDataURL(url, { width: 220, margin: 1 })
  } catch {
    qrDataUrl.value = ''
  }
}

watch(mallUrl, (url) => {
  void generateQrCode(url)
})

async function loadProgress(preserveStep = false) {
  loading.value = true
  try {
    const data = await shopSetupApi.progress()
    progress.value = data
    syncFormsFromProgress(data)
    if (!preserveStep) {
      activeStep.value = resolveInitialStep(data)
    }
    await generateQrCode(mallUrl.value)
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '加载开店进度失败')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadProgress(false)
})

function goStep(code: ShopSetupStepCode) {
  activeStep.value = code
}

function goPrev() {
  const idx = activeStepIndex.value
  if (idx > 0) {
    activeStep.value = steps.value[idx - 1].code
  }
}

function goNext() {
  const idx = activeStepIndex.value
  if (idx >= 0 && idx < steps.value.length - 1) {
    activeStep.value = steps.value[idx + 1].code
  }
}

function deferAndExit() {
  sessionStorage.setItem(SHOP_SETUP_DEFERRED_KEY, '1')
  void router.push({ name: 'merchant-home' })
}

async function submitBusinessInfo() {
  const trimmed = businessForm.name.trim()
  if (!trimmed) {
    ElMessage.warning('请填写店铺名称')
    return
  }
  saving.value = true
  try {
    const updated = await shopSetupApi.updateBusinessInfo({
      name: trimmed,
      logoKey: businessForm.logoKey,
    })
    progress.value = updated
    syncFormsFromProgress(updated)
    void contextStore.load().catch(() => null)
    ElMessage.success('经营信息已保存')
    goNext()
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '保存经营信息失败')
  } finally {
    saving.value = false
  }
}

function triggerLogoPick() {
  logoFileInput.value?.click()
}

async function onLogoFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) {
    return
  }
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    ElMessage.warning('店铺 Logo 仅支持 JPG、PNG、WEBP 格式')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('图片大小不能超过 5MB')
    return
  }
  uploadingLogo.value = true
  try {
    const upload = await shopSetupApi.createLogoUploadUrl({ contentType: file.type, size: file.size })
    const putResp = await fetch(upload.url, {
      method: 'PUT',
      headers: { 'Content-Type': upload.contentType },
      body: file,
    })
    if (!putResp.ok) {
      throw new Error('对象存储直传失败')
    }
    businessForm.logoKey = upload.key
    businessForm.logoPreviewUrl = upload.viewUrl
    ElMessage.success('Logo 上传成功，点击保存后生效')
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : 'Logo 上传失败，可跳过此项')
  } finally {
    uploadingLogo.value = false
  }
}

async function submitInventoryMode() {
  if (!progress.value) {
    return
  }
  if (progress.value.inventoryModeLocked) {
    goNext()
    return
  }
  const modeText = selectedInventoryMode.value === 'SHARED' ? '共享库存（将自动创建总部仓）' : '独立库存'
  try {
    await ElMessageBox.confirm(
      `确认将库存模式永久锁定为「${modeText}」吗？确认后第一期不可更改。`,
      '确认锁定库存模式',
      { type: 'warning', confirmButtonText: '确认锁定', cancelButtonText: '再想想' },
    )
  } catch {
    return
  }
  saving.value = true
  try {
    const updated = await shopSetupApi.lockInventoryMode({ inventoryMode: selectedInventoryMode.value })
    progress.value = updated
    syncFormsFromProgress(updated)
    ElMessage.success(
      selectedInventoryMode.value === 'SHARED'
        ? '已锁定为共享库存，并自动为您创建默认「总部仓」'
        : '已锁定为独立库存',
    )
    goNext()
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '锁定库存模式失败')
  } finally {
    saving.value = false
  }
}

async function submitFulfillment() {
  if (!fulfillmentForm.expressEnabled && !fulfillmentForm.pickupEnabled) {
    ElMessage.warning('快递发货和到店自提至少开启一种')
    return
  }
  saving.value = true
  try {
    const updated = await shopSetupApi.updateFulfillment({
      expressEnabled: fulfillmentForm.expressEnabled,
      pickupEnabled: fulfillmentForm.pickupEnabled,
    })
    progress.value = updated
    syncFormsFromProgress(updated)
    ElMessage.success('履约方式已保存')
    goNext()
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '保存履约方式失败')
  } finally {
    saving.value = false
  }
}

async function createQuickFreight() {
  saving.value = true
  try {
    await freightApi.create(buildQuickFreightRequest(quickFreightForm.flatFeeYuan, quickFreightForm.freeThresholdYuan))
    ElMessage.success('已创建「全国统一运费」快捷模板')
    await loadProgress(true)
  } catch (e) {
    ElMessage.error(e instanceof ApiError ? e.message : '创建运费模板失败')
  } finally {
    saving.value = false
  }
}

async function copyMallUrl() {
  if (!mallUrl.value) {
    return
  }
  try {
    await navigator.clipboard.writeText(mallUrl.value)
    ElMessage.success('已复制店铺链接')
  } catch {
    ElMessage.info(`请手动复制：${mallUrl.value}`)
  }
}

function downloadQrCode() {
  if (!qrDataUrl.value || !progress.value) {
    return
  }
  const link = document.createElement('a')
  link.href = qrDataUrl.value
  link.download = `shop-${progress.value.shopCode}.png`
  link.click()
}
</script>

<template>
  <div v-loading="loading" class="wizard-page">
    <template v-if="progress">
      <div class="wizard-header">
        <div class="header-left">
          <h2 class="page-title">开店初始化引导</h2>
          <el-tag type="primary" effect="light">{{ modeLabel }} · {{ progress.shopName }}</el-tag>
          <el-tag v-if="progress.completed" type="success" effect="light">已完成 · 正式营业</el-tag>
        </div>
        <div class="header-right">
          <span class="muted">支持随时暂存退出，下次从概况首页继续</span>
          <el-button @click="deferAndExit">暂存并退出</el-button>
        </div>
      </div>

      <el-card shadow="never" class="stepper-card">
        <div class="stepper-head">
          <span class="stepper-title">
            完成以下 {{ progress.totalStepCount }} 步即可正式对外营业（已完成 {{ progress.completedStepCount }} / {{ progress.totalStepCount }}）
          </span>
          <span class="muted">未完成必需步骤前，C 端店铺将展示「店铺筹备中」占位页</span>
        </div>
        <div class="steps-bar">
          <template v-for="(step, idx) in steps" :key="step.code">
            <button
              type="button"
              class="step-item"
              :class="{
                done: step.completed,
                active: step.code === activeStep,
                optional: !step.applicable,
              }"
              @click="goStep(step.code)"
            >
              <span class="step-dot">{{ step.completed ? '✓' : idx + 1 }}</span>
              <span class="step-label">{{ idx + 1 }} {{ step.title }}</span>
            </button>
            <div v-if="idx < steps.length - 1" class="step-line" :class="{ done: step.completed }" />
          </template>
        </div>
      </el-card>

      <div class="main-grid">
        <el-card shadow="never" class="wizard-card">
          <!-- Step 1: 经营信息 -->
          <template v-if="activeStep === 'BUSINESS_INFO'">
            <div class="step-heading">第 1 步：确认经营信息</div>
            <div class="step-sub">核对店铺名称与品牌 Logo，顾客将在 C 端商城首页与分享卡片中看到。</div>

            <el-form label-position="top" class="step-form">
              <el-form-item label="店铺名称" required>
                <el-input
                  v-model="businessForm.name"
                  maxlength="64"
                  show-word-limit
                  placeholder="请输入店铺名称"
                  :disabled="!canEdit"
                />
              </el-form-item>

              <el-form-item label="店铺 Logo（可选）">
                <div class="logo-row">
                  <div class="logo-preview">
                    <img v-if="businessForm.logoPreviewUrl" :src="businessForm.logoPreviewUrl" alt="店铺 Logo" />
                    <span v-else>{{ (businessForm.name || '店').slice(0, 1) }}</span>
                  </div>
                  <div class="logo-actions">
                    <input
                      ref="logoFileInput"
                      type="file"
                      accept="image/jpeg,image/png,image/webp"
                      class="hidden-input"
                      @change="onLogoFileChange"
                    />
                    <el-button
                      v-if="progress.storageEnabled"
                      :loading="uploadingLogo"
                      :disabled="!canEdit"
                      @click="triggerLogoPick"
                    >
                      上传 Logo
                    </el-button>
                    <el-alert
                      v-else
                      type="info"
                      :closable="false"
                      show-icon
                      title="当前环境未配置对象存储（Bitiful），可跳过 Logo 上传，直接保存店铺名称"
                    />
                  </div>
                </div>
              </el-form-item>
            </el-form>

            <div class="wizard-foot">
              <span class="muted">店铺编码：{{ progress.shopCode }}</span>
              <el-button type="primary" :loading="saving" :disabled="!canEdit" @click="submitBusinessInfo">
                保存并进入下一步 →
              </el-button>
            </div>
          </template>

          <!-- Step 2: 库存模式（仅连锁） -->
          <template v-else-if="activeStep === 'INVENTORY_MODE'">
            <div class="step-heading">第 2 步：选择库存模式（连锁商户）</div>
            <div class="step-sub">请根据您的门店备货与定价方式选择，本步骤为开店核心配置。</div>

            <div class="warn-box">
              <strong>重要提示：</strong>
              <span>确认提交后库存模式将永久锁定，第一期不可更改；选择「共享库存」时系统将自动为您创建默认「总部仓」。</span>
            </div>

            <div class="mode-grid">
              <button
                type="button"
                class="mode-card"
                :class="{ active: selectedInventoryMode === 'SHARED', disabled: progress.inventoryModeLocked }"
                :disabled="progress.inventoryModeLocked || !canEdit"
                @click="selectedInventoryMode = 'SHARED'"
              >
                <div class="mode-top">
                  <span class="mode-title">共享库存</span>
                  <el-tag :type="selectedInventoryMode === 'SHARED' ? 'primary' : 'info'" size="small" effect="light">
                    {{ selectedInventoryMode === 'SHARED' ? '已选择 · 总部统一' : '总部统一管理' }}
                  </el-tag>
                </div>
                <div class="mode-desc">
                  总部仓统一维护商品价格与库存，所有门店共用同一套商品池，适合中央工厂或统一发货品牌。
                </div>
                <ul class="mode-list">
                  <li>自动创建默认「总部仓」，无需按店录库存</li>
                  <li>全门店售价与上下架完全一致</li>
                  <li>隐藏「商品下发 / 门店副本」等复杂入口</li>
                </ul>
              </button>

              <button
                type="button"
                class="mode-card"
                :class="{ active: selectedInventoryMode === 'PER_STORE', disabled: progress.inventoryModeLocked }"
                :disabled="progress.inventoryModeLocked || !canEdit"
                @click="selectedInventoryMode = 'PER_STORE'"
              >
                <div class="mode-top">
                  <span class="mode-title">独立库存</span>
                  <el-tag :type="selectedInventoryMode === 'PER_STORE' ? 'primary' : 'info'" size="small" effect="light">
                    {{ selectedInventoryMode === 'PER_STORE' ? '已选择 · 推荐连锁' : '分店独立运营' }}
                  </el-tag>
                </div>
                <div class="mode-desc">
                  总部建品后下发至各门店生成副本，各门店独立维护库存，并可按同步策略调整本店售价与上下架。
                </div>
                <ul class="mode-list">
                  <li>支持顾客在 C 端切换门店查看实时库存</li>
                  <li>支持总部批量下发与强制覆盖同步任务</li>
                  <li>适合现烤蛋糕、区域差异定价的连锁门店</li>
                </ul>
              </button>
            </div>

            <div class="wizard-foot">
              <el-button @click="goPrev">← 上一步：经营信息</el-button>
              <div class="foot-right">
                <span class="muted">
                  {{
                    progress.inventoryModeLocked
                      ? `已锁定：${progress.inventoryMode === 'SHARED' ? '共享库存' : '独立库存'}`
                      : `已选：${selectedInventoryMode === 'SHARED' ? '共享库存' : '独立库存'}`
                  }}
                </span>
                <el-button v-if="progress.inventoryModeLocked" type="primary" @click="goNext">
                  进入下一步 →
                </el-button>
                <el-button v-else type="primary" :loading="saving" :disabled="!canEdit" @click="submitInventoryMode">
                  确认锁定并进入下一步 →
                </el-button>
              </div>
            </div>
          </template>

          <!-- Step 3: 履约方式 -->
          <template v-else-if="activeStep === 'FULFILLMENT'">
            <div class="step-heading">第 {{ activeStepIndex + 1 }} 步：配置履约方式</div>
            <div class="step-sub">选择店铺支持的订单履约方式，至少开启一种，后续可在店铺设置中调整。</div>

            <div class="mode-grid">
              <div class="fulfillment-card" :class="{ active: fulfillmentForm.expressEnabled }">
                <div class="mode-top">
                  <span class="mode-title">快递发货</span>
                  <el-switch v-model="fulfillmentForm.expressEnabled" :disabled="!canEdit" />
                </div>
                <div class="mode-desc">顾客填写收货地址下单，门店或总部仓打包并填写快递单号发货。</div>
                <div class="muted">开启后需在第 5 步至少配置 1 个运费模板</div>
              </div>

              <div class="fulfillment-card" :class="{ active: fulfillmentForm.pickupEnabled }">
                <div class="mode-top">
                  <span class="mode-title">到店自提</span>
                  <el-switch v-model="fulfillmentForm.pickupEnabled" :disabled="!canEdit" />
                </div>
                <div class="mode-desc">顾客选择门店与自提时段下单，到店出示核销码由店员扫码核销。</div>
                <div class="muted">适合烘焙、餐饮、生鲜等本地门店场景</div>
              </div>
            </div>

            <div class="wizard-foot">
              <el-button @click="goPrev">← 上一步</el-button>
              <el-button type="primary" :loading="saving" :disabled="!canEdit" @click="submitFulfillment">
                保存并进入下一步 →
              </el-button>
            </div>
          </template>

          <!-- Step 4: 门店设置 -->
          <template v-else-if="activeStep === 'STORE'">
            <div class="step-heading">第 {{ activeStepIndex + 1 }} 步：门店设置</div>
            <div class="step-sub">
              {{
                progress.businessMode === 'CHAIN'
                  ? '连锁商户至少需要创建 1 家营业中门店，顾客才能选择门店浏览与下单。'
                  : '单店商户已自动创建默认门店，建议补全门店地址、营业时间与自提时段。'
              }}
            </div>

            <div class="status-panel">
              <div class="status-row">
                <span>营业中门店数</span>
                <strong>{{ progress.activeStoreCount }} 家</strong>
              </div>
              <div v-if="progress.businessMode === 'CHAIN' && progress.inventoryMode === 'SHARED'" class="status-row">
                <span>共享库存总部仓</span>
                <el-tag :type="progress.hasHqWarehouse ? 'success' : 'warning'" size="small" effect="light">
                  {{ progress.hasHqWarehouse ? '总部仓已自动创建' : '待创建总部仓' }}
                </el-tag>
              </div>
              <div v-if="progress.primaryStore" class="status-row">
                <span>当前主门店</span>
                <span>
                  {{ progress.primaryStore.name }}
                  <span v-if="progress.primaryStore.address" class="muted">（{{ progress.primaryStore.address }}）</span>
                  <span v-else class="muted">（待补全门店地址与营业时间）</span>
                </span>
              </div>
            </div>

            <el-alert
              v-if="progress.activeStoreCount === 0"
              type="warning"
              :closable="false"
              show-icon
              title="尚未检测到营业中门店，请在门店管理创建至少 1 家门店后点击下方「刷新门店状态」"
            />
            <el-alert
              v-else
              type="success"
              :closable="false"
              show-icon
              title="门店基础条件已满足，可以继续下一步配置"
            />

            <div class="wizard-foot">
              <el-button @click="goPrev">← 上一步</el-button>
              <div class="foot-right">
                <el-button @click="loadProgress(true)">刷新门店状态</el-button>
                <el-button type="primary" @click="goNext">进入下一步 →</el-button>
              </div>
            </div>
          </template>

          <!-- Step 5: 运费模板 -->
          <template v-else>
            <div class="step-heading">第 {{ activeStepIndex + 1 }} 步：配置运费模板</div>
            <div class="step-sub">开启快递发货时至少需要 1 个运费模板，可使用下方快捷模板一键创建。</div>

            <el-alert
              v-if="!progress.expressEnabled"
              type="info"
              :closable="false"
              show-icon
              title="当前未开启快递发货，无需配置运费模板"
            />

            <template v-else>
              <div class="status-panel">
                <div class="status-row">
                  <span>已配置运费模板数</span>
                  <strong>{{ progress.freightTemplateCount }} 个</strong>
                </div>
              </div>

              <div class="quick-freight-box">
                <div class="quick-title">快捷创建「全国统一运费」模板</div>
                <div class="quick-inputs">
                  <el-form :inline="true" size="default">
                    <el-form-item label="统一运费（元）">
                      <el-input-number v-model="quickFreightForm.flatFeeYuan" :min="0" :max="999" :precision="2" />
                    </el-form-item>
                    <el-form-item label="满额包邮（元，0 表示不包邮）">
                      <el-input-number v-model="quickFreightForm.freeThresholdYuan" :min="0" :max="99999" :precision="2" />
                    </el-form-item>
                    <el-form-item>
                      <el-button type="primary" :loading="saving" :disabled="!canEdit" @click="createQuickFreight">
                        一键创建全国统一运费
                      </el-button>
                    </el-form-item>
                  </el-form>
                </div>
                <div class="muted">
                  需要按地区/按重量精细计费？
                  <el-link type="primary" @click="router.push({ name: 'merchant-freight-templates' })">
                    前往运费模板管理 →
                  </el-link>
                </div>
              </div>
            </template>

            <div class="wizard-foot">
              <el-button @click="goPrev">← 上一步</el-button>
              <div class="foot-right">
                <el-button @click="loadProgress(true)">刷新进度</el-button>
                <el-button type="primary" @click="deferAndExit">
                  {{ progress.completed ? '完成并进入经营概况' : '暂存并返回概况' }}
                </el-button>
              </div>
            </div>
          </template>
        </el-card>

        <!-- 右侧：完成状态 & 店铺链接二维码 / 待办概览 -->
        <div class="side-col">
          <div class="done-card" :class="{ ready: progress.completed }">
            <div class="side-label">{{ progress.completed ? '店铺已就绪' : '开店完成后将解锁' }}</div>
            <div class="done-top">
              <div class="done-icon" :class="{ ready: progress.completed }">
                {{ progress.completed ? '✓' : '…' }}
              </div>
              <div>
                <div class="done-title">
                  {{ progress.completed ? '开店配置已完成，店铺正式营业！' : '完成必需步骤后自动开放商城' }}
                </div>
                <div class="muted">
                  {{
                    progress.completed
                      ? '顾客现在可访问您的线上商城浏览下单'
                      : '未完成前 C 端将显示「店铺筹备中」占位页'
                  }}
                </div>
              </div>
            </div>

            <div class="link-row">
              <span class="link-text">{{ mallUrl }}</span>
              <el-button type="primary" link @click="copyMallUrl">一键复制</el-button>
            </div>

            <div class="qr-row">
              <div class="qr-box">
                <img v-if="qrDataUrl" :src="qrDataUrl" alt="店铺二维码" class="qr-img" />
                <span v-else class="muted">QR</span>
              </div>
              <div class="qr-info">
                <div class="qr-title">店铺专属二维码（{{ progress.shopCode }}）</div>
                <div class="muted">可用于门店海报、收银台立牌扫码下单</div>
              </div>
              <el-button size="small" type="primary" plain :disabled="!qrDataUrl" @click="downloadQrCode">
                下载
              </el-button>
            </div>
          </div>

          <el-card shadow="never" class="checklist-card">
            <div class="side-label">步骤检查清单</div>
            <div class="checklist">
              <div
                v-for="step in steps"
                :key="step.code"
                class="check-item"
                @click="goStep(step.code)"
              >
                <div>
                  <div class="check-title">{{ step.title }}</div>
                  <div class="muted">{{ step.summary }}</div>
                </div>
                <el-tag :type="step.completed ? 'success' : step.required ? 'warning' : 'info'" size="small" effect="light">
                  {{ step.completed ? '已完成' : step.required ? '待完成' : '无需配置' }}
                </el-tag>
              </div>
            </div>
          </el-card>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.wizard-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.wizard-header {
  background: var(--el-color-white);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 14px 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.header-left,
.header-right {
  display: flex;
  align-items: center;
  gap: 12px;
}
.page-title {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
}
.stepper-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.stepper-title {
  font-size: 14px;
  font-weight: 700;
}
.steps-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.step-item {
  border: 0;
  background: transparent;
  padding: 4px 6px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  cursor: pointer;
}
.step-dot {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  border: 1.5px solid var(--el-border-color);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
}
.step-item.done {
  color: var(--el-text-color-primary);
}
.step-item.done .step-dot {
  background: var(--cs-success-bg);
  border-color: var(--cs-success-text);
  color: var(--cs-success-text);
}
.step-item.active {
  color: var(--el-color-primary);
  font-weight: 700;
}
.step-item.active .step-dot {
  background: var(--el-color-primary);
  border-color: var(--el-color-primary);
  color: var(--el-color-white);
}
.step-line {
  flex: 1;
  min-width: 16px;
  height: 1px;
  background: var(--el-border-color-lighter);
}
.step-line.done {
  background: var(--el-color-primary);
}
.main-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 390px;
  gap: 16px;
  align-items: start;
}
@media (max-width: 1100px) {
  .main-grid {
    grid-template-columns: 1fr;
  }
}
.step-heading {
  font-size: 16px;
  font-weight: 700;
}
.step-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-top: 4px;
  margin-bottom: 16px;
}
.step-form {
  max-width: 520px;
}
.logo-row {
  display: flex;
  align-items: center;
  gap: 16px;
}
.logo-preview {
  width: 64px;
  height: 64px;
  border-radius: 12px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 24px;
  font-weight: 700;
  display: grid;
  place-items: center;
  overflow: hidden;
  flex-shrink: 0;
}
.logo-preview img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.logo-actions {
  flex: 1;
}
.hidden-input {
  display: none;
}
.warn-box {
  background: var(--cs-warn-bg);
  border: 1px solid var(--cs-warn-border);
  border-radius: 6px;
  padding: 11px 14px;
  color: var(--cs-warn-text);
  font-size: 12px;
  line-height: 18px;
  margin-bottom: 16px;
}
.mode-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
@media (max-width: 760px) {
  .mode-grid {
    grid-template-columns: 1fr;
  }
}
.mode-card,
.fulfillment-card {
  text-align: left;
  border: 1.5px solid var(--el-border-color-lighter);
  border-radius: 10px;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  background: var(--el-color-white);
  cursor: pointer;
}
.mode-card.active,
.fulfillment-card.active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.mode-card.disabled {
  cursor: not-allowed;
  opacity: 0.85;
}
.fulfillment-card {
  cursor: default;
}
.mode-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.mode-title {
  font-size: 15px;
  font-weight: 700;
}
.mode-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 19px;
}
.mode-list {
  list-style: none;
  padding: 0;
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  color: var(--el-text-color-primary);
}
.mode-list li::before {
  content: '• ';
  color: var(--el-color-primary);
  font-weight: 700;
}
.status-panel {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 12px 16px;
  margin-bottom: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  background: var(--el-fill-color-lighter);
}
.status-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
}
.quick-freight-box {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.quick-title {
  font-size: 14px;
  font-weight: 600;
}
.wizard-foot {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--el-border-color-lighter);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.foot-right {
  display: flex;
  align-items: center;
  gap: 10px;
}
.side-col {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.side-label {
  font-size: 11px;
  font-weight: 700;
  color: var(--el-text-color-secondary);
  letter-spacing: 0.4px;
  margin-bottom: 8px;
}
.done-card {
  background: var(--el-color-white);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.done-card.ready {
  border-color: var(--cs-success-border);
}
.done-top {
  display: flex;
  align-items: center;
  gap: 10px;
}
.done-icon {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-secondary);
  font-weight: 700;
  display: grid;
  place-items: center;
  flex-shrink: 0;
}
.done-icon.ready {
  background: var(--cs-success-bg);
  color: var(--cs-success-text);
}
.done-title {
  font-size: 14px;
  font-weight: 700;
}
.link-row {
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 8px 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
}
.link-text {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--el-text-color-regular);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.qr-row {
  display: flex;
  align-items: center;
  gap: 12px;
  background: var(--el-color-primary-light-9);
  border: 1px dashed var(--cs-banner-border);
  border-radius: 8px;
  padding: 10px 12px;
}
.qr-box {
  width: 68px;
  height: 68px;
  border-radius: 6px;
  background: var(--el-color-white);
  border: 1px solid var(--el-border-color-lighter);
  display: grid;
  place-items: center;
  flex-shrink: 0;
  overflow: hidden;
}
.qr-img {
  width: 64px;
  height: 64px;
}
.qr-info {
  flex: 1;
  min-width: 0;
}
.qr-title {
  font-size: 12px;
  font-weight: 600;
}
.checklist {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.check-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 10px;
  border-radius: 6px;
  cursor: pointer;
  border: 1px solid var(--el-border-color-lighter);
}
.check-item:hover {
  background: var(--el-fill-color-lighter);
}
.check-title {
  font-size: 13px;
  font-weight: 600;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
