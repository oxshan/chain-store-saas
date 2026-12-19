<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { decorationApi } from '@/api/decoration'
import { ApiError } from '@/api/http'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type { BannerLinkType, HomeBanner, HomeCategoryEntry, HomeProductGroup } from '@/types/decoration'
import {
  MAX_BANNERS,
  MAX_CATEGORY_ENTRIES,
  MAX_PRODUCT_GROUPS,
  moveItem,
  parseProductIds,
  validateDecorationForm,
} from './decoration'

const store = useMerchantContextStore()
const canEdit = computed(() => store.can('decoration:edit'))
const shopName = computed(() => store.context?.merchant.name ?? '我的店铺')
const firstStoreName = computed(() => store.context?.stores[0]?.name ?? '默认门店')

const loading = ref(false)
const saving = ref(false)
const publishedAt = ref<string | null>(null)
const formError = ref<string | null>(null)

const form = reactive<{
  banners: HomeBanner[]
  categoryEntries: HomeCategoryEntry[]
  notice: string
  productGroups: (HomeProductGroup & { rawIds: string })[]
}>({
  banners: [],
  categoryEntries: [],
  notice: '',
  productGroups: [],
})

const LINK_TYPES: { value: BannerLinkType; label: string }[] = [
  { value: 'NONE', label: '不跳转' },
  { value: 'PRODUCT', label: '跳转商品' },
  { value: 'CATEGORY', label: '跳转分类' },
  { value: 'URL', label: '跳转链接' },
]

async function loadConfig() {
  loading.value = true
  try {
    const data = await decorationApi.getHome()
    form.banners = (data.banners ?? []).map((b) => ({
      imageKey: b.imageKey,
      title: b.title ?? '',
      subtitle: b.subtitle ?? '',
      link: b.link ?? { type: 'NONE' },
    }))
    form.categoryEntries = (data.categoryEntries ?? []).map((c) => ({
      categoryId: c.categoryId,
      name: c.name ?? '',
      iconKey: c.iconKey ?? '',
    }))
    form.notice = data.notice ?? ''
    form.productGroups = (data.productGroups ?? []).map((g) => ({
      title: g.title,
      hqProductIds: [...(g.hqProductIds ?? [])],
      rawIds: (g.hqProductIds ?? []).join(', '),
    }))
    publishedAt.value = data.publishedAt
  } finally {
    loading.value = false
  }
}

function addBanner() {
  if (form.banners.length >= MAX_BANNERS) return
  form.banners.push({
    imageKey: '',
    title: '',
    subtitle: '',
    link: { type: 'NONE', id: '', url: '' },
  })
}

function removeBanner(index: number) {
  form.banners.splice(index, 1)
}

function moveBanner(index: number, delta: -1 | 1) {
  form.banners = moveItem(form.banners, index, delta)
}

function addCategoryEntry() {
  if (form.categoryEntries.length >= MAX_CATEGORY_ENTRIES) return
  form.categoryEntries.push({ categoryId: '', name: '', iconKey: '' })
}

function removeCategoryEntry(index: number) {
  form.categoryEntries.splice(index, 1)
}

function moveCategoryEntry(index: number, delta: -1 | 1) {
  form.categoryEntries = moveItem(form.categoryEntries, index, delta)
}

function addProductGroup() {
  if (form.productGroups.length >= MAX_PRODUCT_GROUPS) return
  form.productGroups.push({ title: '', hqProductIds: [], rawIds: '' })
}

function removeProductGroup(index: number) {
  form.productGroups.splice(index, 1)
}

function moveProductGroup(index: number, delta: -1 | 1) {
  form.productGroups = moveItem(form.productGroups, index, delta)
}

function syncGroupIds(index: number) {
  const group = form.productGroups[index]
  if (!group) return
  group.hqProductIds = parseProductIds(group.rawIds)
}

function isPreviewImageUrl(key: string | null | undefined): boolean {
  if (!key) return false
  return /^https?:\/\//i.test(key.trim())
}

