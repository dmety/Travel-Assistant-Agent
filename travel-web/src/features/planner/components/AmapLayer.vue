<script>
// 仅在当前页面内复用，限制底图总字节和存活时间。
function recent(limit, ttl, budget=Infinity) {
  const entries=new Map()
  let bytes=0
  function remove(key) {
    bytes-=entries.get(key)?.size || 0
    entries.delete(key)
  }
  return {
    get(key) {
      const entry=entries.get(key)
      if (!entry) return
      if (entry.until<=Date.now()) { remove(key); return }
      entries.delete(key)
      entries.set(key,entry)
      return entry.value
    },
    set(key,value) {
      remove(key)
      const size=value instanceof Blob ? value.size : 0
      entries.set(key,{value,size,until:Date.now()+ttl})
      bytes+=size
      while(entries.size>limit || bytes>budget) remove(entries.keys().next().value)
    }
  }
}
const images=recent(12,180000,12*1024*1024)
const positionCache=recent(160,300000)
const scenicCache=recent(16,180000)
</script>
<script setup>
import { computed, onMounted, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { http, request } from '../../../services/http.js'
import { plannerUi as ui } from '../../../stores/planner.js'

const props = defineProps({ city: String, points: Array, scenicOn: Boolean })
const emit = defineEmits(['scenic', 'note', 'route', 'unavailable'])
import { dailyLegs } from '../routeDays.js'
import BaiduBase from './BaiduBase.vue'
const base = ref(null)
const mode = ref('pending')
const revision = ref(0)
function switchBase(next) {
  mode.value = next
  reset()
}
const canvas = ref(null)
const frame = shallowRef(null)
const loading = ref(false)
const failed = ref(false)
const retry = ref(0)
const spots = ref([])
const stops = ref([])
const viewport = ref(null)
const drag = ref(null)
const centers = {
  武汉: [114.30, 30.57], 北京: [116.397, 39.91],
  上海: [121.48, 31.235], 深圳: [114.06, 22.54]
}
const city = computed(() => props.city?.trim() || '武汉')
let observer, timer, pending, home, disposed = false
const clamp = (value, min, max) => Math.max(min, Math.min(max, value))
const valid = p => p && Number.isFinite(p.lon) && Number.isFinite(p.lat) &&
  Math.abs(p.lon) <= 180 && Math.abs(p.lat) <= 85

// GCJ-02 经纬度映射到单位世界坐标。
function project({ lon, lat }) {
  return { x: (lon + 180) / 360, y: .5 - Math.asinh(Math.tan(lat * Math.PI / 180)) / (2 * Math.PI) }
}
function coordinates({ x, y }) {
  return {
    lon: (360 * x - 180).toFixed(6),
    lat: (Math.atan(Math.sinh(Math.PI * (1 - 2 * y))) * 180 / Math.PI).toFixed(6)
  }
}
function dimensions() {
  const w = canvas.value.clientWidth, h = canvas.value.clientHeight
  const ratio = Math.max(1, w / 2048, h / 2048)
  return { w, h, ratio, width: Math.max(64, Math.ceil(w / (2 * ratio))), height: Math.max(64, Math.ceil(h / (2 * ratio))) }
}
// scale=2 同时提升一个地图级别并输出双倍像素。实测 z=10 时经差 0.05° 约为 146px。
function world({ zoom, ratio }) { return 256 * 2 ** (zoom + 1) * 2 * ratio }

// 拖动、滚轮和窗口变化先变换当前图层，停止后只请求一次新底图。
const layerStyle = computed(() => {
  const old = frame.value, next = viewport.value
  if (!old || !next) return {}
  const pixels = world(next)
  const dx = (old.x - next.x) * pixels, dy = (old.y - next.y) * pixels
  return {
    width: old.width * 2 * old.ratio + 'px', height: old.height * 2 * old.ratio + 'px',
    transform: 'translate(-50%,-50%) translate(' + dx + 'px,' + dy + 'px) scale(' + pixels / world(old) + ')'
  }
})
function moveTo(center, zoom, delay = 280) {
  if (disposed || !canvas.value?.clientWidth || !canvas.value.clientHeight) return
  if (mode.value !== 'static') return
  viewport.value = { ...dimensions(), x: clamp(center.x, 0, 1), y: clamp(center.y, .002, .998), zoom: clamp(zoom, 3, 16) }
  clearTimeout(timer)
  pending?.abort()
  failed.value = false
  if (!drag.value) timer = setTimeout(loadImage, !frame.value || images.get(imageKey(viewport.value)) ? 0 : delay)
}
function imageKey(view) {
  return JSON.stringify([ui.user,coordinates(view),view.width,view.height,view.zoom])
}
async function loadImage() {
  const view = viewport.value
  if (!view || disposed) return
  const { width, height, zoom } = view
  const params = { ...coordinates(view), width, height, zoom }
  const controller = new AbortController()
  pending = controller
  loading.value = true
  let url
  try {
    const key=imageKey(view)
    let blob=images.get(key)
    if (!blob) {
      const res = await http.get('/api/map/base', { params, responseType: 'blob', signal: controller.signal, timeout: 15000 })
      if (res.status === 401) {
        location.replace('/login?next=' + encodeURIComponent(location.pathname + location.search + location.hash))
        return
      }
      if (res.status !== 200 || res.data.type !== 'image/png') throw new Error('底图不可用')
      blob=res.data
    }
    url = URL.createObjectURL(blob)
    const image = new Image()
    image.src = url
    await image.decode()
    if (controller.signal.aborted) return
    if (!images.get(key)) images.set(key,blob)
    if (frame.value) URL.revokeObjectURL(frame.value.url)
    frame.value = { ...view, url }
    url = null
  } catch {
    if (!controller.signal.aborted) {
      failed.value = true
      if (frame.value) viewport.value = frame.value
    }
  } finally {
    if (url) URL.revokeObjectURL(url)
    if (pending === controller) loading.value = false
  }
}
function zoom(factor, x = 0, y = 0) {
  if (mode.value === 'live') return base.value.zoom(factor)
  const v = viewport.value
  if (!v) return
  const level = clamp(v.zoom + Math.sign(factor - 1), 3, 16)
  if (level === v.zoom) return
  const diff = (1 - 2 ** (v.zoom - level)) / world(v)
  moveTo({ x: v.x + x * diff, y: v.y + y * diff }, level)
}
function wheel(event) {
  const rect = canvas.value.getBoundingClientRect()
  zoom(event.deltaY < 0 ? 2 : .5, event.clientX - rect.left - rect.width / 2, event.clientY - rect.top - rect.height / 2)
}
function down(event) {
  if (!viewport.value || event.button !== 0 || !event.isPrimary || event.target.closest('button')) return
  drag.value = { id: event.pointerId, x: event.clientX, y: event.clientY, start: viewport.value }
  canvas.value.setPointerCapture(event.pointerId)
}
function move(event) {
  const d = drag.value
  if (!d || d.id !== event.pointerId) return
  const pixels = world(d.start)
  moveTo({ x: d.start.x - (event.clientX - d.x) / pixels, y: d.start.y - (event.clientY - d.y) / pixels }, d.start.zoom)
}
function up(event) {
  const d = drag.value
  if (!d || d.id !== event.pointerId) return
  drag.value = null
  if (d.start !== viewport.value) moveTo(viewport.value, viewport.value.zoom, 120)
}

function reset() {
  if (!canvas.value?.clientWidth) return
  const { w, h, ratio } = dimensions()
  const route = stops.value.filter(Boolean).map(project)
  const bottom = route.length && !ui.collapsed ? Math.min(150, h * .32) : 0
  let center = home
  let level = w < 700 ? 9 : 10
  if (route.length) {
    const xs = route.map(p => p.x), ys = route.map(p => p.y)
    const minX = Math.min(...xs), maxX = Math.max(...xs)
    const minY = Math.min(...ys), maxY = Math.max(...ys)
    center = { x: (minX + maxX) / 2, y: (minY + maxY) / 2 }
    level = 13
    while (level > 3 && ((maxX - minX) * world({zoom:level, ratio}) > w - 164 ||
        (maxY - minY) * world({zoom:level, ratio}) > h - bottom - 135)) level--
  }
  if (!center) return
  const pixels = world({zoom:level, ratio})
  const target = { x: center.x, y: center.y + bottom / (2 * pixels) }
  if (mode.value === 'live') base.value.center(coordinates(target), level)
  else moveTo(target, level, 100)
}
watch(()=>ui.collapsed,reset,{flush:'post'})
defineExpose({ zoom, reset })

async function locate(name, region) {
  const key = JSON.stringify([ui.user,name,region])
  const cached=positionCache.get(key)
  if (cached) return cached
  try {
    const result = await request('/api/location/places?' + new URLSearchParams({ keywords: name, city: region, limit: 3 }))
    const places = (result.places || []).filter(p => valid(p) && p.coordinateSystem === 'GCJ-02')
    const place = places.find(p => p.name === name) ||
      places.find(p => p.name?.includes(name)) || (name === region ? places[0] : null)
    if (place) positionCache.set(key, place)
    return place
  } catch { return null }
}
watch([city, retry], async ([name], _, onCleanup) => {
  let stale = false
  onCleanup(() => { stale = true })
  home = null
  stops.value = []
  ui.selectedPoint = null
  pending?.abort()
  clearTimeout(timer)
  viewport.value = null
  if (frame.value) URL.revokeObjectURL(frame.value.url)
  frame.value = null
  failed.value = false
  const center = centers[name.replace(/市$/, '')]
  const place = center ? { lon: center[0], lat: center[1] } : await locate(name, name)
  if (stale) return
  if (place) home = project(place)
  else if (!stops.value.some(Boolean)) failed.value = true
  if (!stops.value.some(Boolean)) reset()
}, { immediate: true })

watch([city, () => props.points, retry], async ([name, items], _, onCleanup) => {
  let stale = false
  onCleanup(() => { stale = true })
  stops.value = []
  emit('route', [])
  const results = Array(items.length).fill(null)
  const lookups=new Map()
  let cursor=0
  async function worker() {
    while (!stale && cursor<items.length) {
      const index=cursor++, item=items[index]
      let point=item
      if (!valid(item) || item.coordinateSystem!=='GCJ-02') {
        if (!lookups.has(item.name)) lookups.set(item.name,locate(item.name,name))
        point=await lookups.get(item.name)
      }
      if (point) results[index]={...item,lon:point.lon,lat:point.lat,city:name}
    }
  }
  await Promise.all(Array.from({length:Math.min(3,items.length)},worker))
  if (stale) return
  stops.value = results
  emit('route', results)
  if (results.length || viewport.value || mode.value === 'live') reset()
}, { immediate: true })

watch([city, () => props.scenicOn], async ([name, enabled], _, onCleanup) => {
  let stale = false
  onCleanup(() => { stale = true })
  spots.value = []
  emit('scenic', [])
  if (!enabled) return
  try {
    const key=JSON.stringify([ui.user,name])
    const cached=scenicCache.get(key)
    const result = cached || await request('/api/map/scenic?' + new URLSearchParams({ place: name, limit: 12, crs: 'GCJ-02' }))
    if (stale || result.coordinateSystem !== 'GCJ-02') return
    if (!cached && result.items?.length) scenicCache.set(key, result)
    spots.value = result.items.filter(valid)
    emit('scenic', spots.value)
  } catch { /* 底图和行程标记独立于景点服务 */ }
}, { immediate: true })

const live = computed(() => mode.value === 'live')
function screen(p) {
  if (live.value) {
    revision.value
    const {x,y} = base.value.pixel(p)
    return {...p,x,y}
  }
  const v = frame.value, pos = project(p)
  return { ...p, x: v.width * v.ratio + (pos.x - v.x) * world(v), y: v.height * v.ratio + (pos.y - v.y) * world(v) }
}
const routePins = computed(() => live.value || frame.value ? stops.value.map(p => p && screen(p)).filter(Boolean) : [])
const nearby = computed(() => {
  if (!live.value && !frame.value) return []
  const labels = []
  for (const p of spots.value.map(screen)) {
    if (routePins.value.some(r => Math.hypot(r.x - p.x, r.y - p.y) < 70)) continue
    if (!labels.some(l => Math.abs(p.x - l.x) < 124 && Math.abs(p.y - l.y) < 36)) labels.push(p)
  }
  return labels
})
const modeNames = {DRIVING:'驾车', WALKING:'步行', CYCLING:'骑行', TRANSIT:'公交'}
const travelMode = computed(() => {
  const preferred = ui.draft?.planning?.details?.transportMode || ui.routeMode
  return modeNames[ui.mapFocus.mode] ? ui.mapFocus.mode : modeNames[preferred] ? preferred : 'DRIVING'
})
const drawn = ref(new Set())
const routing = ref(false)
const segments = computed(() => dailyLegs(stops.value))
const routeCache = new Map()
watch([segments, live, travelMode], async ([legs, active, method], _, cleanup) => {
  const remove = []
  let stale = false
  cleanup(() => { stale = true; remove.forEach(fn => fn()) })
  drawn.value.clear()
  routing.value = active && legs.length > 0
  if (!routing.value) return
  let cursor = 0
  async function worker() {
    while (!stale && cursor < legs.length) {
      const [a,b] = legs[cursor++]
      const key = JSON.stringify([city.value,method,a.lon,a.lat,b.lon,b.lat])
      const line = routeCache.get(key) || await base.value.route(a,b,method,city.value)
      if (stale) return
      if (!line) continue
      if (routeCache.size >= 120) routeCache.delete(routeCache.keys().next().value)
      routeCache.set(key,line)
      remove.push(base.value.drawRoute(line))
      drawn.value.add(a.number)
    }
  }
  await Promise.all([worker(),worker()])
  if (!stale) routing.value = false
}, {flush:'post'})
const path = computed(() => dailyLegs(routePins.value)
  .filter(([a]) => !drawn.value.has(a.number))
  .map(([a,b]) => 'M'+a.x+' '+a.y+' L'+b.x+' '+b.y).join(' '))
const info = computed(() => {
  if (mode.value === 'pending') return '正在加载百度地图…'
  if (!live.value && failed.value && !frame.value) return '高德底图暂不可用'
  if (!live.value && !frame.value) return '正在加载高德地图…'
  const missing = stops.value.filter(p => !p).length
  let text = (live.value ? '百度地图 · ' : '高德地图 · ') + city.value
  if (missing) text += ' · ' + missing + ' 处未定位'
  if (segments.value.length) {
    if (routing.value) text += ' · 规划路线中…'
    else {
      if (drawn.value.size) text += ' · ' + modeNames[travelMode.value] + '路线 ' + drawn.value.size + ' 段'
      if (drawn.value.size < segments.value.length) text += ' · 虚线仅示意'
    }
  }
  return text
})
watch(info, text => emit('note', text), { immediate: true })
// 已有底图时保留上一次成功结果。首次加载失败则由外层展示路线示意图。
watch(() => failed.value && !frame.value, unavailable => {
  if (unavailable) emit('unavailable')
})
onMounted(() => {
  observer = new ResizeObserver(() => {
    if (!canvas.value.clientWidth || !canvas.value.clientHeight) return
    const v = viewport.value
    if (live.value) { revision.value++; return }
    if (!v || (v.w > 900) !== (canvas.value.clientWidth > 900)) reset()
    else if (v.w !== canvas.value.clientWidth || v.h !== canvas.value.clientHeight) moveTo(v, v.zoom)
  })
  observer.observe(canvas.value)
})
onBeforeUnmount(() => {
  disposed = true
  observer?.disconnect()
  pending?.abort()
  clearTimeout(timer)
  if (frame.value) URL.revokeObjectURL(frame.value.url)
})
</script>

<template>
  <div class="amap" ref="canvas" :class="{ moving: drag }" :aria-busy="loading">
    <BaiduBase v-if="mode !== 'static'" ref="base" @ready="switchBase('live')" @change="revision++" @failed="switchBase('static')" />
    <div v-else class="static-touch" @wheel.prevent="wheel" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up"></div>
    <div v-if="live || frame" class="map-image" :class="{interactive:live}" :style="layerStyle">
      <img v-if="frame" :src="frame.url" draggable="false" :alt="city + '高德地图'">
      <svg aria-hidden="true"><path :d="path"/></svg>
      <button v-for="p in nearby" :key="p.name" class="place" :title="p.name"
              :style="{left:p.x+'px',top:p.y+'px'}" @click="ui.selectedPoint=p">{{ p.name }}</button>
      <button v-for="p in routePins" :key="p.number" class="stop" :class="{chosen:ui.selectedPoint?.number===p.number}" :title="p.number+' · '+p.name" :aria-label="p.number+' · '+p.name"
              :style="{left:p.x+'px',top:p.y+'px'}" @click="ui.selectedPoint=p">{{ p.number }}</button>
    </div>
    <button v-if="failed" class="retry" @click="viewport ? loadImage() : retry++">加载失败，重新加载</button>
    <span v-else-if="loading && frame" class="updating">正在更新地图…</span>
  </div>
</template>

<style scoped>
.amap{position:absolute;inset:0;z-index:2;overflow:hidden;touch-action:none;cursor:grab}
.moving{cursor:grabbing}
.map-image{position:absolute;left:50%;top:50%;will-change:transform;overflow:hidden}
.static-touch,.map-image.interactive{position:absolute;inset:0}
.map-image{pointer-events:none}
.map-image button{pointer-events:auto}
.map-image img,.map-image svg{width:100%;height:100%;position:absolute;inset:0;pointer-events:none}
.map-image img{filter:saturate(.72)}
.map-image path{fill:none;stroke:#28536a;stroke-width:3;stroke-dasharray:7 6}
.place,.stop,.retry,.updating{position:absolute;transform:translate(-50%,-50%);background:#fff;color:#202020;border-radius:20px;
  padding:4px 10px;font-size:12px;white-space:nowrap;box-shadow:0 2px 9px #0002;border:1px solid #0002}
.place{max-width:124px;overflow:hidden;text-overflow:ellipsis;font-weight:600}
.place::before{content:'';display:inline-block;width:7px;height:7px;margin-right:5px;background:#28536a;border-radius:50%}
.stop,.place:hover{background:#204963;color:white}
.stop{padding:0;width:30px;height:30px;border:2px solid white;font-weight:700}
.retry,.updating{left:50%;top:50%;padding:8px 16px}
.updating{top:80px;pointer-events:none}
</style>
