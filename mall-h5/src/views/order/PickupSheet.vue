<script setup lang="ts">
import { computed, onUnmounted, ref } from 'vue'
import { listMallPickupSlots } from '@/api/store'
import { useOrderLoad } from '@/composables/useOrderLoad'
import type { MallStore } from '@/types/mall'
import type { PickupSlotItem } from '@/types/store'
import { shanghaiText, shanghaiTime, slotProblem, slotText } from '@/utils/pickup'

const props = defineProps<{ shopCode: string; store: MallStore; earliest: string; previous: PickupSlotItem | null }>()
const emit = defineEmits<{ confirm: [slot: PickupSlotItem] }>()
const now = ref(Date.now())
const timer = setInterval(() => { now.value = Date.now() }, 15000)
onUnmounted(() => clearInterval(timer))
const day = 86400000
const dateOf = (timestamp: number) => shanghaiText(timestamp).slice(0, 10)
const first = Date.parse(dateOf(Math.max(shanghaiTime(props.earliest), now.value)))
const initial = props.previous ? Math.max(first, Date.parse(props.previous.date)) : first
const week = ref(Math.floor((initial - first) / day / 7))
const active = ref(new Date(initial).toISOString().slice(0, 10))
const choice = ref(props.previous)
const dates = computed(() => Array.from({ length: 7 }, (_, offset) => {
  const date = new Date(first + (week.value * 7 + offset) * day)
  const iso = date.toISOString().slice(0, 10)
  const index = (date.getTime() - Date.parse(dateOf(now.value))) / day
  const label = ['今天', '明天', '后天'][index] ?? `周${'日一二三四五六'[date.getUTCDay()]}`
  return { iso, label: `${label} ${iso.slice(5).replace('-', '/')}` }
}))
const { data, loading, error, retry } = useOrderLoad(
  () => dates.value[0].iso,
  (date, signal) => listMallPickupSlots(props.shopCode, props.store.id, { date, days: 7 }, signal),
)
const slots = computed(() => data.value?.filter(slot => slot.date === active.value) ?? [])
const selected = computed(() => slots.value.find(slot => slot.date === choice.value?.date &&
  slot.start === choice.value.start && slot.end === choice.value.end && !problem(slot)))

function problem(slot: PickupSlotItem) {
  return slotProblem(slot, props.earliest, props.store.businessHours, now.value)
}

function move(offset: number) {
  week.value += offset
  active.value = dates.value[0].iso
}

function confirm() {
  now.value = Date.now()
  if (selected.value) emit('confirm', selected.value)
}
</script>

<template>
  <h2>选择预约取货时间</h2>
  <div class="hint"><van-icon name="clock-o" /> 最早可取时间 {{ shanghaiText(shanghaiTime(earliest)) }}</div>
  <div class="week">
    <button :disabled="week === 0" @click="move(-1)">上周</button>
    <strong>{{ store.name }}</strong>
    <button @click="move(1)">下周</button>
  </div>
  <van-loading v-if="loading" vertical>正在查询时段</van-loading>
  <van-empty v-else-if="error" :description="error"><van-button round @click="retry">重试</van-button></van-empty>
  <div v-else class="schedule">
    <div class="dates">
      <button
        v-for="date in dates" :key="date.iso" :aria-pressed="active === date.iso"
        :disabled="!data?.some(slot => slot.date === date.iso)" @click="active = date.iso"
      >
        {{ date.label }}
        <small>{{ data?.some(slot => slot.date === date.iso && !problem(slot)) ? '可预约' : '暂无可约' }}</small>
      </button>
    </div>
    <div class="slots">
      <van-empty v-if="!slots.length" image-size="62" description="该日期暂无时段" />
      <button
        v-for="slot in slots" :key="slot.start" :disabled="!!problem(slot)"
        :aria-pressed="slot === selected" @click="choice = slot"
      >
        {{ slotText(slot) }}
        <small>{{ problem(slot) || `剩 ${slot.remaining} 席${slot === selected ? ' · 已选' : ''}` }}</small>
      </button>
    </div>
  </div>
  <div class="action">
    <van-button type="primary" round block :disabled="!selected" @click="confirm">
      确认选择 {{ selected ? `${selected.date.slice(5)} ${slotText(selected)}` : '' }}
    </van-button>
  </div>
</template>

<style scoped>
h2 { margin: 0; padding: 17px; font-size: 17px; }
.hint { padding: 9px 14px; font-size: 13px; background: var(--warning-soft); color: var(--warning-text); }
:where(button:not(.van-button)) { background: transparent; color: inherit; border: 0; font-size: 13px; }
.week, .slots button { display: flex; justify-content: space-between; align-items: center; gap: 5px; }
.week { padding: 6px 10px; border-bottom: 1px solid var(--line); }
.week button { color: var(--brand); min-height: 32px; flex-shrink: 0; }
.schedule { display: grid; grid-template-columns: 32% 1fr; height: min(360px, 43vh); }
.dates, .slots { overflow-y: auto; }
.dates { background: var(--fill); }
.dates button { text-align: left; width: 100%; padding: 12px 8px 12px 12px; border-left: 3px solid transparent; }
small { display: block; color: var(--sub); margin-top: 4px; }
.dates [aria-pressed=true] { border-left-color: var(--brand); color: var(--brand); background: var(--card); font-weight: 700; }
.slots { padding: 10px; }
.slots button { width: 100%; flex-wrap: wrap; border: 1px solid var(--line); border-radius: 10px; margin-bottom: 9px; padding: 10px; }
.slots small { background: var(--bg); border-radius: 12px; padding: 3px 6px; margin: 0; }
.slots [aria-pressed=true] { background: var(--brand-soft); color: var(--brand); border-color: var(--brand); font-weight: bold; }
.slots [aria-pressed=true] small { background: var(--brand); color: var(--on-brand); }
button:disabled:not(.van-button) { color: var(--strike); background: var(--fill); }
.action { border-top: 1px solid var(--line); padding: 12px 15px; }
</style>
