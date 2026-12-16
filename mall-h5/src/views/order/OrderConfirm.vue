<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { customerApi } from '@/api/customer'
import { mallBrowseApi } from '@/api/mall'
import { useOrderLoad } from '@/composables/useOrderLoad'
import { useOrderSubmit } from '@/composables/useOrderSubmit'
import { useCheckoutStore } from '@/stores/useCheckoutStore'
import type { PickupSlotItem } from '@/types/store'
import { fullAddressText } from '@/utils/address'
import { fulfillmentNames } from '@/utils/cart'
import { formatDistance, isSafeExternalUrl } from '@/utils/mall'
import { supports, type Checkout, type Delivery, type OrderSource } from '@/utils/order'
import { shanghaiText, shanghaiTime, slotProblem, slotText } from '@/utils/pickup'
import CouponSheet from './CouponSheet.vue'
import PickupSheet from './PickupSheet.vue'

const props = defineProps<{ order: Checkout }>()
const { shop, source: original } = props.order
const { shopCode } = shop
const route = useRoute()
const router = useRouter()
const checkout = useCheckoutStore()
const modes = { EXPRESS: '快递配送', PICKUP: '到店自提' } as const
const storeId = ref(props.order.storeId)
const addressId = ref('')
const slot = ref<PickupSlotItem | null>(null)
const remark = ref('')
const sheet = ref<'stores' | 'addresses' | 'slots' | 'coupons' | null>(null)
const money = (fen: number) => `¥${(fen / 100).toFixed(2)}`

function enabled(source: OrderSource, mode: Delivery) {
  return supports(source.restriction, mode) && (mode === 'EXPRESS' ? shop.expressEnabled : shop.pickupEnabled)
}

function initialMode(source: OrderSource): Delivery {
  return enabled(source, 'EXPRESS') ? 'EXPRESS' : 'PICKUP'
}

const selection = shallowRef({ source: original, mode: initialMode(original) })
const source = computed(() => selection.value.source)
const mode = computed(() => selection.value.mode)
const available = computed(() => enabled(source.value, mode.value))
const pickup = computed(() => mode.value === 'PICKUP')
const { data: stores, loading: loadingStores, error: storeError, retry: reloadStores } = useOrderLoad(
  () => shopCode, (code, signal) => mallBrowseApi(code).listStores(undefined, signal),
)
const store = computed(() => stores.value?.find(item => item.id === storeId.value))
const pickupStores = computed(() => stores.value?.filter(item => item.pickupEnabled) ?? [])
const { data: addresses, loading: loadingAddresses, error: addressError, retry: reloadAddresses } = useOrderLoad(
  () => !pickup.value && available.value ? shopCode : null, (code, signal) => customerApi(code).addresses(signal),
)
const address = computed(() => addresses.value?.find(item => item.id === addressId.value) ??
  addresses.value?.find(item => item.isDefault) ?? addresses.value?.[0])
const {
  preview, loading, error, retry, couponId, points, phase, submitError, result, submit, retrySubmit,
} = useOrderSubmit(() => {
  if (!available.value || !store.value || !(pickup.value ? store.value.pickupEnabled : store.value.expressEnabled)) return null
  return { shopCode, source: source.value, mode: mode.value, storeId: store.value.id, address: address.value }
}, () => ({ buyerRemark: remark.value, slot: slot.value, businessHours: store.value?.businessHours }))
const locked = computed(() => ['submitting', 'unknown', 'created'].includes(phase.value))
onBeforeUnmount(() => {
  if (locked.value && checkout.current?.checkout === props.order) checkout.current = null
})
watch(result, (created) => {
  if (!created) return
  if (checkout.current?.checkout === props.order) checkout.current = null
  if (created.status === 'PAID') {
    void router.replace({
      name: 'order-pay-result',
      params: { shopCode, payOrderId: created.payOrderId },
      ...(created.payAmount === 0 ? { query: { zero: '1' } } : {}),
    })
  } else {
    void router.replace({
      name: 'order-pay',
      params: { shopCode, payOrderId: created.payOrderId },
    })
  }
})
const totals = computed(() => preview.value?.totals)
const earliest = computed(() => preview.value?.earliestPickupTime)
const earliestText = computed(() => earliest.value && shanghaiText(shanghaiTime(earliest.value)))
const coupon = computed(() => preview.value?.availableCoupons.find(item => item.memberCouponId === couponId.value))

