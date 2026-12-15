<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'

const props = defineProps<{
  lat: number | null
  lng: number | null
  addressText?: string
  disabled?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:lat', value: number | null): void
  (e: 'update:lng', value: number | null): void
}>()

interface AmapLngLat {
  getLng(): number
  getLat(): number
}

interface AmapClickEvent {
  lnglat: AmapLngLat
}

interface AmapMarker {
  setPosition(position: [number, number]): void
  on(event: string, handler: (e: AmapClickEvent) => void): void
}

interface AmapMap {
  setCenter(position: [number, number]): void
  setZoom(zoom: number): void
  on(event: string, handler: (e: AmapClickEvent) => void): void
  destroy(): void
}

interface AmapGeocoderResult {
  geocodes?: Array<{ location?: AmapLngLat }>
}

interface AmapGeocoder {
  getLocation(address: string, callback: (status: string, result: AmapGeocoderResult) => void): void
}

interface AmapNamespace {
  Map: new (container: HTMLElement, options: Record<string, unknown>) => AmapMap
  Marker: new (options: Record<string, unknown>) => AmapMarker
  Geocoder?: new () => AmapGeocoder
  plugin(plugins: string[], callback: () => void): void
}

interface AmapWindow extends Window {
  _AMapSecurityConfig?: { serviceHost: string }
  AMap?: AmapNamespace
}

const DEFAULT_CENTER: [number, number] = [121.4453, 31.2236]

const mapContainer = ref<HTMLElement | null>(null)
const mapReady = ref(false)
const mapUnavailableReason = ref<string | null>(null)
const locating = ref(false)

let mapInstance: AmapMap | null = null
let markerInstance: AmapMarker | null = null

async function resolveAmapKey(): Promise<string> {
  const envKey = import.meta.env.VITE_AMAP_JS_KEY
  if (typeof envKey === 'string' && envKey.trim().length > 0) {
    return envKey.trim()
  }
  try {
    const res = await fetch('/_amap-config.json', { cache: 'no-store' })
    if (!res.ok) return ''
    const data = (await res.json()) as { key?: string }
    return typeof data.key === 'string' ? data.key.trim() : ''
  } catch {
    return ''
  }
}

function loadAmapScript(key: string): Promise<AmapNamespace> {
  const win = window as unknown as AmapWindow
  if (win.AMap) {
    return Promise.resolve(win.AMap)
  }
  // 安全密钥由 nginx 代理 /_AMapService 附加，不明文写进前端
  win._AMapSecurityConfig = {
    serviceHost: `${window.location.origin}/_AMapService`,
  }
  return new Promise((resolve, reject) => {
    const existing = document.querySelector<HTMLScriptElement>('script[data-amap-js="1"]')
    if (existing) {
      existing.addEventListener('load', () => (win.AMap ? resolve(win.AMap) : reject(new Error('AMap load failed'))))
      existing.addEventListener('error', () => reject(new Error('AMap script error')))
      return
    }
    const script = document.createElement('script')
    script.dataset.amapJs = '1'
    script.src = `https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(key)}&plugin=AMap.Geocoder`
    script.async = true
    script.onload = () => {
      if (win.AMap) {
        resolve(win.AMap)
      } else {
        reject(new Error('AMap unavailable after load'))
      }
    }
    script.onerror = () => reject(new Error('高德地图脚本加载失败'))
    document.head.appendChild(script)
  })
}

function roundCoord(value: number): number {
  return Math.round(value * 1_000_000) / 1_000_000
}

function updateMarker(lng: number, lat: number, recenter = false) {
  const pos: [number, number] = [lng, lat]
  markerInstance?.setPosition(pos)
  if (recenter) {
    mapInstance?.setCenter(pos)
  }
}

