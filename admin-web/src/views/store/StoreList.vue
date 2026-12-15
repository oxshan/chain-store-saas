<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { storeApi } from '@/api/store'
import AmapLocationPicker from '@/components/AmapLocationPicker.vue'
import { useMerchantContextStore } from '@/stores/useMerchantContextStore'
import type {
  LocationItem,
  LocationStatus,
  LocationType,
  PickupBlackout,
  PickupSlotRuleInput,
  ProductSyncMode,
  RegionItem,
} from '@/types/store'
import {
  WEEKDAY_OPTIONS,
  buildUniformBusinessHours,
  formatBusinessHoursSummary,
  formatFullAddress,
  shortTime,
  validatePickupRules,
} from './store'

const props = withDefaults(defineProps<{ mode?: LocationType }>(), { mode: 'STORE' })

const contextStore = useMerchantContextStore()

const isWarehouseMode = computed(() => props.mode === 'WAREHOUSE')
const pageTitle = computed(() => (isWarehouseMode.value ? '仓库管理' : '门店列表'))
const isSingleMode = computed(() => contextStore.context?.merchant.businessMode === 'SINGLE')
const canEditStore = computed(() => contextStore.can('store:edit'))
const canEditPickup = computed(() => contextStore.can('store:pickup-settings'))

const loading = ref(false)
const locations = ref<LocationItem[]>([])
const filterStatus = ref<LocationStatus | ''>('')
const filterKeyword = ref('')

// 编辑抽屉状态
const drawerVisible = ref(false)
const savingBase = ref(false)
const editingId = ref<string | null>(null)
const editingHqWarehouse = ref(false)
const editingType = ref<LocationType>('STORE')

const form = reactive({
  name: '',
  code: '',
  phone: '',
  provinceCode: '' as string,
  cityCode: '' as string,
  districtCode: '' as string,
  address: '',
  lat: null as number | null,
  lng: null as number | null,
  openTime: '09:00',
  closeTime: '21:30',
  pickupEnabled: true,
  productSyncMode: 'AUTO' as ProductSyncMode,
})

// 省市区级联选项
const provinces = ref<RegionItem[]>([])
const cities = ref<RegionItem[]>([])
const districts = ref<RegionItem[]>([])

// 自提时段规则与不可预约日期
const pickupLoading = ref(false)
const savingRules = ref(false)
const pickupRules = ref<PickupSlotRuleInput[]>([])
const blackouts = ref<PickupBlackout[]>([])
const newBlackoutDate = ref('')
const newBlackoutReason = ref('')
const addingBlackout = ref(false)

const fullAddressPreview = computed(() => {
  const p = provinces.value.find((r) => r.code === form.provinceCode)?.name ?? ''
  const c = cities.value.find((r) => r.code === form.cityCode)?.name ?? ''
  const d = districts.value.find((r) => r.code === form.districtCode)?.name ?? ''
  return [p, c, d, form.address].filter(Boolean).join('')
})

async function loadLocations() {
  loading.value = true
  try {
    locations.value = await storeApi.list({
      type: props.mode,
      status: filterStatus.value || undefined,
      keyword: filterKeyword.value.trim() || undefined,
    })
  } finally {
    loading.value = false
  }
}

async function ensureProvinces() {
  if (provinces.value.length === 0) {
    provinces.value = await storeApi.listRegions()
  }
}

async function onProvinceChange(code: string) {
  form.cityCode = ''
  form.districtCode = ''
  cities.value = []
  districts.value = []
  if (code) {
    cities.value = await storeApi.listRegions(code)
  }
}

async function onCityChange(code: string) {
  form.districtCode = ''
  districts.value = []
  if (code) {
    const selectedCity = cities.value.find((c) => c.code === code)
    if (selectedCity && !selectedCity.leaf) {
      districts.value = await storeApi.listRegions(code)
    }
  }
}

async function openCreate() {
  await ensureProvinces()
  editingId.value = null
  editingHqWarehouse.value = false
  editingType.value = props.mode
  form.name = ''
  form.code = ''
  form.phone = ''
  form.provinceCode = ''
  form.cityCode = ''
  form.districtCode = ''
  form.address = ''
  form.lat = null
  form.lng = null
  form.openTime = '09:00'
  form.closeTime = '21:30'
  form.pickupEnabled = props.mode === 'STORE'
  form.productSyncMode = 'AUTO'
  cities.value = []
  districts.value = []
  pickupRules.value = []
  blackouts.value = []
  drawerVisible.value = true
}

