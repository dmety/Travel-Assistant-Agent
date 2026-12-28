<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'

const props = defineProps({
  place: { type: String, required: true },
  photos: { type: Array, required: true },
  picked: Set,
  initial: { type: Number, default: 0 }
})
defineEmits(['close','toggle'])

const viewer = ref()
const stage = ref()
const strip = ref()
const photo = ref()
const index = ref(props.initial)
const current = computed(() => props.photos[index.value])
const multiple = computed(() => props.photos.length > 1)
const zoom = ref(false)
const canZoom = ref(false)
const failed = ref(false)
const pad = n => String(n).padStart(2, '0')
let start, observer

function measure() {
  if (!photo.value || !stage.value) return
  canZoom.value = photo.value.naturalWidth > stage.value.clientWidth ||
    photo.value.naturalHeight > stage.value.clientHeight
  if (!canZoom.value) zoom.value = false
}
function centerThumb() {
  const row = strip.value
  const thumb = row?.children[index.value]
  if (thumb) row.scrollLeft = thumb.offsetLeft - (row.clientWidth - thumb.offsetWidth) / 2
}
function show(i) {
  index.value = (i + props.photos.length) % props.photos.length
}
watch(index, () => {
  start = null
  zoom.value = false
  canZoom.value = false
  failed.value = false
  nextTick(centerThumb)
})
async function toggleZoom(event) {
  if (!canZoom.value) return
  const box = photo.value.getBoundingClientRect()
  const x = event ? (event.clientX - box.left) / box.width : .5
  const y = event ? (event.clientY - box.top) / box.height : .5
  zoom.value = !zoom.value
  await nextTick()
  if (!zoom.value || !stage.value) return
  const el = stage.value
  el.scrollLeft = x * el.scrollWidth - el.clientWidth / 2
  el.scrollTop = y * el.scrollHeight - el.clientHeight / 2
}
function begin(event) {
  if (!event.isPrimary || event.button !== 0 || failed.value) return
  const el = stage.value
  el.setPointerCapture(event.pointerId)
  start = { x:event.clientX, y:event.clientY, left:el.scrollLeft, top:el.scrollTop, onImage:event.target === photo.value }
}
function pan(event) {
  if (!start || !zoom.value || !event.isPrimary) return
  stage.value.scrollLeft = start.left + start.x - event.clientX
  stage.value.scrollTop = start.top + start.y - event.clientY
}
function end(event) {
  if (!start || !event.isPrimary) return
  const dx = event.clientX - start.x
  const dy = event.clientY - start.y
  if (Math.hypot(dx,dy) < 6) {
    if (start.onImage) toggleZoom(event)
    else viewer.value.close()
  } else if (!zoom.value && multiple.value && Math.abs(dx) > Math.max(42, Math.abs(dy)*1.5)) {
    show(index.value + (dx > 0 ? -1 : 1))
  }
  start = null
}
onMounted(() => {
  viewer.value.showModal()
  observer = new ResizeObserver(() => { measure(); centerThumb() })
  observer.observe(stage.value)
})
onUnmounted(() => observer?.disconnect())
</script>

<template>
  <dialog ref="viewer" class="lightbox" aria-label="景点实景" @close="$emit('close')"
    @keydown.left.prevent="show(index-1)" @keydown.right.prevent="show(index+1)">
    <header>
      <div class="location"><svg class="ico"><use href="#desk-pin"/></svg>{{place}}</div>
      <span v-if="multiple" class="counter">{{pad(index+1)}} <i/> {{pad(photos.length)}}</span>
      <button v-if="picked && current.name" class="pick" :aria-pressed="picked.has(current.name)"
        :aria-label="(picked.has(current.name)?'取消选择':'选择')+current.name" @click="$emit('toggle',current.name)">
        <svg class="ico" viewBox="0 0 24 24"><path :d="picked.has(current.name)?'M5 12l5 5L20 7':'M5 12h14M12 5v14'"/></svg>
      </button>
      <button v-if="canZoom && !failed" :aria-label="zoom?'适应窗口':'查看原尺寸'" :aria-pressed="zoom" @click="toggleZoom()">
        <svg class="ico" viewBox="0 0 24 24"><circle cx="10" cy="10" r="7"/><path d="m15 15 6 6M7 10h6"/><path v-if="!zoom" d="M10 7v6"/></svg>
      </button>
      <button aria-label="关闭实景" autofocus @click="viewer.close()">
        <svg class="ico" viewBox="0 0 24 24"><path d="m6 6 12 12M18 6 6 18"/></svg>
      </button>
    </header>
    <div class="stage-row">
      <button v-if="multiple" aria-label="上一处看点" @click="show(index-1)"><svg class="ico"><use href="#desk-arrow"/></svg></button>
      <div ref="stage" class="stage" :class="{zoom, canZoom}" @pointerdown="begin" @pointermove="pan" @pointerup="end" @pointercancel="start=null">
        <img v-if="!failed" ref="photo" :key="current.image" :src="current.image" :alt="current.name || place"
          draggable="false" @load="measure" @error="failed=true; zoom=false">
        <span v-else>图片暂不可用</span>
      </div>
      <button v-if="multiple" aria-label="下一处看点" @click="show(index+1)"><svg class="ico"><use href="#desk-arrow"/></svg></button>
    </div>
    <footer>
      <div class="info" aria-live="polite">
        <strong>{{current.name || place}}</strong>
        <small><a v-if="current.sourceUrl" :href="current.sourceUrl" target="_blank" rel="noopener">{{current.credit}}</a><template v-else>高德地图</template>
          <a v-if="current.licenseUrl" :href="current.licenseUrl" target="_blank" rel="noopener"> 许可</a>
        </small>
      </div>
      <nav v-if="multiple" ref="strip" aria-label="相册缩略图">
        <button v-for="(p,i) in photos" :key="p.image" :aria-label="'查看'+p.name" :aria-current="index===i" @click="show(i)">
          <img :src="p.thumbnail || p.image" alt="" loading="lazy">
        </button>
      </nav>
    </footer>
  </dialog>