async function handlePublish() {
  formError.value = null
  const payload = {
    banners: form.banners.map((b) => ({
      imageKey: b.imageKey.trim(),
      title: b.title?.trim() || null,
      subtitle: b.subtitle?.trim() || null,
      link: {
        type: b.link.type,
        id: b.link.type === 'PRODUCT' || b.link.type === 'CATEGORY' ? b.link.id?.trim() || null : null,
        url: b.link.type === 'URL' ? b.link.url?.trim() || null : null,
      },
    })),
    categoryEntries: form.categoryEntries.map((c) => ({
      categoryId: c.categoryId.trim(),
      name: c.name?.trim() || null,
      iconKey: c.iconKey?.trim() || null,
    })),
    notice: form.notice.trim() || null,
    productGroups: form.productGroups.map((g) => ({
      title: g.title.trim(),
      hqProductIds: parseProductIds(g.rawIds),
    })),
  }
  const err = validateDecorationForm(payload)
  if (err) {
    formError.value = err
    return
  }
  saving.value = true
  try {
    const saved = await decorationApi.saveHome(payload)
    publishedAt.value = saved.publishedAt
    ElMessage.success('首页装修已发布到 C 端商城')
  } catch (e) {
    formError.value = e instanceof ApiError ? e.message : '保存失败，请稍后重试'
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  void loadConfig()
})
</script>