async function openEdit(item: LocationItem) {
  await ensureProvinces()
  editingId.value = item.id
  editingHqWarehouse.value = item.hqWarehouse
  editingType.value = item.type
  form.name = item.name
  form.code = item.code
  form.phone = item.phone ?? ''
  form.provinceCode = item.provinceCode ?? ''
  form.cityCode = item.cityCode ?? ''
  form.districtCode = item.districtCode ?? ''
  form.address = item.address ?? ''
  form.lat = item.lat
  form.lng = item.lng
  const firstHours = item.businessHours[0]
  form.openTime = firstHours ? shortTime(firstHours.open) : '09:00'
  form.closeTime = firstHours ? shortTime(firstHours.close) : '21:30'
  form.pickupEnabled = item.pickupEnabled
  form.productSyncMode = item.productSyncMode ?? 'AUTO'

  cities.value = form.provinceCode ? await storeApi.listRegions(form.provinceCode) : []
  if (form.cityCode) {
    const city = cities.value.find((c) => c.code === form.cityCode)
    districts.value = city && !city.leaf ? await storeApi.listRegions(form.cityCode) : []
  } else {
    districts.value = []
  }

  drawerVisible.value = true
  if (item.type === 'STORE') {
    await loadPickupConfig(item.id)
  }
}

async function loadPickupConfig(locationId: string) {
  pickupLoading.value = true
  try {
    const [rules, blackoutList] = await Promise.all([
      storeApi.listPickupSlotRules(locationId),
      storeApi.listPickupBlackouts(locationId),
    ])
    pickupRules.value = rules.map((r) => ({
      weekdays: [...r.weekdays],
      startTime: shortTime(r.startTime),
      endTime: shortTime(r.endTime),
      slotMinutes: r.slotMinutes,
      capacityPerSlot: r.capacityPerSlot,
    }))
    blackouts.value = blackoutList
  } finally {
    pickupLoading.value = false
  }
}

async function submitBase() {
  if (!form.name.trim()) {
    ElMessage.warning('请填写名称')
    return
  }
  if (!form.code.trim()) {
    ElMessage.warning('请填写编码')
    return
  }
  if (form.closeTime <= form.openTime) {
    ElMessage.warning('营业结束时间必须晚于开始时间')
    return
  }

  const businessHours =
    editingType.value === 'STORE' ? buildUniformBusinessHours(form.openTime, form.closeTime) : undefined

  const commonPayload = {
    name: form.name.trim(),
    code: form.code.trim(),
    phone: form.phone.trim() || null,
    provinceCode: form.provinceCode || null,
    cityCode: form.cityCode || null,
    districtCode: form.districtCode || null,
    address: form.address.trim() || null,
    lat: form.lat,
    lng: form.lng,
    businessHours,
    pickupEnabled: editingType.value === 'STORE' ? form.pickupEnabled : false,
    productSyncMode: form.productSyncMode,
  }

  savingBase.value = true
  try {
    if (editingId.value) {
      await storeApi.update(editingId.value, commonPayload)
      ElMessage.success('门店信息已保存')
    } else {
      const created = await storeApi.create({
        type: editingType.value,
        ...commonPayload,
      })
      editingId.value = created.id
      ElMessage.success(isWarehouseMode.value ? '仓库已创建' : '门店已创建，可继续配置自提时段')
    }
    await loadLocations()
  } finally {
    savingBase.value = false
  }
}

function addPickupRule() {
  pickupRules.value.push({
    weekdays: [1, 2, 3, 4, 5, 6, 7],
    startTime: '10:00',
    endTime: '21:00',
    slotMinutes: 60,
    capacityPerSlot: 10,
  })
}

function removePickupRule(index: number) {
  pickupRules.value.splice(index, 1)
}

async function savePickupRules() {
  if (!editingId.value) return
  const err = validatePickupRules(pickupRules.value)
  if (err) {
    ElMessage.warning(err)
    return
  }
  savingRules.value = true
  try {
    const saved = await storeApi.savePickupSlotRules(editingId.value, pickupRules.value)
    pickupRules.value = saved.map((r) => ({
      weekdays: [...r.weekdays],
      startTime: shortTime(r.startTime),
      endTime: shortTime(r.endTime),
      slotMinutes: r.slotMinutes,
      capacityPerSlot: r.capacityPerSlot,
    }))
    ElMessage.success('自提时段规则已保存')
  } finally {
    savingRules.value = false
  }
}