async function initMap() {
  const key = await resolveAmapKey()
  if (!key) {
    mapUnavailableReason.value = '未配置高德地图 Key（AMAP_JS_KEY），可直接填写经纬度坐标。'
    return
  }
  try {
    const AMap = await loadAmapScript(key)
    if (!mapContainer.value) return
    const initial: [number, number] =
      props.lng != null && props.lat != null ? [props.lng, props.lat] : DEFAULT_CENTER
    mapInstance = new AMap.Map(mapContainer.value, {
      zoom: 15,
      center: initial,
    })
    markerInstance = new AMap.Marker({
      position: initial,
      draggable: !props.disabled,
      map: mapInstance,
    })
    if (!props.disabled) {
      mapInstance.on('click', (e) => {
        const lng = roundCoord(e.lnglat.getLng())
        const lat = roundCoord(e.lnglat.getLat())
        updateMarker(lng, lat)
        emit('update:lng', lng)
        emit('update:lat', lat)
      })
      markerInstance.on('dragend', (e) => {
        const lng = roundCoord(e.lnglat.getLng())
        const lat = roundCoord(e.lnglat.getLat())
        emit('update:lng', lng)
        emit('update:lat', lat)
      })
    }
    mapReady.value = true
  } catch {
    mapUnavailableReason.value = '高德地图加载失败，请检查网络或直接输入经纬度坐标。'
  }
}

async function locateByAddress() {
  const addr = props.addressText?.trim()
  if (!addr) {
    ElMessage.warning('请先填写省市区或详细地址')
    return
  }
  const win = window as unknown as AmapWindow
  if (!win.AMap) {
    ElMessage.info('当前未加载高德地图，请手动输入经纬度或配置 AMAP_JS_KEY')
    return
  }
  locating.value = true
  try {
    await new Promise<void>((resolve) => {
      win.AMap?.plugin(['AMap.Geocoder'], () => {
        if (!win.AMap?.Geocoder) {
          ElMessage.warning('地理编码插件暂不可用')
          resolve()
          return
        }
        const geocoder = new win.AMap.Geocoder()
        geocoder.getLocation(addr, (status, result) => {
          const loc = result.geocodes?.[0]?.location
          if (status === 'complete' && loc) {
            const lng = roundCoord(loc.getLng())
            const lat = roundCoord(loc.getLat())
            updateMarker(lng, lat, true)
            emit('update:lng', lng)
            emit('update:lat', lat)
            ElMessage.success('已根据地址定位，可在地图上拖动微调')
          } else {
            ElMessage.warning('未找到匹配坐标，请在地图上手动点选')
          }
          resolve()
        })
      })
    })
  } finally {
    locating.value = false
  }
}

function onLatChange(val: number | undefined) {
  const next = typeof val === 'number' && !Number.isNaN(val) ? val : null
  emit('update:lat', next)
  if (next != null && props.lng != null) {
    updateMarker(props.lng, next, true)
  }
}

function onLngChange(val: number | undefined) {
  const next = typeof val === 'number' && !Number.isNaN(val) ? val : null
  emit('update:lng', next)
  if (next != null && props.lat != null) {
    updateMarker(next, props.lat, true)
  }
}

watch(
  () => [props.lng, props.lat] as const,
  ([lng, lat]) => {
    if (mapReady.value && lng != null && lat != null) {
      updateMarker(lng, lat, true)
    }
  },
)

onMounted(() => {
  void initMap()
})

onBeforeUnmount(() => {
  mapInstance?.destroy()
  mapInstance = null
  markerInstance = null
})
</script>

<template>
  <div class="amap-picker">
    <div class="coord-row">
      <el-input-number
        :model-value="lat ?? undefined"
        :precision="6"
        :step="0.0001"
        :min="-90"
        :max="90"
        :controls="false"
        :disabled="disabled"
        placeholder="纬度 lat"
        class="coord-input"
        @update:model-value="onLatChange"
      />
      <el-input-number
        :model-value="lng ?? undefined"
        :precision="6"
        :step="0.0001"
        :min="-180"
        :max="180"
        :controls="false"
        :disabled="disabled"
        placeholder="经度 lng"
        class="coord-input"
        @update:model-value="onLngChange"
      />
      <el-button v-if="!disabled" :loading="locating" @click="locateByAddress">地址定位</el-button>
    </div>

    <div v-if="mapUnavailableReason" class="map-fallback">{{ mapUnavailableReason }}</div>
    <div v-else ref="mapContainer" class="map-canvas" />
  </div>
</template>

<style scoped>
.amap-picker {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.coord-row {
  display: flex;
  gap: 8px;
  align-items: center;
}

.coord-input {
  flex: 1;
}

.map-canvas {
  width: 100%;
  height: 220px;
  border-radius: 6px;
  border: 1px solid var(--el-border-color);
  overflow: hidden;
}

.map-fallback {
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
</style>