<template>
  <div class="decoration-page" v-loading="loading">
    <div class="page-topbar">
      <div>
        <div class="page-title">店铺装修 · C 端首页配置</div>
        <div class="page-sub">
          <span v-if="publishedAt">最近发布：{{ publishedAt.replace('T', ' ').slice(0, 19) }}</span>
          <span v-else>尚未发布，当前 C 端展示默认空配置</span>
        </div>
      </div>
      <div class="topbar-actions">
        <el-tag v-if="!canEdit" type="info" effect="plain">只读视角（仅老板与管理员可编辑）</el-tag>
        <el-button v-if="canEdit" type="primary" :loading="saving" @click="handlePublish">
          保存并发布到 C 端商城
        </el-button>
      </div>
    </div>

    <div class="scope-bar">
      说明：所有门店共用一套首页装修，商品价格和库存随顾客所选门店实时变化。
    </div>

    <el-alert v-if="formError" :title="formError" type="error" show-icon closable class="err-alert" @close="formError = null" />

    <div class="editor-grid">
      <div class="editor-forms">
        <!-- 1. 首页轮播图 -->
        <el-card shadow="never" class="section-card">
          <template #header>
            <div class="sec-head">
              <span>1. 首页轮播图（最多 {{ MAX_BANNERS }} 张）</span>
              <el-button
                v-if="canEdit"
                link
                type="primary"
                :disabled="form.banners.length >= MAX_BANNERS"
                @click="addBanner"
              >
                + 添加轮播图
              </el-button>
            </div>
          </template>
          <div v-if="form.banners.length === 0" class="empty-hint">暂未配置轮播图，点击右上角添加。</div>
          <div v-for="(banner, idx) in form.banners" :key="idx" class="item-row">
            <div class="item-row-head">
              <span class="row-idx">轮播 #{{ idx + 1 }}</span>
              <div v-if="canEdit" class="row-ops">
                <el-button link size="small" :disabled="idx === 0" @click="moveBanner(idx, -1)">上移</el-button>
                <el-button link size="small" :disabled="idx === form.banners.length - 1" @click="moveBanner(idx, 1)">下移</el-button>
                <el-button link size="small" type="danger" @click="removeBanner(idx)">删除</el-button>
              </div>
            </div>
            <div class="row-fields">
              <el-input
                v-model="banner.imageKey"
                :disabled="!canEdit"
                placeholder="图片 URL 或本商户对象 key（如 https://... 或 merchants/{id}/...）"
              />
              <div class="two-col">
                <el-input v-model="banner.title" :disabled="!canEdit" placeholder="标题（选填，用于预览与无图兜底）" maxlength="64" />
                <el-input v-model="banner.subtitle" :disabled="!canEdit" placeholder="副标题（选填）" maxlength="128" />
              </div>
              <div class="link-col">
                <el-select v-model="banner.link.type" :disabled="!canEdit" style="width: 130px">
                  <el-option v-for="t in LINK_TYPES" :key="t.value" :label="t.label" :value="t.value" />
                </el-select>
                <el-input
                  v-if="banner.link.type === 'PRODUCT'"
                  v-model="banner.link.id"
                  :disabled="!canEdit"
                  placeholder="输入总部商品 ID（数字）"
                />
                <el-input
                  v-else-if="banner.link.type === 'CATEGORY'"
                  v-model="banner.link.id"
                  :disabled="!canEdit"
                  placeholder="输入分类 ID（数字）"
                />
                <el-input
                  v-else-if="banner.link.type === 'URL'"
                  v-model="banner.link.url"
                  :disabled="!canEdit"
                  placeholder="仅允许 https://、http:// 或 / 开头站内路径"
                />
                <span v-else class="muted-text">点击轮播图不跳转</span>
              </div>
            </div>
          </div>
        </el-card>

        <!-- 2. 店铺公告栏 -->
        <el-card shadow="never" class="section-card">
          <template #header>
            <div class="sec-head">
              <span>2. 店铺公告栏</span>
              <span class="muted-text">{{ form.notice.length }}/255</span>
            </div>
          </template>
          <el-input
            v-model="form.notice"
            :disabled="!canEdit"
            type="textarea"
            :rows="2"
            maxlength="255"
            placeholder="例如：现裱生日蛋糕需提前 4 小时预订 · 全店满 200 减 20"
          />
        </el-card>

        <!-- 3. 首页分类入口 -->
        <el-card shadow="never" class="section-card">
          <template #header>
            <div class="sec-head">
              <span>3. 首页分类入口（最多 {{ MAX_CATEGORY_ENTRIES }} 个）</span>
              <el-button
                v-if="canEdit"
                link
                type="primary"
                :disabled="form.categoryEntries.length >= MAX_CATEGORY_ENTRIES"
                @click="addCategoryEntry"
              >
                + 添加入口
              </el-button>
            </div>
          </template>
          <div v-if="form.categoryEntries.length === 0" class="empty-hint">暂未配置首页分类入口。</div>
          <div v-for="(cat, idx) in form.categoryEntries" :key="idx" class="item-row">
            <div class="item-row-head">
              <span class="row-idx">入口 #{{ idx + 1 }}</span>
              <div v-if="canEdit" class="row-ops">
                <el-button link size="small" :disabled="idx === 0" @click="moveCategoryEntry(idx, -1)">上移</el-button>
                <el-button link size="small" :disabled="idx === form.categoryEntries.length - 1" @click="moveCategoryEntry(idx, 1)">下移</el-button>
                <el-button link size="small" type="danger" @click="removeCategoryEntry(idx)">删除</el-button>
              </div>
            </div>
            <div class="three-col">
              <el-input v-model="cat.categoryId" :disabled="!canEdit" placeholder="分类 ID（数字）" />
              <el-input v-model="cat.name" :disabled="!canEdit" placeholder="展示名称（如 生日蛋糕）" maxlength="32" />
              <el-input v-model="cat.iconKey" :disabled="!canEdit" placeholder="图标 URL / key（选填）" />
            </div>
          </div>
        </el-card>

        <!-- 4. 首页商品分组 -->
        <el-card shadow="never" class="section-card">
          <template #header>
            <div class="sec-head">
              <span>4. 首页商品分组（最多 {{ MAX_PRODUCT_GROUPS }} 组）</span>
              <el-button
                v-if="canEdit"
                link
                type="primary"
                :disabled="form.productGroups.length >= MAX_PRODUCT_GROUPS"
                @click="addProductGroup"
              >
                + 新建分组
              </el-button>
            </div>
          </template>
          <div v-if="form.productGroups.length === 0" class="empty-hint">暂未配置首页商品分组。</div>
          <div v-for="(group, idx) in form.productGroups" :key="idx" class="item-row">
            <div class="item-row-head">
              <span class="row-idx">分组 #{{ idx + 1 }}（已选 {{ group.hqProductIds.length }} 件）</span>
              <div v-if="canEdit" class="row-ops">
                <el-button link size="small" :disabled="idx === 0" @click="moveProductGroup(idx, -1)">上移</el-button>
                <el-button link size="small" :disabled="idx === form.productGroups.length - 1" @click="moveProductGroup(idx, 1)">下移</el-button>
                <el-button link size="small" type="danger" @click="removeProductGroup(idx)">删除</el-button>
              </div>
            </div>
            <div class="row-fields">
              <el-input v-model="group.title" :disabled="!canEdit" placeholder="分组标题（如 本店热卖）" maxlength="32" />
              <el-input
                v-model="group.rawIds"
                :disabled="!canEdit"
                placeholder="总部商品 ID 列表，逗号或空格分隔（如 5001, 5002）"
                @input="syncGroupIds(idx)"
              />
            </div>
          </div>
        </el-card>
      </div>

      <!-- 右侧手机实时预览（wxshop 风格） -->
      <div class="phone-shell" aria-label="C 端首页实时预览">
        <div class="phone-screen">
          <div class="p-header">
            <div class="p-header-top">
              <div class="p-brand">
                <strong>{{ shopName }}</strong>
                <span class="p-badge">官方店铺</span>
              </div>
              <div class="p-store">{{ firstStoreName }} ▾</div>
            </div>
            <div class="p-search">搜索商品名称</div>
          </div>
          <div v-if="form.notice.trim()" class="p-notice">公告：{{ form.notice.trim() }}</div>
          <div class="p-body">
            <div class="p-banner">
              <img
                v-if="form.banners[0] && isPreviewImageUrl(form.banners[0].imageKey)"
                :src="form.banners[0].imageKey"
                alt="首页轮播预览"
                class="p-banner-img"
              />
              <div v-else class="p-banner-copy">
                <div class="p-banner-tag">FEATURED</div>
                <div class="p-banner-title">{{ form.banners[0]?.title || '首页轮播展示区' }}</div>
                <div class="p-banner-sub">{{ form.banners[0]?.subtitle || '发布后在 C 端首页轮播展示' }}</div>
              </div>
            </div>

            <div v-if="form.categoryEntries.length > 0" class="p-cats">
              <div v-for="(cat, idx) in form.categoryEntries.slice(0, 10)" :key="idx" class="p-cat-item">
                <div class="p-cat-dot">{{ (cat.name || '类').slice(0, 1) }}</div>
                <div class="p-cat-name">{{ cat.name || `分类 ${cat.categoryId}` }}</div>
              </div>
            </div>

            <div v-for="(group, idx) in form.productGroups" :key="idx" class="p-group">
              <div class="p-group-title">— {{ group.title || '未命名分组' }} —</div>
              <div class="p-grid">
                <div v-for="pid in group.hqProductIds.slice(0, 4)" :key="pid" class="p-card">
                  <div class="p-card-img">商品 #{{ pid }}</div>
                  <div class="p-card-body">
                    <div class="p-card-name">总部商品 {{ pid }}</div>
                    <div class="p-card-price">按门店实时价</div>
                  </div>
                </div>
                <div v-if="group.hqProductIds.length === 0" class="p-empty-card">待添加商品</div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.decoration-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.page-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 14px 18px;
}

