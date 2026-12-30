<script>
let sdk
function loadSdk() {
  if (window.BMapGL?.Map) return Promise.resolve(window.BMapGL)
  if (!sdk) sdk = request('/api/map/config').then(cfg => new Promise((resolve, reject) => {
    if (!cfg.enabled || !cfg.ak) return reject()
    const script = document.createElement('script')
    script.src = 'https://api.map.baidu.com/getscript?type=webgl&v=1.0&ak=' + encodeURIComponent(cfg.ak) + '&services='
    script.onload = () => window.BMapGL?.Map ? resolve(window.BMapGL) : reject()
    script.onerror = reject
    document.head.appendChild(script)
  })).catch(error => { sdk = null; throw error })
  return sdk
}
</script>
<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { request } from '../../../services/http.js'

const emit = defineEmits(['ready', 'change', 'failed'])
const host = ref(null)
let map, timer, animation, disposed = false
// Match CoordinateTransforms.gcj02ToBd09. Keep business data in GCJ-02.
function point({lon, lat}) {
  const k = Math.PI * 3000 / 180
  const r = Math.hypot(lon, lat) + .00002 * Math.sin(lat * k)
  const a = Math.atan2(lat, lon) + .000003 * Math.cos(lon * k)
  return new window.BMapGL.Point(r * Math.cos(a) + .0065, r * Math.sin(a) + .006)
}
function redraw() {
  if (animation || disposed) return
  animation = requestAnimationFrame(() => {
    animation = null
    emit('change')
  })
}
function center(position, level) {
  map.centerAndZoom(point(position), level + 1)
  redraw()
}
function zoom(factor) {
  if (factor > 1) map.zoomIn()
  else map.zoomOut()
}
function pixel(p) { return map.pointToPixel(point(p)) }
defineExpose({ center, zoom, pixel })

onMounted(async () => {
  timer = setTimeout(() => emit('failed'), 10000)
  try {
    if (!document.createElement('canvas').getContext('webgl')) throw new Error()
    const B = await loadSdk()
    if (disposed) return
    map = new B.Map(host.value, {enableRotate:false, enableTilt:false})
    map.enableScrollWheelZoom(true)
    map.setMinZoom(4)
    for (const event of ['moving','moveend','zooming','zoomend','resize','tilesloaded']) {
      map.addEventListener(event, redraw)
    }
    map.addEventListener('tilesloaded', () => clearTimeout(timer))
    emit('ready')
  } catch { if (!disposed) emit('failed') }
})
onBeforeUnmount(() => {
  disposed = true
  clearTimeout(timer)
  cancelAnimationFrame(animation)
  map?.destroy?.()
})
</script>
<template><div class="baidu-base" ref="host"></div></template>
<style scoped>
.baidu-base{position:absolute;inset:0;width:100%;height:100%;filter:saturate(.72)}
</style>
