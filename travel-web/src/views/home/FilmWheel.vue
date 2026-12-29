<script setup>
import { computed, ref, watch } from 'vue'

const props = defineProps({
  films: { type:Array, required:true },
  index: { type:Number, required:true },
  progress: Number
})
const emit = defineEmits(['select'])
const pending = new WeakMap()
function clearThumb(img) {
  clearTimeout(pending.get(img))
  pending.delete(img)
}
function loadThumb(img, {value, oldValue}) {
  if (value === oldValue) return
  clearThumb(img)
  img.src = value
  if (!value.startsWith('/api/attractions/home-film?')) return
  pending.set(img, setTimeout(() => {
    if (!img.naturalWidth) img.src = value + '&local=true'
    pending.delete(img)
  }, 5000))
}
const vThumb = {mounted:loadThumb, updated:loadThumb, unmounted:clearThumb}
const rail = ref(null)
const cursor = ref(props.index)
const offset = ref(0)
const dragging = ref(false)
const wrap = n => (n % props.films.length + props.films.length) % props.films.length
let gesture
let wheelDelta = 0
let lastWheel = 0
let lastStep = -Infinity

// A continuous slot number lets the last shot slide into the first without reversing.
watch(() => props.index, i => {
  const steps = wrap(i - cursor.value)
  cursor.value += steps > props.films.length / 2 ? steps - props.films.length : steps
})
watch(() => props.films, () => {
  cancel()
  cursor.value = props.index
})
const slots = computed(() => {
  const center = cursor.value + offset.value
  const result = []
  for (let slot = Math.round(center)-3; slot <= Math.round(center)+3; slot++) {
    const distance = slot - center
    const depth = Math.min(3, Math.abs(distance))
    const i = wrap(slot)
    const hidden = depth > Math.min(2.5, props.films.length / 2)
    result.push({
      slot, i, film:props.films[i], hidden,
      style:{
        '--x': (distance * (109 - 5 * depth)) + '%',
        '--y': (depth * depth * 6) + '%',
        '--angle': (distance * 4) + 'deg',
        '--size': 1 - depth * .116,
        opacity: hidden ? 0 : 1 - depth * .22,
        zIndex:Math.round(100 - depth * 20)
      }
    })
  }
  return result
})

function choose(slot) {
  cursor.value = slot
  emit('select', wrap(slot))
}
function down(e) {
  if (!e.isPrimary || e.button !== 0) return
  const button = e.target.closest('button')
  gesture = {id:e.pointerId, start:e.clientX, slot:button ? Number(button.dataset.slot) : null,
             width:rail.value.querySelector('button').offsetWidth}
  rail.value.setPointerCapture(e.pointerId)
}
function drag(e) {
  if (gesture?.id !== e.pointerId) return
  const dx = gesture.start - e.clientX
  if (!dragging.value && Math.abs(dx) < 5) return
  dragging.value = true
  offset.value = dx / gesture.width
}
function release(e) {
  if (gesture?.id !== e.pointerId) return
  const delta = offset.value
  const target = dragging.value
    ? cursor.value + (Math.abs(delta) < .24 ? 0 : Math.sign(delta) * Math.max(1, Math.round(Math.abs(delta))))
    : gesture.slot
  cancel()
  if (target !== null) choose(target)
}
function cancel() {
  gesture = null
  dragging.value = false
  offset.value = 0
}
function wheel(e) {
  if (e.ctrlKey || gesture) return
  const d = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY
  if (!d) return
  e.preventDefault()
  const now = performance.now()
  if (now - lastWheel > 150 || Math.sign(d) !== Math.sign(wheelDelta)) wheelDelta = 0
  lastWheel = now
  if (now - lastStep < 280) return
  wheelDelta += d * (e.deltaMode ? 32 : 1)
  if (Math.abs(wheelDelta) >= 32) {
    choose(cursor.value + Math.sign(d))
    wheelDelta = 0
    lastStep = now
  }
}
</script>

<template>
  <div ref="rail" class="filmstrip" :class="{dragging}" role="group" aria-label="切换风景" tabindex="0"
       @pointerdown="down" @pointermove="drag" @pointerup="release" @pointercancel="cancel"
       @lostpointercapture="cancel" @wheel="wheel"
       @keydown.left.prevent="choose(cursor-1)" @keydown.right.prevent="choose(cursor+1)">
    <button v-for="s in slots" :key="s.slot" type="button" :style="s.style" :data-slot="s.slot"
            :aria-hidden="s.hidden" :inert="s.hidden" tabindex="-1"
            :aria-label="'切换到'+s.film.name" :aria-pressed="s.slot===cursor"
            @click.prevent="!$event.detail && choose(s.slot)">
      <img v-if="s.film.thumb || s.film.image" v-thumb="s.film.thumb || s.film.image" alt="" draggable="false">
      <small v-else>{{s.film.name}}</small>
      <span v-if="s.slot!==cursor" aria-hidden="true">{{s.film.name}}</span>
      <i v-else><b :style="{transform:'scaleX('+progress+')'}"/></i>
    </button>
  </div>
</template>

<style scoped>
.filmstrip {
  justify-self:center; position:relative; overflow:clip; overflow-clip-margin:5px; width:min(100%,clamp(340px,40vw,620px));
  height:var(--wheel-height); user-select:none; touch-action:pan-y pinch-zoom;
  cursor:grab; outline-offset:1px; border-radius:16px;
}
.filmstrip button {
  position:absolute; top:43%; left:50%; width:20%; aspect-ratio:1.75;
  transform:translate(-50%,-50%) translate(var(--x),var(--y)) rotate(var(--angle)) scale(var(--size));
  transition:transform .48s cubic-bezier(.2,.78,.2,1),opacity .32s,box-shadow .25s;
  border-radius:7px; background:#15343a; box-shadow:0 3px 14px #0004;
  color:white; cursor:grab; padding:0; border:0;
}
.filmstrip button[aria-pressed=true] { box-shadow:0 0 0 2px #10232766,0 0 0 4px white,0 5px 20px #00142263; }
.filmstrip img { display:block; width:100%; height:100%; object-fit:cover; border-radius:inherit; pointer-events:none; }
.filmstrip span,.filmstrip small {
  position:absolute; inset:0; display:grid; place-items:center; overflow:hidden;
  font-size:clamp(10px,.85vw,13px); font-weight:550; text-shadow:0 1px 4px #000;
}
.filmstrip span { border-radius:inherit; background:#04192373; opacity:0; transition:opacity .2s; }
.filmstrip i { position:absolute; bottom:-12px; left:0; width:100%; height:2px; background:#fff5; border-radius:2px; }
.filmstrip b { display:block; height:100%; background:white; transform-origin:left; transition:transform .26s linear; }
.dragging,.dragging button { cursor:grabbing; }
.dragging button { transition:none; }
@media(hover:hover) {
  .filmstrip:not(.dragging) button:not([inert]):hover { opacity:1 !important; }
  .filmstrip:not(.dragging) button:hover span { opacity:1; }
}
@media(max-width:680px) {
  .filmstrip { grid-column:1/-1; width:min(100%,400px); }
  .filmstrip button { border-radius:5px; aspect-ratio:1.5; }
}
@media(max-height:500px) and (min-width:560px) {
  .filmstrip { grid-column:2; grid-row:1; width:min(100%,295px); }
}
</style>
