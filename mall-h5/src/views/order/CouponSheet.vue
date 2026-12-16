<script setup lang="ts">
import { computed, ref } from 'vue'
import type { OrderPreview, PreviewCoupon } from '@/types/order-preview'
import { formatCouponValue, formatDotDate, formatThreshold } from '@/utils/coupon'
import { formatFen } from '@/utils/mall'
import { couponAvailable } from '@/utils/order'

const props = defineProps<{ quote: OrderPreview; selected?: string }>()
const emit = defineEmits<{ confirm: [id?: string] }>()
const unavailable = ref(false)
const choice = ref(props.selected)
const error = ref('')
const selected = computed(() => props.quote.availableCoupons.find(coupon => coupon.memberCouponId === choice.value))
const coupons = computed(() => unavailable.value ? props.quote.unavailableCoupons : props.quote.availableCoupons)

function face(coupon: PreviewCoupon) {
  const { prefix, main, suffix } = formatCouponValue(coupon.type, coupon.discountAmount, coupon.discountRate)
  return `${prefix}${main}${suffix}`
}

function confirm() {
  if (choice.value && (!selected.value || !couponAvailable(selected.value))) {
    error.value = '这张券已失效，请重新选择或不使用优惠券'
    return
  }
  emit('confirm', choice.value)
}
</script>

<template>
  <h2>选择优惠券</h2>
  <nav>
    <button :aria-pressed="!unavailable" @click="unavailable = false">可用优惠券 ({{ quote.availableCoupons.length }})</button>
    <button :aria-pressed="unavailable" @click="unavailable = true">不可用优惠券 ({{ quote.unavailableCoupons.length }})</button>
  </nav>
  <section>
    <button
      v-for="coupon in coupons" :key="coupon.memberCouponId" :disabled="unavailable || !coupon.usable"
      :aria-pressed="choice === coupon.memberCouponId" @click="choice = coupon.memberCouponId; error = ''"
    >
      <span class="face">
        <b>{{ face(coupon) }}</b>
        {{ formatThreshold(coupon.thresholdAmount) }}
        <span v-if="coupon.maxDiscountAmount != null">最高减¥{{ formatFen(coupon.maxDiscountAmount) }}</span>
      </span>
      <span class="info">
        <strong>{{ coupon.name }}</strong>
        <span v-if="unavailable || !coupon.usable" class="reason">不可用原因 · {{ coupon.unusableReason || '暂不可用' }}</span>
        <span v-else>本单可减 ¥{{ formatFen(coupon.estimatedDiscountAmount) }}</span>
        有效期至 {{ formatDotDate(coupon.validEnd) }}
      </span>
      <van-icon v-if="!unavailable" :name="choice === coupon.memberCouponId ? 'checked' : 'circle'" size="20" />
    </button>
    <van-empty v-if="!coupons.length" image-size="68" description="暂无此类优惠券" />
    <button class="none" :aria-pressed="!choice" @click="choice = undefined; error = ''">
      不使用优惠券 <van-icon :name="!choice ? 'checked' : 'circle'" size="20" />
    </button>
  </section>
  <footer>
    <p v-if="error" role="alert" class="reason">{{ error }}</p>
    <van-button type="primary" round block @click="confirm">
      {{ selected ? `确认使用（立减 ¥${(selected.estimatedDiscountAmount / 100).toFixed(2)}）` : '确认不用券' }}
    </van-button>
  </footer>
</template>

<style scoped>
h2 { margin: 0; padding: 17px; font-size: 17px; }
nav { display: flex; border-top: 1px solid var(--line); }
:where(button:not(.van-button)) { background: var(--card); border: 0; color: var(--text2); }
nav button { flex: 1; padding: 14px 0; position: relative; }
nav [aria-pressed=true] { color: var(--brand); font-weight: 700; }
nav [aria-pressed=true]::after { content: ''; position: absolute; inset: auto 40% 0; height: 3px; background: var(--brand); border-radius: 3px; }
section { background: var(--bg); padding: 13px; max-height: 51vh; overflow: auto; }
section button { display: flex; align-items: center; width: 100%; border: 1px solid transparent; border-radius: 12px; overflow: hidden; padding: 0 12px 0 0; margin-bottom: 10px; }
section [aria-pressed=true] { border-color: var(--brand); color: var(--brand); }
.face, .info { display: flex; flex-direction: column; gap: 4px; font-size: 12px; }
.face { background: var(--brand-gradient); color: var(--on-brand); align-self: stretch; width: 28%; justify-content: center; padding: 6px 3px; }
b { font-size: 22px; }
button:disabled .face { background: var(--strike); }
.info { flex: 1; padding: 12px; text-align: left; color: var(--sub); }
strong { color: var(--text); font-size: 14px; }
.reason { color: var(--danger); background: var(--danger-soft); padding: 3px; }
.none { justify-content: space-between; padding: 14px 12px; margin: 0; }
footer { padding: 12px 15px; }
</style>
