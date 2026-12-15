<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ shopCode: string; reason?: string }>()
const notFound = computed(() => props.reason === 'not-found')
</script>

<template>
  <div class="page">
    <van-empty :image="notFound ? 'search' : 'default'" :description="notFound ? '店铺不存在' : '店铺暂停营业'">
      <p class="hint">
        {{ notFound ? '请确认店铺链接或二维码是否正确' : '商家暂时没有营业，请稍后再来看看' }}
      </p>
      <van-button round size="small" :to="{ name: 'shop-home', params: { shopCode } }" replace>重新进入</van-button>
    </van-empty>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg, #f2f3f5);
}
.hint {
  margin: 0 0 16px;
  color: var(--sub, #86909c);
  font-size: 13px;
  text-align: center;
}
</style>
