<script setup lang="ts">
import { showSuccessToast } from 'vant'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useCheckoutStore } from '@/stores/useCheckoutStore'
import { customerApi, fetchRegions } from '@/api/customer'
import {
  emptyAddressForm,
  regionText,
  toAddressForm,
  toAddressInput,
  toRegionOptions,
  toRegionSelection,
  type RegionOption,
} from '@/utils/address'
import { phoneError } from '@/utils/validators'

// 新增 / 编辑收货地址。省市区用级联选择，逐级按需加载。
const props = defineProps<{ shopCode: string; id?: string }>()
const router = useRouter()
const route = useRoute()
const checkout = useCheckoutStore()
const api = computed(() => customerApi(props.shopCode))
const isEdit = computed(() => !!props.id)

const form = reactive(emptyAddressForm())
const errors = reactive({ receiverName: '', receiverPhone: '', region: '', detail: '' })
const loading = ref(false)
const notFound = ref(false)
const saving = ref(false)

const showRegion = ref(false)
const regionValue = ref('')
const regionOptions = ref<RegionOption[]>([])
const regionLabel = computed(() =>
  form.region
    ? regionText({ provinceName: form.region.provinceName, cityName: form.region.cityName, districtName: form.region.districtName })
    : '',
)

function back() {
  if (!isEdit.value && checkout.find(props.shopCode, route.query.checkout)) {
    router.back()
    return
  }
  void router.replace({ name: 'address-list', params: { shopCode: props.shopCode } })
}

onMounted(async () => {
  if (!props.id) return
  loading.value = true
  try {
    // 地址最多 20 个，没有单条查询接口，从列表里找
    const address = (await api.value.addresses()).find((item) => item.id === props.id)
    if (address) {
      Object.assign(form, toAddressForm(address))
    } else {
      notFound.value = true
    }
  } catch {
    notFound.value = true
  } finally {
    loading.value = false
  }
})

async function openRegion() {
  showRegion.value = true
  if (regionOptions.value.length === 0) {
    try {
      regionOptions.value = toRegionOptions(await fetchRegions())
    } catch {
      showRegion.value = false
    }
  }
}

interface CascaderEvent {
  value: string | number
  selectedOptions: RegionOption[]
  tabIndex: number
}

/** 选中一项后加载它的下级（children 为空数组表示还没加载）。 */
async function onRegionChange({ value, selectedOptions }: CascaderEvent) {
  const option = selectedOptions[selectedOptions.length - 1]
  if (!option?.children || option.children.length > 0) return
  try {
    const children = toRegionOptions(await fetchRegions(String(value)))
    if (children.length > 0) {
      option.children = children
    } else {
      // 数据里标了有下级但实际没有：当作末级
      delete option.children
      onRegionFinish({ value, selectedOptions, tabIndex: selectedOptions.length - 1 })
    }
  } catch {
    // 请求层已提示；保留空的下一级，用户可以重新点上一级再试
  }
}

function onRegionFinish({ selectedOptions }: CascaderEvent) {
  const selection = toRegionSelection(selectedOptions)
  if (!selection) return
  form.region = selection
  errors.region = ''
  showRegion.value = false
}

function validate(): boolean {
  errors.receiverName = form.receiverName.trim() ? '' : '请输入收货人'
  errors.receiverPhone = phoneError(form.receiverPhone)
  errors.region = form.region ? '' : '请选择所在地区'
  errors.detail = form.detail.trim() ? '' : '请输入详细地址'
  return !errors.receiverName && !errors.receiverPhone && !errors.region && !errors.detail
}

async function save() {
  if (saving.value || !validate()) return
  const input = toAddressInput(form)
  if (!input) return
  saving.value = true
  try {
    if (props.id) {
      await api.value.updateAddress(props.id, input)
    } else {
      await api.value.createAddress(input)
    }
    showSuccessToast('已保存')
    back()
  } catch {
    // 请求层已提示
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="page">
    <van-nav-bar :title="isEdit ? '编辑收货地址' : '新增收货地址'" left-arrow @click-left="back" />

    <div v-if="loading" class="state"><van-loading>加载中…</van-loading></div>
    <van-empty v-else-if="notFound" description="收货地址不存在">
      <van-button round type="primary" size="small" @click="back">返回地址列表</van-button>
    </van-empty>

    <van-form v-else class="form" @submit="save">
      <van-cell-group inset>
        <van-field
          v-model="form.receiverName"
          label="收货人"
          placeholder="请输入收货人姓名"
          maxlength="30"
          autocomplete="name"
          :error-message="errors.receiverName"
          @update:model-value="errors.receiverName = ''"
        />
        <van-field
          v-model.trim="form.receiverPhone"
          label="手机号"
          type="tel"
          maxlength="11"
          placeholder="请输入收货人手机号"
          autocomplete="tel"
          :error-message="errors.receiverPhone"
          @update:model-value="errors.receiverPhone = ''"
        />
        <van-field
          :model-value="regionLabel"
          label="所在地区"
          placeholder="请选择省 / 市 / 区"
          readonly
          is-link
          :error-message="errors.region"
          @click="openRegion"
        />
        <van-field
          v-model="form.detail"
          label="详细地址"
          type="textarea"
          rows="2"
          autosize
          maxlength="120"
          show-word-limit
          placeholder="街道、小区、楼栋、门牌号"
          :error-message="errors.detail"
          @update:model-value="errors.detail = ''"
        />
      </van-cell-group>
      <van-cell-group inset class="default">
        <van-cell title="设为默认地址" center>
          <template #right-icon><van-switch v-model="form.isDefault" /></template>
        </van-cell>
      </van-cell-group>
      <div class="actions">
        <van-button round block type="primary" native-type="submit" :loading="saving" loading-text="保存中">保存</van-button>
      </div>
    </van-form>

    <van-popup v-model:show="showRegion" round position="bottom" safe-area-inset-bottom>
      <van-cascader
        v-model="regionValue"
        title="请选择所在地区"
        :options="regionOptions"
        @close="showRegion = false"
        @change="onRegionChange"
        @finish="onRegionFinish"
      />
    </van-popup>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: var(--bg);
}
.state {
  display: flex;
  justify-content: center;
  padding: 80px 0;
}
.form {
  padding-top: 12px;
}
.default {
  margin-top: 12px;
}
.actions {
  margin: 24px 16px;
}
</style>