async function addBlackout() {
  if (!editingId.value) return
  if (!newBlackoutDate.value) {
    ElMessage.warning('请选择不可预约日期')
    return
  }
  addingBlackout.value = true
  try {
    const created = await storeApi.createPickupBlackout(editingId.value, {
      blackoutDate: newBlackoutDate.value,
      reason: newBlackoutReason.value.trim() || undefined,
    })
    blackouts.value = [...blackouts.value, created].sort((a, b) => a.blackoutDate.localeCompare(b.blackoutDate))
    newBlackoutDate.value = ''
    newBlackoutReason.value = ''
    ElMessage.success('已添加不可预约日期')
  } finally {
    addingBlackout.value = false
  }
}

async function removeBlackout(blackoutId: string) {
  if (!editingId.value) return
  await storeApi.deletePickupBlackout(editingId.value, blackoutId)
  blackouts.value = blackouts.value.filter((b) => b.id !== blackoutId)
  ElMessage.success('已移除不可预约日期')
}

async function toggleStatus(item: LocationItem) {
  const next: LocationStatus = item.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  const actionLabel = next === 'DISABLED' ? '停用' : '启用'
  await ElMessageBox.confirm(
    next === 'DISABLED'
      ? `停用「${item.name}」后，C 端将无法选择该门店自提或下单，确认停用？`
      : `确认重新启用「${item.name}」？`,
    `${actionLabel}确认`,
    { type: 'warning' },
  )
  await storeApi.updateStatus(item.id, next)
  ElMessage.success(`已${actionLabel}「${item.name}」`)
  await loadLocations()
}

watch(
  () => props.mode,
  () => {
    drawerVisible.value = false
    void loadLocations()
  },
)

onMounted(() => {
  void loadLocations()
})
</script>