.page-title {
  font-size: 16px;
  font-weight: 700;
}

.page-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.topbar-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.scope-bar {
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-7);
  color: var(--el-color-primary);
  border-radius: 6px;
  padding: 9px 14px;
  font-size: 12px;
  font-weight: 600;
}

.err-alert {
  margin: 0;
}

.editor-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 395px;
  gap: 20px;
  align-items: start;
}

.editor-forms {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.section-card {
  border-radius: 8px;
}

.sec-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 14px;
  font-weight: 700;
}

.empty-hint {
  font-size: 13px;
  color: var(--el-text-color-secondary);
  padding: 8px 0;
}

.item-row {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 10px 12px;
  margin-bottom: 10px;
  background: var(--el-fill-color-blank);
}

.item-row:last-child {
  margin-bottom: 0;
}

.item-row-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.row-idx {
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-regular);
}

.row-ops {
  display: flex;
  gap: 4px;
}

.row-fields {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.three-col {
  display: grid;
  grid-template-columns: 130px 1fr 1fr;
  gap: 8px;
}

.link-col {
  display: flex;
  align-items: center;
  gap: 8px;
}

.muted-text {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

/* 右侧 wxshop 手机预览 */
.phone-shell {
  width: 395px;
  background: var(--cs-preview-bezel);
  border-radius: 34px;
  padding: 10px;
  box-shadow: var(--cs-preview-shadow);
  position: sticky;
  top: 16px;
}

.phone-screen {
  width: 375px;
  min-height: 620px;
  background: var(--cs-preview-bg);
  border-radius: 26px;
  overflow: hidden;
}

.p-header {
  background: linear-gradient(180deg, var(--cs-preview-brand) 0%, var(--cs-preview-brand-light) 100%);
  padding: 14px 12px 12px;
  color: var(--el-color-white);
}

.p-header-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}

.p-brand {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 15px;
}

.p-badge {
  font-size: 10px;
  background: var(--cs-preview-gold);
  color: var(--cs-preview-bezel);
  font-weight: 700;
  padding: 1px 5px;
  border-radius: 3px;
}

.p-store {
  font-size: 11px;
  opacity: 0.95;
}

.p-search {
  height: 30px;
  background: var(--el-color-white);
  border-radius: 15px;
  padding: 0 12px;
  display: flex;
  align-items: center;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.p-notice {
  background: var(--cs-preview-notice-bg);
  color: var(--cs-preview-notice-text);
  font-size: 11px;
  padding: 6px 12px;
  font-weight: 600;
}

.p-body {
  padding: 10px 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.p-banner {
  height: 116px;
  border-radius: 12px;
  background: var(--cs-preview-banner-gradient);
  overflow: hidden;
  display: flex;
  align-items: center;
  color: var(--el-color-white);
}

.p-banner-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.p-banner-copy {
  padding: 14px;
}

.p-banner-tag {
  font-size: 9px;
  letter-spacing: 0.8px;
  opacity: 0.85;
}

.p-banner-title {
  font-size: 16px;
  font-weight: 800;
  margin-top: 3px;
}

.p-banner-sub {
  font-size: 11px;
  margin-top: 4px;
  opacity: 0.9;
}

.p-cats {
  background: var(--el-color-white);
  border-radius: 12px;
  padding: 10px 6px;
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 6px 2px;
  text-align: center;
}

.p-cat-dot {
  width: 30px;
  height: 30px;
  border-radius: 10px;
  margin: 0 auto 4px;
  background: var(--cs-preview-brand-soft);
  color: var(--cs-preview-brand);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 800;
}

.p-cat-name {
  font-size: 10px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.p-group {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.p-group-title {
  font-size: 13px;
  font-weight: 700;
  text-align: center;
}

.p-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.p-card {
  background: var(--el-color-white);
  border-radius: 10px;
  overflow: hidden;
}

.p-card-img {
  height: 76px;
  background: var(--cs-preview-brand-soft);
  color: var(--cs-preview-brand);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  font-weight: 600;
}

.p-card-body {
  padding: 8px;
}

.p-card-name {
  font-size: 11px;
  font-weight: 600;
}

.p-card-price {
  margin-top: 4px;
  font-size: 12px;
  font-weight: 700;
  color: var(--cs-preview-brand);
}

.p-empty-card {
  grid-column: 1 / -1;
  background: var(--el-color-white);
  border-radius: 10px;
  padding: 16px;
  text-align: center;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
</style>