watch([storeId, mode, source], () => { slot.value = null })
watch(slot, (value, _, cleanup) => {
  if (!value) return
  const start = shanghaiTime(`${value.date}T${value.start}`)
  let timer: ReturnType<typeof setTimeout>
  function expire() {
    const remaining = start - Date.now()
    if (remaining > 0) timer = setTimeout(expire, Math.min(remaining, 2147483647))
    else slot.value = null
  }
  expire()
  cleanup(() => clearTimeout(timer))
})
watch(preview, value => {
  sheet.value = null
  if (value && !locked.value) submitError.value = ''
  if (value && slot.value && (!value.earliestPickupTime ||
    slotProblem(slot.value, value.earliestPickupTime, store.value?.businessHours ?? []))) slot.value = null
})
watch([loading, error], () => {
  if (!locked.value && (loading.value || error.value)) submitError.value = ''
})

const canSubmit = computed(() => !!totals.value && !loading.value && !error.value &&
  !preview.value?.fulfillmentConflict && (pickup.value ? !!slot.value : !!address.value) &&
  (phase.value === 'idle' || phase.value === 'rejected' || phase.value === 'unknown'))

function confirm() {
  if (!canSubmit.value) return
  sheet.value = null
  if (phase.value === 'unknown') void retrySubmit()
  else void submit()
}

function chooseGroup(group: OrderSource) {
  selection.value = { source: group, mode: initialMode(group) }
}

function chooseSlot(value: PickupSlotItem) {
  sheet.value = null
  slot.value = value
  retry()
}
</script>

