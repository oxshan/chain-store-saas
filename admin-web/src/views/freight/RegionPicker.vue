<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { RegionView } from '@/api/freight'

// 省级多选弹窗。已被其他规则占用的省份置灰（同一省只能出现在一条规则里）。
const props = defineProps<{
  title: string
  provinces: RegionView[]
  selected: string[]
  taken: Set<string>
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ confirm: [codes: string[]] }>()

const checked = ref<string[]>([])

watch(visible, (open) => {
  if (open) {
    checked.value = [...props.selected]
  }
})

const selectable = computed(() => props.provinces.filter((p) => !props.taken.has(p.code)))
const allChecked = computed(() => selectable.value.length > 0 && selectable.value.every((p) => checked.value.includes(p.code)))

function toggleAll(value: boolean | string | number) {
  checked.value = value ? selectable.value.map((p) => p.code) : []
}

function confirm() {
  // 按编码排序，和后端保存的顺序一致
  emit('confirm', [...checked.value].sort())
  visible.value = false
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="640px" append-to-body>
    <div class="toolbar">
      <el-checkbox :model-value="allChecked" @change="toggleAll">全选可选省份</el-checkbox>
      <span class="count">已选 {{ checked.length }} 个</span>
    </div>
    <el-checkbox-group v-model="checked" class="grid">
      <el-checkbox v-for="p in provinces" :key="p.code" :value="p.code" :disabled="taken.has(p.code)">
        <span :title="taken.has(p.code) ? '已在其他规则中设置' : undefined">{{ p.name }}</span>
      </el-checkbox>
    </el-checkbox-group>
    <p class="hint">置灰的省份已在其他规则中设置；港澳台暂不支持配送。</p>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="confirm">确定</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.count {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 4px 12px;
}
.grid :deep(.el-checkbox) {
  margin-right: 0;
}
.hint {
  margin: 12px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
