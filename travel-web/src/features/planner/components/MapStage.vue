<script setup>
import { ref, computed, onMounted, watch, nextTick } from 'vue';
import { plannerUi as ui } from '../../../stores/planner.js';
import PaperLines from '../../../components/PaperLines.vue';
import { usePlannerMap } from '../usePlannerMap.js';
import { dailyLegs, rememberDay, requestedStops } from '../routeDays.js'
import { ticketLabel } from '../ticketLabel.js'
import AmapLayer from './AmapLayer.vue';
const stage=ref(null);
const layer=ref(null);
const city=computed(()=>ui.draftCity || ui.browseCity || ui.city || new URLSearchParams(location.search).get('city') || '武汉');
const routePoints=ref([]);
const unavailable = ref(false)
function showSketch() {
  unavailable.value = true
  scenic.value = []
  routePoints.value = []
  reset()
}
function retryMap() {
  note.value = '正在重新加载地图…'
  unavailable.value = false
}
const links=computed(()=>{
  const mode = ['WALKING','DRIVING','TRANSIT','CYCLING'].includes(ui.mapFocus.mode)
    ? ui.mapFocus.mode : ui.draft?.planning?.details?.transportMode || ui.routeMode
  const method = {WALKING:'walk',CYCLING:'ride',TRANSIT:'bus'}[mode] || 'car'
  const endpoint=p=>[p.lon,p.lat,p.name].join(',')
  return dailyLegs(amap.value ? routePoints.value : points.value).map(([a,b])=>({
    label:a.number+'→'+b.number,
    title:a.name+' → '+b.name,
    url:amap.value ? 'https://uri.amap.com/navigation?' + new URLSearchParams({
      from:endpoint(a), to:endpoint(b), mode:method, city:city.value, coordinate:'gaode', callnative:'0'
    }) : 'https://api.map.baidu.com/direction?' + new URLSearchParams({
      origin:a.name,destination:b.name,mode:(mode || 'DRIVING').toLowerCase(),region:city.value,output:'html',src:'travel-assistant'
    })
  }))
})
const poolCount=computed(()=>{ const used=new Set((ui.draft?.dailySchedules || []).flatMap(d=>(d.items || []).map(i=>i.name))); return (ui.draft?.candidates || []).filter(c=>!used.has(c.name)).length; });
const {live,amap,points:scheduled,note,scenicOn,scenic,pins,transform,dragging,zoom,wheel,down,move,up,reset,select,toggleScenic,mount}=usePlannerMap();
const requested = computed(() => requestedStops(
  ui.messages.findLast(m=>m.role==='user')?.text, Number(ui.mapFocus.day), scheduled.value))