<template>
  <main v-if="result">
    <section role="status" class="receipt">
      <van-icon name="checked" size="42" class="accent" />
      <h2>{{ result.status === 'PAID' ? '零元订单已支付' : '订单已创建，待支付' }}</h2>
      <div>订单金额 <strong class="accent">{{ money(result.payAmount) }}</strong></div>
      <p>订单号 {{ result.payOrderNo }}</p>
      <small v-if="result.expiredAt">支付截止 {{ shanghaiText(shanghaiTime(result.expiredAt)) }}（北京时间）</small>
    </section>
  </main>
  <main v-else>
    <fieldset :disabled="locked" :inert="locked">
    <section class="delivery" :class="{ express: !pickup }">
      <nav>
        <button
          v-for="(label, key) in modes" :key="key" :disabled="!enabled(source, key)"
          :aria-pressed="mode === key" @click="selection = { source, mode: key }"
        >{{ label }}</button>
      </nav>
      <p v-if="!available" class="hint">当前店铺不支持该商品的履约方式</p>
      <p v-else-if="storeError" role="alert">{{ storeError }} <button @click="reloadStores">重新加载门店</button></p>
      <van-skeleton v-else-if="loadingStores" :row="2" />
      <template v-else-if="pickup">
        <button class="row location" :disabled="!pickupStores.length" @click="sheet = 'stores'">
          <span>
            <small>自提门店</small>
            <strong>{{ store?.pickupEnabled ? store.name : pickupStores.length ? '请选择自提门店' : '暂无可自提门店' }}</strong>
            <span v-if="store?.pickupEnabled" class="address">{{ store.address }}</span>
          </span>
          <van-icon name="arrow" />
        </button>
        <button class="row" :disabled="!earliestText" @click="sheet = 'slots'">
          <strong>取货时间</strong>
          <span class="accent">{{ slot ? `${slot.date.slice(5)} ${slotText(slot)}` : '请选择日期与时段' }} <van-icon name="arrow" /></span>
        </button>
        <p v-if="totals" class="hint"><van-icon name="clock-o" /> {{ earliestText ? `最早可取时间 ${earliestText}` : '暂无可取时间' }}</p>
      </template>
      <p v-else-if="!store?.expressEnabled" class="hint">当前门店不可配送，请返回重新选择门店</p>
      <p v-else-if="addressError" role="alert">{{ addressError }} <button @click="reloadAddresses">重新加载地址</button></p>
      <van-skeleton v-else-if="loadingAddresses" :row="2" />
      <button v-else-if="address" class="row location" @click="sheet = 'addresses'">
        <span>
          <strong>{{ address.receiverName }}</strong> {{ address.receiverPhone }}
          <van-tag v-if="address.isDefault" plain type="primary">默认</van-tag>
          <span class="address">{{ fullAddressText(address) }}</span>
        </span>
        <van-icon name="arrow" />
      </button>
      <router-link
        v-else class="row accent"
        :to="{ name: 'address-new', params: { shopCode }, query: { checkout: route.query.checkout } }"
      >请添加收货地址 <van-icon name="plus" /></router-link>
      <p v-if="!pickup && preview?.expectedShipDate" class="hint">预计 {{ preview.expectedShipDate }} 发货</p>
    </section>

    <section v-if="source !== original" class="row group">
      {{ fulfillmentNames[source.restriction] }}组 · 仅结算所选商品
      <button class="accent" @click="chooseGroup(original)">重新分组</button>
    </section>
    <section v-if="loading"><van-loading size="18" class="loader">正在计算订单金额</van-loading></section>
    <section v-else-if="error" role="alert">
      {{ error }}
      <div class="row">
        <button v-if="couponId" @click="couponId = undefined">不用券重算</button>
        <button v-if="points" @click="points = false">不用积分重算</button>
        <button @click="retry">重试</button>
      </div>
    </section>
    <section v-else-if="preview?.choices.length">
      <h3>请选择一组先结算</h3>
      <small v-if="source.kind === 'cart'">其余商品仍保留在购物车</small>
      <button v-for="group in preview.choices" :key="group.restriction" class="row" @click="chooseGroup(group)">
        <span><b>{{ fulfillmentNames[group.restriction] }}</b><small>{{ group.lines.map(line => line.title).join('、') }}</small></span>
        <van-icon name="arrow" />
      </button>
    </section>
    <section v-else-if="preview && totals">
      <h3>{{ shop.name }} · {{ store?.name }}</h3>
      <div v-for="item in preview.lines" :key="item.itemIndex" class="row product">
        <img v-if="item.mainImageUrl && isSafeExternalUrl(item.mainImageUrl)" :src="item.mainImageUrl" alt="" />
        <van-icon v-else name="photo-o" size="26" />
        <span class="name">
          <strong>{{ item.title }}</strong>
          <small>{{ [item.specText, item.extras].filter(Boolean).join(' · ') }}</small>
        </span>
        <span v-if="item.amounts" class="amount">
          <b class="accent">{{ money(item.amounts.goodsAmount) }}</b>
          <small>×{{ item.qty }}</small>
          <small v-if="item.amounts.payAmount !== item.amounts.goodsAmount">折后 {{ money(item.amounts.payAmount) }}</small>
        </span>
      </div>
    </section>
    <section v-if="preview && totals" class="fees">
      <small>计价顺序 · 商品总价 → 满减 → 优惠券 → 积分抵扣 → 运费</small>
      <div class="row">商品总价 <b>{{ money(totals.goodsAmount) }}</b></div>
      <div class="row">满减活动 <b class="accent">-{{ money(totals.fullReductionAmount) }}</b></div>
      <button class="row" @click="sheet = 'coupons'">
        <span>优惠券 <small>{{ coupon?.name ?? (couponId ? '已选券' : `${preview.availableCoupons.length} 张可用`) }}</small></span>
        <b class="accent">-{{ money(totals.couponAmount) }} <van-icon name="arrow" /></b>
      </button>
      <div class="row">
        <span>
          积分抵扣
          <small v-if="points">已用 {{ totals.pointsUsed }} 积分</small>
          <small v-else>{{ preview.usablePoints }} 积分最多抵 {{ money(preview.maxPointsAmount) }}</small>
        </span>
        <b class="accent">-{{ money(totals.pointsAmount) }}</b>
        <van-switch v-model="points" aria-label="使用积分" :disabled="locked || (!points && !preview.usablePoints)" size="21" />
      </div>
      <div class="row">运费 <b>+{{ money(totals.freightAmount) }}</b></div>
    </section>
    <section>
      <van-field v-model="remark" :disabled="locked" label="买家留言" label-width="5em" maxlength="255" type="textarea" rows="1" autosize placeholder="选填，请输入留言" />
    </section>

    <van-popup :show="!!sheet" position="bottom" round closeable safe-area-inset-bottom @update:show="sheet = null">
      <div v-if="sheet === 'addresses'" class="list">
        <h3>选择收货地址</h3>
        <button v-for="item in addresses" :key="item.id" class="row" @click="addressId = item.id; sheet = null">
          <span>{{ item.receiverName }} {{ item.receiverPhone }} <small>{{ fullAddressText(item) }}</small></span>
          <van-icon v-if="item.id === address?.id" class="accent" name="checked" size="20" />
        </button>
      </div>
      <div v-if="sheet === 'stores'" class="list">
        <h3>选择自提门店</h3>
        <button v-for="item in pickupStores" :key="item.id" class="row" @click="storeId = item.id; sheet = null">
          <span>{{ item.name }} {{ formatDistance(item.distanceMeters) }} <small>{{ item.address }}</small></span>
          <van-icon v-if="item.id === storeId" class="accent" name="checked" size="20" />
        </button>
      </div>
      <PickupSheet
        v-if="sheet === 'slots' && store && earliest && earliestText" :shop-code="shopCode" :store="store"
        :earliest="earliest" :previous="slot" @confirm="chooseSlot"
      />
      <CouponSheet
        v-if="sheet === 'coupons' && preview" :quote="preview" :selected="couponId"
        @confirm="couponId = $event; sheet = null"
      />
    </van-popup>
    </fieldset>
    <footer>
      <div>
        <small v-if="submitError" role="alert">{{ submitError }}</small>
        实付 <b class="accent">{{ totals ? money(totals.payAmount) : '—' }}</b>
      </div>
      <van-button v-if="phase === 'rejected' && !preview && !error" type="primary" round :loading="loading" @click="retry">
        重新报价
      </van-button>
      <van-button v-else type="primary" round :loading="phase === 'submitting'" :disabled="!canSubmit" @click="confirm">
        {{ phase === 'unknown' ? '按原信息重试' : '提交订单' }}
      </van-button>
    </footer>
  </main>
