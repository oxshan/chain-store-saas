<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ApiError } from '@/api'
import { STORAGE_UNAVAILABLE, fileApi, uploadToStorage } from '@/api/product'

// 商品图上传：向后端申请预签名地址后直传对象存储。第一张为主图。
const props = defineProps<{ keys: string[]; urls: (string | null)[]; max?: number }>()
const emit = defineEmits<{ change: [keys: string[], urls: (string | null)[]] }>()

const ACCEPT = ['image/jpeg', 'image/png', 'image/webp']
const MAX_BYTES = 5 * 1024 * 1024
const storageEnabled = ref(true)
const uploading = ref(false)
const error = ref('')
const input = ref<HTMLInputElement | null>(null)

onMounted(async () => {
  // 预签名在后端本地计算，试签一次即可知道对象存储是否已配置
  try {
    await fileApi.presign('image/png', 1)
  } catch (e) {
    if (e instanceof ApiError && e.code === STORAGE_UNAVAILABLE) {
      storageEnabled.value = false
    }
  }
})

async function onPick(event: Event) {
  const files = Array.from((event.target as HTMLInputElement).files ?? [])
  ;(event.target as HTMLInputElement).value = ''
  error.value = ''
  const keys = [...props.keys]
  const urls = [...props.urls]
  uploading.value = true
  try {
    for (const file of files) {
      if (keys.length >= (props.max ?? 9)) {
        error.value = `最多 ${props.max ?? 9} 张`
        break
      }
      if (!ACCEPT.includes(file.type)) {
        error.value = '仅支持 JPG、PNG、WEBP 格式的图片'
        continue
      }
      if (file.size > MAX_BYTES) {
        error.value = '图片不能超过 5MB'
        continue
      }
      const upload = await fileApi.presign(file.type, file.size)
      await uploadToStorage(upload, file)
      keys.push(upload.key)
      urls.push(upload.viewUrl)
    }
  } catch (e) {
    if (e instanceof ApiError && e.code === STORAGE_UNAVAILABLE) {
      storageEnabled.value = false
    }
    error.value = e instanceof Error ? e.message : '上传失败'
  } finally {
    uploading.value = false
    emit('change', keys, urls)
  }
}

function removeAt(index: number) {
  emit('change', props.keys.filter((_, i) => i !== index), props.urls.filter((_, i) => i !== index))
}

function makeMain(index: number) {
  const keys = [props.keys[index], ...props.keys.filter((_, i) => i !== index)]
  const urls = [props.urls[index], ...props.urls.filter((_, i) => i !== index)]
  emit('change', keys, urls)
}
</script>

<template>
  <div>
    <div class="images">
      <div v-for="(key, i) in keys" :key="key" class="image">
        <img v-if="urls[i]" :src="urls[i] ?? ''" alt="" />
        <div v-else class="no-preview">已上传</div>
        <span v-if="i === 0" class="main-badge">主图</span>
        <div class="actions">
          <button v-if="i > 0" type="button" @click="makeMain(i)">设为主图</button>
          <button type="button" @click="removeAt(i)">删除</button>
        </div>
      </div>
      <button
        v-if="keys.length < (max ?? 9)"
        type="button"
        class="add"
        :disabled="!storageEnabled || uploading"
        @click="input?.click()"
      >
        {{ uploading ? '上传中…' : '+ 上传图' }}
      </button>
      <input ref="input" type="file" :accept="ACCEPT.join(',')" multiple hidden @change="onPick" />
    </div>
    <div v-if="!storageEnabled" class="notice">对象存储未启用，暂时不能上传图片（商品可以先不带图保存）</div>
    <div v-else-if="error" class="error">{{ error }}</div>
    <div v-else class="tip">JPG / PNG / WEBP，单张不超过 5MB，最多 {{ max ?? 9 }} 张；第一张为主图</div>
  </div>
</template>

<style scoped>
.images {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.image,
.add {
  position: relative;
  width: 80px;
  height: 80px;
  border-radius: 6px;
  overflow: hidden;
}
.image img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.no-preview {
  width: 100%;
  height: 100%;
  display: grid;
  place-items: center;
  background: var(--el-fill-color);
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.main-badge {
  position: absolute;
  left: 0;
  top: 0;
  background: var(--el-color-primary);
  color: var(--el-color-white);
  font-size: 11px;
  padding: 1px 6px;
  border-bottom-right-radius: 6px;
}
.actions {
  position: absolute;
  inset: auto 0 0 0;
  display: none;
  justify-content: space-around;
  background: var(--el-mask-color);
}
.image:hover .actions {
  display: flex;
}
.actions button {
  border: 0;
  background: transparent;
  color: var(--el-color-white);
  font-size: 11px;
  padding: 3px 0;
  cursor: pointer;
}
.add {
  border: 1px dashed var(--el-border-color);
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-secondary);
  font-size: 12px;
  cursor: pointer;
}
.add:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}
.notice,
.tip,
.error {
  margin-top: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.notice {
  color: var(--el-color-warning);
}
.error {
  color: var(--el-color-danger);
}
</style>