</template>

<style scoped>
.lightbox{position:fixed;box-sizing:border-box;inset:0;width:100%;height:100dvh;max-width:none;max-height:none;margin:0;padding:0;border:0;background:#081322ec;color:#fff;overscroll-behavior:contain}
.lightbox::backdrop{background:#05122499;backdrop-filter:blur(14px)}
.lightbox[open]{display:grid;grid-template-rows:auto minmax(0,1fr) auto}
header,.stage-row,.location,.counter,.info,nav{display:flex;align-items:center}
header{padding:12px clamp(14px,2.6vw,56px);gap:10px}
.location{gap:8px;margin-right:auto;font-size:15px;letter-spacing:.05em;min-width:0;line-height:1.45;overflow-wrap:anywhere}
.counter{gap:12px;letter-spacing:.08em;font:14px Georgia,serif;margin-right:12px}
.counter i{width:32px;height:1px;background:#fff6}
button{flex:none;display:grid;place-items:center;border-radius:50%;width:42px;height:42px;background:#ffffff0d;color:#fff;border:1px solid #ffffff42;font-size:20px}
button:hover,button[aria-pressed=true]{background:#fff2}
.pick[aria-pressed=true]{background:#e7f5df;color:#173e34}
button:focus-visible{outline:2px solid #fff;outline-offset:2px}
.stage-row{min-height:0;min-width:0;position:relative;gap:16px;padding:0 2.6vw}
.stage-row button:first-child svg{transform:rotate(180deg)}
.stage{flex:1;display:flex;overflow:hidden;min-width:0;height:100%;user-select:none;touch-action:pan-y pinch-zoom;scrollbar-width:none}
.stage>*{margin:auto}
.stage img{display:block;flex:none;max-height:100%;max-width:100%;width:auto;height:auto;border-radius:5px}
.canZoom img{cursor:zoom-in}
.stage.zoom{overflow:auto;touch-action:pinch-zoom}
.zoom img{max-width:none;max-height:none;cursor:zoom-out}
.zoom:active img{cursor:grabbing}
footer{min-width:0;padding:14px 18px max(18px,env(safe-area-inset-bottom))}
.info{justify-content:center;flex-wrap:wrap;gap:3px 14px;text-align:center}
.info strong{font:600 19px/1.45 var(--serif)}
small{font-size:12px;color:#c2cfc9;max-height:3.2em;overflow:auto;overflow-wrap:anywhere}
a{color:inherit}
a:hover{text-decoration:underline}
nav{position:relative;gap:9px;overflow:auto;scrollbar-width:none;width:fit-content;max-width:min(100%,1050px);margin:10px auto 0;padding:5px;scroll-snap-type:x proximity}
nav button{width:65px;height:45px;border-radius:6px;overflow:hidden;border:0;opacity:.56;scroll-snap-align:center}
nav img{width:100%;height:100%;object-fit:cover}
nav button:is(:hover,[aria-current=true]){opacity:1}
nav button[aria-current=true]{box-shadow:0 0 0 2px #142723,0 0 0 4px white}
@media(max-width:720px){
  header{gap:6px;padding-inline:10px}
  .location{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
  .location svg{display:none}
  .stage-row{padding:0}
  .stage-row button{position:absolute;z-index:1;background:#10241f99}
  .stage-row button:first-child{left:8px}
  .stage-row button:last-child{right:8px}
  .stage-row:has(.zoom) button{display:none}
  button{width:36px;height:36px}
  .location{font-size:13px}
  .counter{gap:6px;margin-right:2px}
  .counter i{width:15px}
  .info{flex-direction:column}
  nav button{width:52px;height:42px}
}
@media(max-height:510px){
  header,footer{padding-block:6px}
  nav{display:none}
  .info strong{font-size:16px}
}
@media(prefers-reduced-motion:no-preference){
  .lightbox[open],.stage:not(.zoom) img{animation:focus-in .36s cubic-bezier(.2,.7,.2,1)}
  @keyframes focus-in{from{opacity:0;transform:scale(.975)}}
}
</style>
