<script setup lang="ts">
import { showConfirmDialog, showSuccessToast } from 'vant'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { customerApi, type Address } from '@/api/customer'
import { fullAddressText } from '@/utils/address'

// 收货地址列表：地址跟着账号走，在所有店铺通用。
const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const api = computed(() => customerApi(props.shopCode))

const addresses = ref<Address[]>([])
const loading = ref(true)
const failed = ref(false)
const busyId = ref<string | null>(null)

async function load() {
  loading.value = true
  failed.value = false
  try {
    addresses.value = await api.value.addresses()
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

onMounted(load)

function back() {
  void router.replace({ name: 'profile', params: { shopCode: props.shopCode } })
}

function add() {
  void router.push({ name: 'address-new', params: { shopCode: props.shopCode } })
}

function edit(address: Address) {
  void router.push({ name: 'address-edit', params: { shopCode: props.shopCode, id: address.id } })
}

async function setDefault(address: Address) {
  if (address.isDefault || busyId.value) return
  busyId.value = address.id
  try {
    await api.value.setDefaultAddress(address.id)
    await load()
  } catch {
    // 请求层已提示
  } finally {
    busyId.value = null
  }
}

async function remove(address: Address) {
  if (busyId.value) return
  try {
    await showConfirmDialog({ title: '删除地址', message: `确定删除「${address.receiverName}」的收货地址吗？` })
  } catch {
    return
  }
  busyId.value = address.id
  try {
    await api.value.deleteAddress(address.id)
    showSuccessToast('已删除')
    await load()
  } catch {
    // 请求层已提示
  } finally {
    busyId.value = null
  }
}
</script>

<template>
  <div class="page">
    <van-nav-bar title="收货地址" left-arrow fixed placeholder @click-left="back" />

    <div v-if="loading && addresses.length === 0" class="state"><van-loading>加载中…</van-loading></div>
    <van-empty v-else-if="failed" image="network" description="加载失败">
      <van-button round type="primary" size="small" @click="load">重试</van-button>
    </van-empty>
    <van-empty v-else-if="addresses.length === 0" description="还没有收货地址" />

    <ul v-else class="list">
      <li v-for="address in addresses" :key="address.id" class="item" data-name="Address Item">
        <button class="bare body" type="button" @click="edit(address)">
          <span class="line">
            <span class="name">{{ address.receiverName }}</span>
            <span class="phone">{{ address.receiverPhone }}</span>
            <van-tag v-if="address.isDefault" class="tag" type="primary" round>默认</van-tag>
          </span>
          <span class="detail">{{ fullAddressText(address) }}</span>
        </button>
        <div class="ops">
          <van-checkbox
            :model-value="address.isDefault"
            :disabled="busyId !== null"
            icon-size="16px"
            @click="setDefault(address)"
          >
            {{ address.isDefault ? '默认地址' : '设为默认' }}
          </van-checkbox>
          <span class="grow" />
          <button class="bare op" type="button" @click="edit(address)"><van-icon name="edit" /> 编辑</button>
          <button class="bare op" type="button" :disabled="busyId !== null" @click="remove(address)">
            <van-icon name="delete-o" /> 删除
          </button>
        </div>
      </li>
    </ul>

    <div class="footer">
      <van-button round block type="primary" icon="plus" @click="add">新增收货地址</van-button>
    </div>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  padding-bottom: calc(76px + env(safe-area-inset-bottom));
  background: var(--bg);
}
/* 原生按钮去掉默认样式。用类而不是标签选择器：scoped 样式会作用到子组件（van-button）的根元素上 */
.bare {
  font: inherit;
  color: inherit;
  background: none;
  border: 0;
  padding: 0;
  text-align: inherit;
  cursor: pointer;
}
.state {
  display: flex;
  justify-content: center;
  padding: 80px 0;
}
.list {
  margin: 0;
  padding: 12px;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.item {
  border-radius: 12px;
  background: var(--card);
}
.body {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
  padding: 14px 14px 12px;
}
.line {
  display: flex;
  align-items: center;
  gap: 8px;
}
.name {
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.phone {
  flex: none;
  font-size: 14px;
  color: var(--text2);
}
.tag {
  flex: none;
}
.detail {
  font-size: 13px;
  line-height: 1.5;
  color: var(--text2);
  word-break: break-all;
}
.ops {
  display: flex;
  align-items: center;
  gap: 16px;
  min-height: 44px;
  padding: 0 14px;
  border-top: 1px solid var(--bg);
  font-size: 13px;
  color: var(--text2);
}
.ops :deep(.van-checkbox__label) {
  font-size: 13px;
  color: var(--text2);
}
.grow {
  flex: 1;
}
.op {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  min-height: 44px;
}
.op:disabled {
  color: var(--strike);
}
.footer {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 12px 16px calc(12px + env(safe-area-inset-bottom));
  background: var(--card);
  border-top: 1px solid var(--line);
}
</style>
