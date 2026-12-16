<script setup lang="ts">
import { showConfirmDialog, showSuccessToast } from 'vant'
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { customerApi, type Customer } from '@/api/customer'
import { memberApi } from '@/api/member'
import type { MallMemberRsp } from '@/types/member'
import { clearToken, isLoggedIn } from '@/api/session'
import ShopTabbar from '@/components/ShopTabbar.vue'
import { formatPoints } from '@/utils/points'

// 个人中心（原型 08）：资料卡、本店积分、地址入口；订单、优惠券入口先占位，由后续功能接上。
const props = defineProps<{ shopCode: string }>()
const router = useRouter()
const api = computed(() => customerApi(props.shopCode))

const customer = ref<Customer | null>(null)
const addressCount = ref<number | null>(null)
/** 本店会员信息；undefined = 未加载，null = 还不是本店会员 */
const member = ref<MallMemberRsp | null | undefined>(undefined)
const loggedIn = computed(() => isLoggedIn())

const editing = ref(false)
const nickname = ref('')
const nicknameMessage = ref('')
const saving = ref(false)

import type { MallOrderTab } from '@/types/order'

const orderEntries: { text: string; icon: string; tab?: MallOrderTab }[] = [
  { text: '待支付', icon: 'balance-list-o', tab: 'PENDING_PAY' },
  { text: '待发货', icon: 'gift-o', tab: 'PENDING_SHIP' },
  { text: '待收货', icon: 'logistics', tab: 'PENDING_RECEIVE' },
  { text: '待自提', icon: 'shop-o', tab: 'PENDING_PICKUP' },
  { text: '退款/售后', icon: 'after-sale' },
]

async function load() {
  customer.value = null
  addressCount.value = null
  member.value = undefined
  if (!loggedIn.value) return
  // 401 时请求层会清掉 token 并跳到登录页
  const [me, addresses, myMember] = await Promise.all([
    api.value.me(),
    api.value.addresses(),
    memberApi(props.shopCode).member(),
  ])
  customer.value = me
  addressCount.value = addresses.length
  member.value = myMember
}

watch([() => props.shopCode, loggedIn], () => void load().catch(() => undefined), { immediate: true })

function toLogin() {
  void router.push({ name: 'login', params: { shopCode: props.shopCode }, query: { redirect: `/s/${props.shopCode}/me` } })
}

function toAddresses() {
  void router.push({ name: 'address-list', params: { shopCode: props.shopCode } })
}

function toPoints() {
  if (!loggedIn.value) {
    toLogin()
    return
  }
  void router.push({ name: 'points-ledger', params: { shopCode: props.shopCode } })
}

function toCoupons() {
  if (!loggedIn.value) {
    toLogin()
    return
  }
  void router.push({ name: 'my-coupons', params: { shopCode: props.shopCode } })
}

function toCouponCenter() {
  void router.push({ name: 'coupon-center', params: { shopCode: props.shopCode } })
}

const pointsText = computed(() => {
  if (member.value === undefined) return '--'
  return formatPoints(member.value?.pointsBalance ?? 0)
})

const pointsCellValue = computed(() => {
  if (!loggedIn.value) return '登录后查看'
  if (member.value === undefined) return ''
  return member.value ? `${formatPoints(member.value.pointsBalance)} 积分 · 下单可抵扣` : '暂无积分'
})

function toOrders(tab: MallOrderTab = 'ALL') {
  if (!loggedIn.value) {
    toLogin()
    return
  }
  void router.push({
    name: 'order-list',
    params: { shopCode: props.shopCode },
    query: tab === 'ALL' ? {} : { tab },
  })
}

function handleOrderEntry(entry: { tab?: MallOrderTab }) {
  if (!entry.tab) {
    void router.push({ name: 'after-sale-list', params: { shopCode: props.shopCode } })
    return
  }
  toOrders(entry.tab)
}

function openEdit() {
  if (!customer.value) return
  nickname.value = customer.value.nickname
  nicknameMessage.value = ''
  editing.value = true
}

async function saveNickname() {
  const value = nickname.value.trim()
  if (!value) {
    nicknameMessage.value = '请输入昵称'
    return
  }
  if (!customer.value || saving.value) return
  saving.value = true
  try {
    customer.value = await api.value.updateMe(value, customer.value.avatarKey)
    editing.value = false
    showSuccessToast('已保存')
  } catch {
    // 请求层已提示
  } finally {
    saving.value = false
  }
}

async function logout() {
  try {
    await showConfirmDialog({ title: '退出登录', message: '确定要退出当前账号吗？' })
  } catch {
    return
  }
  clearToken()
}
</script>