const preview = ref(true)
const previewing = computed(() => preview.value && requested.value.length > 0 && amap.value && !unavailable.value)
const points = computed(() => previewing.value ? requested.value : scheduled.value)
function togglePreview() {
  ui.selectedPoint = null
  preview.value = !preview.value
}
const days=computed(()=>ui.draft?.dailySchedules || [])
const lines=computed(()=>pins.value.slice(1).flatMap((pin,i)=>{
  const prev=pins.value[i]
  return pin.day===prev.day ? [{prev,pin}] : []
}))
const dateRail = ref()
const activeIndex = computed(() => points.value.findIndex(p => p.day === ui.selectedPoint?.day && p.number === ui.selectedPoint?.number))
const currentStop = computed(() => points.value[activeIndex.value])
function stepStop(delta) {
  const item = points.value[activeIndex.value + delta]
  if (item) select(item)
}
watch(() => ui.mapFocus.day, async () => {
  await nextTick()
  const bar = dateRail.value
  const active = bar?.querySelector('[aria-pressed=true]')
  if (!active) return
  const delta = active.getBoundingClientRect().left - bar.getBoundingClientRect().left
  bar.scrollBy({left:delta-(bar.clientWidth-active.offsetWidth)/2,
    behavior:matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth'})
}, {immediate:true})
function focusDay(day) {
  rememberDay(ui.draft, day)
  ui.selectedPoint=null
  ui.mapFocus={day,mode:'OVERVIEW'}
  if ((!amap.value || unavailable.value) && !live.value) reset()
}
function changeZoom(factor) {
  if (layer.value) layer.value.zoom(factor);
  else zoom(factor);
}
onMounted(()=>mount(stage.value));
function drawer(kind) { ui.drawer=kind; }
</script>
<template>
<div ref="stage" :class="['map-stage',{ 'has-bmap':live,dragging }]" id="mapStage">
  <PaperLines class="map-paper" aria-hidden="true" />
  <AmapLayer v-if="amap && !unavailable" @unavailable="showSketch" ref="layer" :city="city" :points="points" :scenic-on="scenicOn"
             @scenic="scenic=$event" @note="note=$event" @route="routePoints=$event" />
  <div v-else-if="amap === false || unavailable" class="map-viewport" :style="transform" @wheel.prevent="wheel" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up">
<svg class="map-svg" viewBox="0 0 1440 840" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
        <!-- 水域：放大后不再是光秃秃的地名，用令牌色的湖面 + 岸线 + 支流补齐地貌 -->
        <g fill="var(--water-fill)" stroke="var(--water-stroke)" stroke-width="1.4" opacity=".72">
          <path d="M170 316 C196 288 248 278 292 292 C332 305 350 336 332 362 C312 390 258 398 216 382 C180 369 156 344 170 316 Z"/>
          <path d="M936 636 C972 610 1032 606 1076 626 C1118 645 1132 680 1106 700 C1074 724 1006 722 970 700 C938 681 918 656 936 636 Z"/>
          <path d="M548 132 C570 116 606 114 626 128 C646 142 642 166 620 176 C594 188 558 178 548 158 C543 148 543 139 548 132 Z"/>
        </g>
        <g fill="none" stroke="var(--water-stroke)" stroke-width="1.1" opacity=".5">
          <path d="M332 344 C386 352 418 388 468 404 S548 420 580 396"/>
          <path d="M1106 668 C1150 660 1192 628 1230 600"/>
          <path d="M626 148 C668 140 706 118 748 96"/>
        </g>
      </svg>
    <svg v-if="!live" :key="'line-'+ui.mapFocus.day" class="route-sketch" aria-hidden="true">
      <line v-for="{prev,pin} in lines" :key="pin.number" :x1="prev.x+'%'" :y1="prev.y+'%'" :x2="pin.x+'%'" :y2="pin.y+'%'"/>
    </svg>
    <div v-if="!live" :key="ui.mapFocus.day" class="pin-layer"><button v-for="p in pins" :key="p.number" :aria-label="p.number+' · '+p.name" :class="['pin',{'is-active':ui.selectedPoint?.number === p.number}]" :style="{left:p.x+'%',top:p.y+'%'}" :title="p.name" @click.stop="select(p)"><span>{{ p.number }}</span></button></div>
  </div>
  <div id="bmap"></div>
  <div class="route-bar">
    <b>{{city}}</b>
    <nav v-if="days.length" ref="dateRail" aria-label="地图日期">
      <button :aria-pressed="!ui.mapFocus.day" @click="focusDay(0)">全程</button>
      <button v-for="d in days" :key="d.dayIndex" :aria-pressed="ui.mapFocus.day===d.dayIndex"
        @click="focusDay(d.dayIndex)">第{{d.dayIndex}}天</button>
    </nav>
    <button v-if="requested.length && amap && !unavailable" @click="togglePreview">{{previewing?'查看原计划':'预览指定路线'}}</button>
    <a v-for="link in links" :key="link.label" :href="link.url" :title="link.title" target="_blank" rel="noopener noreferrer">{{link.label}} 导航 ↗</a>
  </div>
  <div class="map-note" role="status">
    <span v-if="previewing">指定路线预览 · 含未排入景点 · </span>
    <span v-else-if="ui.mapFocus.day && points.length===1">当天仅 1 站 · </span>
    {{unavailable || (amap===false && !live) ? '示意图 · 非实际位置' : note}}
    <button v-if="unavailable" class="map-retry" @click="retryMap">重试底图</button>
  </div>
  <div v-if="!points.length && (days.length || (amap===false && !live))" class="no-route">
    <svg class="ico"><use href="#i-route"/></svg>
    <strong>{{days.length && ui.mapFocus.day?'今天自由活动':'还没有可展示的路线'}}</strong>
    <button v-if="ui.mapFocus.day" @click="focusDay(0)">查看全程 →</button>
    <button v-else @click="ui.board=ui.draft?'draft':'popular'">{{ui.draft?'返回计划':'探索目的地'}} →</button>
  </div>
  <div class="map-controls"><button class="map-ctrl" aria-label="放大" @click="changeZoom(1.3)">＋</button>
    <button class="map-ctrl" aria-label="缩小" @click="changeZoom(1/1.3)">−</button><button class="map-ctrl" aria-label="归位" @click="layer ? layer.reset() : reset()">↺</button></div>
  <div class="fabs"><button v-if="(amap && !unavailable) || live" class="fab" :class="{on:scenicOn}" :aria-pressed="scenicOn" @click="toggleScenic">景点 <b>{{ scenic.length }}</b></button>
    <button class="fab" @click="drawer('pool')">待规划 <b>{{ poolCount }}</b></button>
    <button class="fab clay" @click="drawer('pending')">待你定 <b>{{ (ui.draft?.questions || []).length + (ui.voteBoard?.tie ? 1 : 0) }}</b></button></div>
  <div :class="['spot-card',{open:!!ui.selectedPoint}]"><template v-if="ui.selectedPoint">
    <button class="x" aria-label="关闭地点" @click="ui.selectedPoint=null">×</button>
    <div v-if="currentStop" class="stop-switch">
      <span>第 {{currentStop.day}} 天 · 第 {{currentStop.stopIndex+1}} 站</span>
      <button aria-label="上一站" :disabled="activeIndex===0" @click="stepStop(-1)">←</button>
      <button aria-label="下一站" :disabled="activeIndex===points.length-1" @click="stepStop(1)">→</button>
    </div>
    <h3 :key="ui.selectedPoint.number || ui.selectedPoint.name" aria-live="polite">{{ ui.selectedPoint.name }}</h3>
    <p>{{ [ui.selectedPoint.city,ui.selectedPoint.address,ticketLabel(ui.selectedPoint,''),ui.selectedPoint.openTime==='未知'?'':ui.selectedPoint.openTime].filter(Boolean).join(' · ') }}</p>
    <a v-if="amap" :href="'https://uri.amap.com/search?keyword=' + encodeURIComponent(ui.selectedPoint.name) + '&amp;city=' + encodeURIComponent(ui.selectedPoint.city || city) + '&amp;callnative=0'" target="_blank" rel="noopener noreferrer">在高德地图查看地点和导航</a>
    <a v-else :href="'https://map.baidu.com/search/' + encodeURIComponent(ui.selectedPoint.name)" target="_blank" rel="noopener noreferrer">在百度地图查看地点和导航</a></template>
  </div>
</div>
</template>
