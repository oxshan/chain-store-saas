<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { getAfterSale } from '@/api/afterSale'
import { useOrderLoad } from '@/composables/useOrderLoad'
import { saleStatus, saleType } from '@/utils/afterSale'
import { validOrderId } from '@/utils/order'
import { formatDateTime } from '@/utils/orderDisplay'
import { formatFenFixed, isValidShopCode } from '@/utils/payment'
import ReturnForm from './ReturnForm.vue'

const props = defineProps<{ shopCode: string; id: string }>()
const router = useRouter()
const { data: detail, loading, error, retry } = useOrderLoad(
  () => isValidShopCode(props.shopCode) && validOrderId(props.id) ? { ...props } : null,
  ({ shopCode, id }, signal) => getAfterSale(shopCode, id, signal),
)
const sale = computed(() => detail.value?.summary)
const shipment = computed(() => detail.value?.returnShipment)
const canReturn = computed(() => sale.value?.type === 'RETURN_REFUND'
  && sale.value.status === 'PENDING_RETURN' && !shipment.value
  && detail.value?.allowedActions.includes('RETURN_SHIPMENT'))
const stage = computed(() => {
  switch (sale.value?.status) {
    case 'PENDING_REVIEW': return 1
    case 'PENDING_RETURN': return 2
    case 'PENDING_RECEIVE':
    case 'REFUNDING': return 3
    case 'REFUNDED': return 4
    default: return null
  }
})
</script>

<template>
  <main class="detail">
    <van-nav-bar title="售后详情" left-arrow @click-left="router.replace({ name: 'after-sale-list', params: { shopCode } })" />
    <van-loading v-if="loading">加载中</van-loading>
    <van-empty v-else-if="!detail || !sale" :description="error || '暂无售后详情'">
      <van-button v-if="error" round type="primary" size="small" @click="retry">重新加载</van-button>
    </van-empty>
    <template v-else>
      <header>
        <h1>{{ canReturn ? '商家已同意退货，请寄回商品' : saleStatus[sale.status] }}</h1>
        <div>售后单号 {{ sale.afterSaleNo }}</div>
        <div v-if="detail.rejectReason">拒绝原因 {{ detail.rejectReason }}</div>
      </header>
      <section v-if="sale.type === 'RETURN_REFUND' && stage !== null" class="steps">
        <span v-for="(label, index) in ['提交申请', '商家审核', '买家寄回', '收货退款']"
              :key="label" :class="{ active: index <= stage }">
          <b>{{ index < stage ? '✓' : index + 1 }}</b>{{ label }}
        </span>
      </section>
      <section v-if="canReturn">
        <h2>登记寄回运单</h2>
        <return-form :key="`${shopCode}/${id}`" :shop-code="shopCode" :id="id" @submitted="retry" />
      </section>
      <section v-if="shipment">
        <h2>退货物流 <em>{{ shipment.trackStateName }}</em></h2>
        <p>{{ shipment.companyName || shipment.companyCode }} · {{ shipment.waybillNo }}</p>
        <p v-if="detail.shippedAt">寄回时间 {{ formatDateTime(detail.shippedAt) }}</p>
        <ol v-if="shipment.traces.length">
          <li v-for="trace in shipment.traces" :key="trace.id">
            {{ trace.context }}<small>{{ formatDateTime(trace.traceTime) }}</small>
          </li>
        </ol>
        <p v-else>暂无物流轨迹</p>
        <van-button plain round size="small" @click="retry">刷新详情</van-button>
      </section>
      <section>
        <h2>退款明细 <em>¥{{ formatFenFixed(sale.refundAmount) }}</em></h2>
        <article v-for="item in detail.items" :key="item.itemOrderId">
          <strong>{{ item.title }} × {{ item.quantity }}</strong>
          <small v-if="item.specText">{{ item.specText }}</small>
          <p>商品实付 ¥{{ formatFenFixed(item.orderItemPayAmount) }} · 退款 ¥{{ formatFenFixed(item.refundAmount) }}</p>
          <small v-if="item.refundPoints">退回 {{ item.refundPoints }} 积分</small>
        </article>
        <dl>
          <dt>退运费</dt><dd>¥{{ formatFenFixed(detail.refundFreightAmount) }}</dd>
          <dt>退回积分</dt><dd>{{ sale.refundPoints }}</dd>
        </dl>
      </section>
      <section>
        <h2>申请信息</h2>
        <dl>
          <dt>订单号</dt><dd>{{ sale.orderNo }}</dd>
          <template v-if="sale.locationName"><dt>门店</dt><dd>{{ sale.locationName }}</dd></template>
          <dt>售后类型</dt><dd>{{ saleType[sale.type] }}</dd>
          <template v-if="detail.reason"><dt>申请原因</dt><dd>{{ detail.reason }}</dd></template>
          <template v-if="detail.description"><dt>补充说明</dt><dd>{{ detail.description }}</dd></template>
          <dt>申请时间</dt><dd>{{ formatDateTime(sale.createdAt) }}</dd>
          <template v-if="detail.reviewedAt"><dt>审核时间</dt><dd>{{ formatDateTime(detail.reviewedAt) }}</dd></template>
          <template v-if="detail.refundedAt"><dt>退款时间</dt><dd>{{ formatDateTime(detail.refundedAt) }}</dd></template>
        </dl>
      </section>
    </template>
  </main>
</template>

<style scoped>
.detail { padding-bottom: 24px; font-size: 14px; overflow-wrap: anywhere; line-height: 1.5; }
.van-loading { margin: 32px; text-align: center; }
header { background: var(--brand-gradient); color: var(--on-brand); padding: 24px 20px 36px; font-size: 13px; }
h1 { font-size: 20px; margin: 0 0 6px; }
section { background: var(--card); border-radius: 14px; padding: 16px; margin: 12px; }
header + section { margin-top: -16px; }
h2, .steps { display: flex; align-items: center; justify-content: space-between; }
h2 { margin: 0 0 12px; font-size: 16px; }
em { font-style: normal; color: var(--brand); }
.steps span { font-size: 12px; color: var(--sub); text-align: center; }
.steps b { display: block; width: 22px; line-height: 22px; margin: 0 auto 5px; border-radius: 50%; background: var(--fill); }
.steps .active { color: var(--brand); }
.active b { background: var(--brand); color: var(--on-brand); }
article { padding: 10px 0; border-top: 1px solid var(--line); }
small { display: block; margin-top: 4px; color: var(--sub); }
p { margin: 6px 0; color: var(--text2); }
dl { display: grid; grid-template-columns: auto 1fr; gap: 10px; margin: 12px 0 0; }
dt { color: var(--text2); }
dd { margin: 0; text-align: right; }
ol { padding-left: 18px; color: var(--text2); list-style: disc; }
li { margin-bottom: 12px; }
li:first-child { color: var(--brand); }
</style>