<template>
  <div class="page">
    <header class="header" data-name="Member Header">
      <div class="avatar"><van-icon name="user" /></div>
      <div v-if="customer" class="who">
        <div class="name-line">
          <span class="name">{{ customer.nickname }}</span>
          <span v-if="member" class="member-tag">本店会员</span>
        </div>
        <div class="phone">{{ customer.phone }} · 平台通用账号</div>
      </div>
      <div v-else-if="loggedIn" class="who">
        <div class="name">加载中…</div>
      </div>
      <button v-else class="bare who login" type="button" @click="toLogin">
        <span class="name">登录 / 注册</span>
        <span class="phone">登录后查看订单、地址和优惠</span>
      </button>
      <button v-if="customer" class="bare setting" type="button" aria-label="修改资料" @click="openEdit">
        <van-icon name="setting-o" />
      </button>
    </header>

    <main class="main">
      <section class="assets" data-name="Member Assets">
        <button class="bare asset" type="button" data-name="My Points" @click="toPoints">
          <span class="num">{{ pointsText }}</span>
          <span class="label">我的积分</span>
        </button>
        <button class="bare asset" type="button" data-name="My Coupons" @click="toCoupons">
          <span class="num">{{ loggedIn ? '查看' : '--' }}</span>
          <span class="label">优惠券</span>
        </button>
        <button class="bare asset" type="button" @click="loggedIn ? toAddresses() : toLogin()">
          <span class="num">{{ addressCount ?? '--' }}</span>
          <span class="label">收货地址</span>
        </button>
      </section>

      <section class="card" data-name="My Orders Card">
        <div class="card-head">
          <span class="card-title">我的订单</span>
          <button class="bare more" type="button" @click="toOrders('ALL')">全部订单 <van-icon name="arrow" /></button>
        </div>
        <div class="orders">
          <button v-for="entry in orderEntries" :key="entry.text" class="bare order" type="button" @click="handleOrderEntry(entry)">
            <van-icon :name="entry.icon" class="order-icon" />
            <span>{{ entry.text }}</span>
          </button>
        </div>
      </section>

      <van-cell-group inset class="cells" data-name="Profile Menu List">
        <van-cell
          title="收货地址管理"
          is-link
          :value="addressCount === null ? '平台通用' : `平台通用 · ${addressCount}个地址`"
          @click="loggedIn ? toAddresses() : toLogin()"
        />
        <van-cell title="我的优惠券" is-link :value="loggedIn ? '查看可用券' : '登录后查看'" @click="toCoupons" />
        <van-cell title="领券中心" is-link value="领好券享优惠" @click="toCouponCenter" />
        <van-cell title="积分明细" is-link :value="pointsCellValue" @click="toPoints" />
      </van-cell-group>

      <div v-if="loggedIn" class="logout">
        <van-button block round @click="logout">退出登录</van-button>
      </div>
    </main>

    <ShopTabbar :shop-code="shopCode" active="me" />

    <van-dialog
      v-model:show="editing"
      title="修改昵称"
      show-cancel-button
      :before-close="(action: string) => (action === 'confirm' ? saveNickname().then(() => !editing) : true)"
    >
      <van-field
        v-model="nickname"
        class="nickname"
        maxlength="20"
        show-word-limit
        placeholder="请输入昵称"
        :error-message="nicknameMessage"
        @update:model-value="nicknameMessage = ''"
      />
    </van-dialog>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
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
.header {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 24px 16px 44px;
  color: var(--on-brand);
  background: var(--brand-header-gradient);
}
.avatar {
  flex: none;
  width: 52px;
  height: 52px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 28px;
  color: var(--brand);
  background: var(--card);
}
.who {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  color: var(--on-brand);
}
.name {
  font-size: 18px;
  font-weight: 700;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.name-line {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.member-tag {
  flex: none;
  padding: 2px 8px;
  border-radius: 10px;
  font-size: 11px;
  font-weight: 600;
  color: var(--text);
  background: var(--gold);
}
.phone {
  font-size: 12px;
  opacity: 0.9;
}
.setting {
  flex: none;
  width: 44px;
  height: 44px;
  margin-right: -10px;
  font-size: 20px;
  color: var(--on-brand);
  text-align: center;
}
.main {
  margin-top: -26px;
  padding: 0 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.assets {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  padding: 14px 8px;
  border-radius: 12px;
  background: var(--card);
}
.asset {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  border-right: 1px solid var(--bg);
}
.asset:last-child {
  border-right: 0;
}
.num {
  font-size: 18px;
  font-weight: 700;
  color: var(--text);
}
.label {
  font-size: 11px;
  color: var(--text2);
}
.card {
  padding: 14px;
  border-radius: 12px;
  background: var(--card);
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}
.card-title {
  font-size: 15px;
  font-weight: 700;
  color: var(--text);
}
.more {
  font-size: 12px;
  color: var(--sub);
}
.orders {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
}
.order {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: var(--text2);
}
.order-icon {
  font-size: 24px;
  color: var(--text);
}
.cells {
  margin: 0;
  border-radius: 12px;
}
.logout {
  margin-top: 6px;
}
.nickname {
  margin: 8px 0;
}
</style>