</template>

<style scoped>
main { padding: 10px 12px calc(112px + env(safe-area-inset-bottom)); font-size: 14px; line-height: 1.45; overflow-wrap: anywhere; }
fieldset { border: 0; padding: 0; margin: 0; min-width: 0; }
.receipt { padding: 32px 12px; text-align: center; }
.receipt h2, .receipt strong { font-size: 19px; }
:where(button:not(.van-button)) { font: inherit; padding: 0; background: transparent; color: inherit; text-align: left; border: 0; }
button:disabled:not(.van-button) { color: var(--strike); }
section { margin-bottom: 10px; border-radius: 13px; background: var(--card); padding: 0 14px; overflow: hidden; }
nav { display: flex; margin: 0 -14px; background: var(--fill); }
nav button { flex: 1; text-align: center; padding: 11px; font-weight: 700; color: var(--text2); }
nav [aria-pressed=true] { background: var(--card); color: var(--brand); border-radius: 13px 13px 0 0; }
.express::after { content: ''; display: block; margin: 0 -14px; height: 3px; background: repeating-linear-gradient(-45deg,var(--brand) 0 12px,transparent 12px 20px,var(--link) 20px 32px,transparent 32px 40px); }
.row, footer { display: flex; align-items: center; justify-content: space-between; gap: 9px; }
.row { width: 100%; padding: 11px 0; border-top: 1px solid var(--line); }
.group { padding: 11px 14px; box-sizing: border-box; }
.row:first-child, nav + .row, [role=alert] .row { border: 0; }
.location { padding: 14px 0; }
.location .address { display: block; margin-top: 4px; color: var(--text2); font-size: 13px; }
.hint { padding: 6px 10px; font-size: 12px; color: var(--warning-text); background: var(--warning-soft); border-radius: 6px; margin: 0 0 12px; }
h3 { margin: 0; font-size: 14px; padding: 12px 0; }
.list { padding: 5px 16px 16px; max-height: 65vh; overflow-y: auto; }
.list h3 { font-size: 16px; }
.loader, .delivery :deep(.van-skeleton) { padding: 20px 0; text-align: center; }
[role=alert] { color: var(--danger); padding-top: 12px; }
[role=alert] button { font-weight: bold; padding: 5px 0; }
small { display: block; color: var(--sub); font-size: 12px; }
.accent { color: var(--brand); }
.product img, .product > i { display: grid; place-items: center; width: 58px; height: 58px; color: var(--brand); background: var(--brand-soft); border-radius: 9px; object-fit: cover; flex-shrink: 0; }
.name { flex: 1; }
.amount { text-align: right; }
.fees { counter-reset: step; }
.fees > small { padding: 11px 0 6px; font-size: 11px; }
.fees .row::before { counter-increment: step; content: counter(step); background: var(--brand-soft); color: var(--brand); width: 17px; text-align: center; border-radius: 50%; font-size: 11px; font-weight: 700; flex-shrink: 0; }
.fees b { margin-left: auto; }
.fees small { display: inline-block; }
.fees .row small { margin-left: 4px; }
.van-field { padding: 12px 0; }
footer { position: fixed; inset: auto 0 0; background: var(--card); padding: 10px 15px calc(10px + env(safe-area-inset-bottom)); border-top: 1px solid var(--line); z-index: 2; }
footer b { font-size: 21px; }
footer button { min-width: 106px; flex-shrink: 0; }
footer [role=alert] { padding: 0; }
</style>