<template>
  <div class="store-page">
    <el-card shadow="never" class="list-card">
      <template #header>
        <div class="card-header">
          <div>
            <span class="card-title">{{ pageTitle }}（{{ locations.length }}）</span>
          </div>
          <div class="header-actions">
            <el-button
              v-if="canEditStore && !isSingleMode"
              type="primary"
              @click="openCreate"
            >
              + {{ isWarehouseMode ? '新增仓库' : '新增门店' }}
            </el-button>
          </div>
        </div>
      </template>

      <el-alert
        v-if="isSingleMode"
        type="info"
        :closable="false"
        show-icon
        class="single-tip"
        :title="
          isWarehouseMode
            ? '单店模式无需独立仓库，唯一门店即发货点；如需多门店与总部仓，请联系平台升级为连锁模式。'
            : '单店模式仅支持 1 家门店；如需新增更多门店，请联系平台升级为连锁模式。'
        "
      />

      <div class="filter-bar">
        <el-input
          v-model="filterKeyword"
          placeholder="搜索名称、编码或地址"
          clearable
          class="keyword-input"
          @keyup.enter="loadLocations"
          @clear="loadLocations"
        />
        <el-select v-model="filterStatus" placeholder="全部状态" clearable class="status-select" @change="loadLocations">
          <el-option label="营业中" value="ACTIVE" />
          <el-option label="已停用" value="DISABLED" />
        </el-select>
        <el-button @click="loadLocations">查询</el-button>
      </div>

      <el-table v-loading="loading" :data="locations" empty-text="暂无数据">
        <el-table-column label="名称与地址" min-width="260">
          <template #default="{ row }">
            <div class="name-line">
              <span class="store-name">{{ row.name }}</span>
              <el-tag size="small" type="info">{{ row.code }}</el-tag>
              <el-tag v-if="row.hqWarehouse" size="small" type="warning">总部仓</el-tag>
            </div>
            <div class="sub-line">
              {{ formatFullAddress(row) }}
              <span v-if="row.phone"> · {{ row.phone }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column v-if="!isWarehouseMode" label="营业时间" width="160">
          <template #default="{ row }">
            {{ formatBusinessHoursSummary(row.businessHours) }}
          </template>
        </el-table-column>

        <el-table-column label="履约能力" width="140">
          <template #default="{ row }">
            <el-tag v-if="row.type === 'WAREHOUSE'" size="small" type="info">仅发货（不对顾客开放）</el-tag>
            <el-tag v-else-if="row.pickupEnabled" size="small" type="success">支持到店自提</el-tag>
            <el-tag v-else size="small" type="info">未开启自提</el-tag>
          </template>
        </el-table-column>

        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">
              {{ row.status === 'ACTIVE' ? '营业中' : '已停用' }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">
              {{ canEditStore ? '编辑' : '查看 / 自提时段' }}
            </el-button>
            <el-button
              v-if="canEditStore && !row.hqWarehouse"
              link
              :type="row.status === 'ACTIVE' ? 'danger' : 'success'"
              @click="toggleStatus(row)"
            >
              {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-drawer
      v-model="drawerVisible"
      :title="editingId ? `编辑${editingType === 'WAREHOUSE' ? '仓库' : '门店'} · ${form.name}` : `新增${isWarehouseMode ? '仓库' : '门店'}`"
      size="620px"
      destroy-on-close
    >
      <el-form label-position="top">
        <div class="two-col">
          <el-form-item label="名称" required>
            <el-input v-model="form.name" :disabled="!canEditStore" maxlength="64" placeholder="如 静安寺烘焙坊" />
          </el-form-item>
          <el-form-item label="编码（商户内唯一）" required>
            <el-input v-model="form.code" :disabled="!canEditStore" maxlength="32" placeholder="如 S001" />
          </el-form-item>
        </div>

        <div class="two-col">
          <el-form-item label="联系电话">
            <el-input v-model="form.phone" :disabled="!canEditStore" maxlength="20" placeholder="如 021-62881001" />
          </el-form-item>
          <el-form-item v-if="editingType === 'STORE'" label="营业时间（每日）">
            <div class="time-range">
              <el-time-select
                v-model="form.openTime"
                :disabled="!canEditStore"
                start="00:00"
                step="00:30"
                end="23:30"
                placeholder="开始"
              />
              <span>-</span>
              <el-time-select
                v-model="form.closeTime"
                :disabled="!canEditStore"
                start="00:30"
                step="00:30"
                end="23:30"
                placeholder="结束"
              />
            </div>
          </el-form-item>
        </div>

        <el-form-item label="所在地区">
          <div class="region-row">
            <el-select
              v-model="form.provinceCode"
              :disabled="!canEditStore"
              placeholder="省"
              clearable
              @change="onProvinceChange"
            >
              <el-option v-for="p in provinces" :key="p.code" :label="p.name" :value="p.code" />
            </el-select>
            <el-select
              v-model="form.cityCode"
              :disabled="!canEditStore || cities.length === 0"
              placeholder="市"
              clearable
              @change="onCityChange"
            >
              <el-option v-for="c in cities" :key="c.code" :label="c.name" :value="c.code" />
            </el-select>
            <el-select
              v-model="form.districtCode"
              :disabled="!canEditStore || districts.length === 0"
              placeholder="区 / 县"
              clearable
            >
              <el-option v-for="d in districts" :key="d.code" :label="d.name" :value="d.code" />
            </el-select>
          </div>
        </el-form-item>

        <el-form-item label="详细地址">
          <el-input v-model="form.address" :disabled="!canEditStore" maxlength="255" placeholder="街道、门牌号" />
        </el-form-item>

        <el-form-item label="地图选点与坐标（lat / lng）">
          <AmapLocationPicker
            v-model:lat="form.lat"
            v-model:lng="form.lng"
            :address-text="fullAddressPreview"
            :disabled="!canEditStore"
          />
        </el-form-item>

        <div v-if="editingType === 'STORE'" class="switch-row">
          <div>
            <div class="switch-title">开启到店自提</div>
            <div class="switch-desc">关闭后顾客无法在 C 端选择本店自提核销</div>
          </div>
          <el-switch v-model="form.pickupEnabled" :disabled="!canEditStore" />
        </div>

        <el-form-item v-if="!isSingleMode" label="商品同步方式">
          <el-radio-group v-model="form.productSyncMode" :disabled="!canEditStore">
            <el-radio value="AUTO">自动同步总部变更</el-radio>
            <el-radio value="MANUAL">门店确认后同步</el-radio>
          </el-radio-group>
        </el-form-item>

        <div v-if="canEditStore" class="section-footer">
          <el-button type="primary" :loading="savingBase" @click="submitBase">
            {{ editingId ? '保存基本信息' : '创建' }}
          </el-button>
        </div>
      </el-form>

      <template v-if="editingId && editingType === 'STORE'">
        <el-divider />

        <div v-loading="pickupLoading" class="pickup-section">
          <div class="section-head">
            <span class="section-title">自提时段规则</span>
            <el-button v-if="canEditPickup" link type="primary" @click="addPickupRule">+ 添加规则</el-button>
          </div>

          <div v-if="pickupRules.length === 0" class="empty-tip">暂未配置自提时段规则，顾客将无法预约自提时间</div>

          <div v-for="(rule, idx) in pickupRules" :key="idx" class="rule-card">
            <div class="rule-weekdays">
              <el-checkbox-group v-model="rule.weekdays" :disabled="!canEditPickup" size="small">
                <el-checkbox-button v-for="w in WEEKDAY_OPTIONS" :key="w.value" :value="w.value">
                  {{ w.label }}
                </el-checkbox-button>
              </el-checkbox-group>
              <el-button v-if="canEditPickup" link type="danger" @click="removePickupRule(idx)">删除</el-button>
            </div>
            <div class="rule-fields">
              <el-time-select
                v-model="rule.startTime"
                :disabled="!canEditPickup"
                start="00:00"
                step="00:30"
                end="23:30"
                placeholder="开始"
                class="rule-time"
              />
              <span>-</span>
              <el-time-select
                v-model="rule.endTime"
                :disabled="!canEditPickup"
                start="00:30"
                step="00:30"
                end="23:30"
                placeholder="结束"
                class="rule-time"
              />
              <el-input-number
                v-model="rule.slotMinutes"
                :disabled="!canEditPickup"
                :min="15"
                :max="480"
                :step="15"
                controls-position="right"
                class="rule-num"
              />
              <span class="unit">分钟/段</span>
              <el-input-number
                v-model="rule.capacityPerSlot"
                :disabled="!canEditPickup"
                :min="1"
                :max="10000"
                controls-position="right"
                class="rule-num"
              />
              <span class="unit">单/段</span>
            </div>
          </div>

          <div v-if="canEditPickup" class="section-footer">
            <el-button type="primary" plain :loading="savingRules" @click="savePickupRules">保存自提时段规则</el-button>
          </div>

          <el-divider />

          <div class="section-head">
            <span class="section-title">不可预约日期（店休日 / 设备维护）</span>
          </div>

          <div class="blackout-tags">
            <el-tag
              v-for="b in blackouts"
              :key="b.id"
              type="danger"
              effect="light"
              :closable="canEditPickup"
              @close="removeBlackout(b.id)"
            >
              {{ b.blackoutDate }}{{ b.reason ? ` ${b.reason}` : '' }}
            </el-tag>
            <span v-if="blackouts.length === 0" class="empty-tip">暂无不可预约日期</span>
          </div>

          <div v-if="canEditPickup" class="blackout-add">
            <el-date-picker
              v-model="newBlackoutDate"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="选择日期"
              class="blackout-date"
            />
            <el-input v-model="newBlackoutReason" maxlength="128" placeholder="原因（选填，如元旦店休）" class="blackout-reason" />
            <el-button :loading="addingBlackout" @click="addBlackout">+ 添加日期</el-button>
          </div>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.store-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-title {
  font-size: 16px;
  font-weight: 600;
}

.single-tip {
  margin-bottom: 16px;
}

.filter-bar {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}

.keyword-input {
  width: 260px;
}

.status-select {
  width: 140px;
}

.name-line {
  display: flex;
  align-items: center;
  gap: 8px;
}

.store-name {
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.sub-line {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.time-range {
  display: flex;
  align-items: center;
  gap: 6px;
}

.region-row {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr;
  gap: 8px;
  width: 100%;
}

.switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  margin-bottom: 16px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
}

.switch-title {
  font-size: 14px;
  font-weight: 500;
}

.switch-desc {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.section-title {
  font-size: 14px;
  font-weight: 600;
}

.section-footer {
  display: flex;
  justify-content: flex-end;
  margin-top: 8px;
}

.empty-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 10px;
}

.rule-card {
  padding: 10px 12px;
  margin-bottom: 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rule-weekdays {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.rule-fields {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.rule-time {
  width: 106px;
}

.rule-num {
  width: 92px;
}

.unit {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.blackout-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}

.blackout-add {
  display: flex;
  gap: 8px;
  align-items: center;
}

.blackout-date {
  width: 150px;
}

.blackout-reason {
  flex: 1;
}
</style>
