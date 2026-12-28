<script setup>
import { computed, ref } from 'vue'

const props = defineProps({ slides: { type: Array, required: true } })
const emit = defineEmits(['enter'])
const index = ref(0)
const current = computed(() => props.slides[index.value] || props.slides[0])
const thumbnails = ref(null)
function step(delta, from) {
  const start = from ?? index.value
  index.value = (start + delta + props.slides.length) % props.slides.length
  if (from !== undefined) thumbnails.value.children[index.value].focus({ preventScroll: true })
}
let touch = null
function swipe(event) {
  if (!touch) return
  const point = event.changedTouches[0]
  const dx = point.clientX - touch.clientX
  if (Math.abs(dx) > Math.max(46, Math.abs(point.clientY - touch.clientY) * 1.5)) {
    step(dx < 0 ? 1 : -1)
  }
  touch = null
}
</script>

<template>
  <section v-if="current" class="atlas-cover" aria-label="精选景区" aria-roledescription="轮播图"
    @touchstart.passive="touch = $event.touches.length === 1 ? $event.touches[0] : null"
    @touchend.passive="swipe" @touchcancel="touch = null">
    <div class="exposure" aria-hidden="true">
      <img v-for="slide in slides" :key="slide.id" :src="slide.image" :class="{on:current===slide}"
        :style="{objectPosition:slide.position}" alt="" :fetchpriority="current===slide?'high':'auto'">
    </div>
    <div class="frame" aria-live="polite" aria-atomic="true">
      <div :key="current.id" class="story">
        <p class="where"><svg class="ico"><use href="#desk-pin"/></svg>{{ current.region }} · {{ current.place.city }}
          <i/>{{ current.points.length }} 处看点</p>
        <h2><RouterLink class="open-cover" :to="{path:'/explore',query:{spot:current.id},state:{fromAtlas:true}}"
          @click="emit('enter')">{{ current.place.name }}<svg class="ico"><use href="#desk-arrow"/></svg></RouterLink></h2>
        <p class="line">{{ current.place.description }}</p>
      </div>
    </div>
    <div class="film">
      <div ref="thumbnails" class="stills" role="group" aria-label="切换封面">
        <button v-for="(slide,i) in slides" :key="slide.id" type="button"
          :aria-label="'切换到'+slide.place.name" :aria-pressed="current===slide" @click="index=i"
          @keydown.left.prevent="step(-1,i)" @keydown.right.prevent="step(1,i)">
          <img :src="slide.image" :style="{objectPosition:slide.position}" alt="">
        </button>
      </div>
      <div class="credits">
        <a :href="'https://commons.wikimedia.org/wiki/File:'+current.place.file" target="_blank" rel="noopener">© {{current.place.author}}</a>
        · <a :href="'https://creativecommons.org/licenses/'+current.place.license+'/'" target="_blank" rel="noopener">CC {{current.place.license.toUpperCase().replace('/', ' ')}}</a> · 裁切
      </div>
    </div>
  </section>
</template>

<style scoped>
.atlas-cover{isolation:isolate;position:relative;display:flex;align-items:flex-end;justify-content:space-between;gap:25px;color:#fff;padding:106px var(--margin) clamp(36px,4vw,64px);min-height:clamp(366px,32vw,555px);background:#213748}
.exposure,.exposure img,.exposure:after{position:absolute;inset:0;width:100%;height:100%}
.exposure{z-index:-1;overflow:hidden}
.exposure img{object-fit:cover;opacity:0}
.exposure img.on{opacity:1;z-index:1}
.exposure:after{content:'';z-index:2;background:linear-gradient(180deg,#04121e59,transparent 30%,transparent 55%,#04132185),linear-gradient(85deg,#081b28b8,transparent 68%)}
.frame{min-width:0;text-shadow:0 2px 16px #00101e60}
.where,.open-cover,.stills{display:flex;align-items:center}
.where{gap:9px;letter-spacing:.11em;font-size:14px}
.where .ico{font-size:17px}
.where i{width:32px;height:1px;background:#fffb;margin:0 5px}
h2{font:600 clamp(54px,5.25vw,94px)/1.25 var(--serif);letter-spacing:.065em;margin:15px 0}
.open-cover{width:fit-content;gap:.35em}
.open-cover .ico{transform:rotate(-45deg);font-size:.5em}
.open-cover:after{content:"";position:absolute;inset:0}
.film{position:relative;z-index:1}
.line{font-size:clamp(15px,1.16vw,19px);letter-spacing:.055em}
.stills{gap:10px;justify-content:flex-end}
.stills button{position:relative;display:block;width:clamp(68px,6.2vw,108px);aspect-ratio:1.58;border-radius:7px;outline-offset:5px}
.stills button:after{position:absolute;inset:0;content:"";border-radius:inherit;box-shadow:inset 0 0 0 1px #fff5}
.stills button[aria-pressed=true]:after{inset:-4px;box-shadow:inset 0 0 0 2px #fff;border-radius:10px}
.stills img{width:100%;height:100%;display:block;object-fit:cover;border-radius:inherit}
.stills button:not(:hover,[aria-pressed=true]) img{filter:brightness(.78)}
.credits{font-size:11px;color:#ffffffe0;text-align:right;margin-top:17px;text-shadow:0 1px 4px #0009}
.credits a:hover{text-decoration:underline}
@media(prefers-reduced-motion:no-preference){
  .exposure img{transition:opacity .65s ease,transform .8s var(--ease);transform:scale(1.045)}
  .exposure img.on{transform:none}
  .story>*{animation:rise .58s var(--ease) backwards}
  .story h2{animation-delay:.05s}
  .story .line{animation-delay:.1s}
  .stills img,.open-cover .ico{transition:filter .24s,translate .36s var(--ease)}
  .open-cover:hover .ico{translate:12% -12%}
  @keyframes rise{from{opacity:0;transform:translateY(15px)}}
}
@media(max-width:830px){
  .atlas-cover{align-items:flex-start;flex-direction:column;justify-content:flex-end;min-height:386px;padding-block:90px 21px;gap:26px}
  .stills{justify-content:flex-start;gap:11px}
  .stills button{width:clamp(52px,16vw,78px)}
  .exposure:after{background:linear-gradient(#04121e69,transparent 30%,#04132185),linear-gradient(75deg,#081b28a1,transparent)}
  .credits{text-align:left;margin-top:12px;font-size:10px}
  .where{font-size:12px;gap:6px}
  h2{font-size:clamp(34px,9.7vw,52px);margin:11px 0}
  .line{font-size:14px;letter-spacing:.025em;text-wrap:balance}
}
</style>
