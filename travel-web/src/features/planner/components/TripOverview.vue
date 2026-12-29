<script setup>
import { computed, ref, watch, nextTick } from 'vue'
import { rememberDay, planPosition } from '../routeDays.js'
import { plannerUi as ui } from '../../../stores/planner.js'
import { moveStop, canUndoStop, undoStop } from '../scheduleOrder.js'
import { editPlan, openSave, regenerate, exportText, exportPdf, recommendPlace } from '../actions.js'
import { albumCover, highlights, recommendations, shortCity } from '../discovery.js'
import { ticketLabel } from '../ticketLabel.js'
const emit = defineEmits(['show'])
const days = computed(() => ui.draft?.dailySchedules || [])
const stops = computed(() => days.value.reduce((n, day) => n + (day.items?.length || 0), 0))
const number = n => String(n).padStart(2, '0')
const selected = ref(0)
const rail = ref()
const reverse = ref(false)
const current = computed(() => days.value[selected.value - 1])
const visibleDays = computed(() => current.value ? [current.value] : days.value)
function dateLabel(date, year = false) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date)
  if (!match) return date
  return (year ? match[1]+'年' : '') + Number(match[2])+'月'+Number(match[3])+'日'
}
const period = computed(() => {
  const first = days.value[0]?.date, last = days.value.at(-1)?.date
  if (!first || !last) return ''
  if (first === last) return dateLabel(first,true)
  const crossYear = first.slice(0,4) !== last.slice(0,4)
  return dateLabel(first,crossYear) + ' — ' + dateLabel(last,crossYear)
})
function selectDay(index, focus = false) {
  if (index < 0 || index > days.value.length) return
  const pane = rail.value?.closest('.desk-content')
  if (pane && index !== selected.value && rail.value.getBoundingClientRect().top <= pane.getBoundingClientRect().top + 1) {
    pane.scrollTop += rail.value.previousElementSibling.getBoundingClientRect().bottom - pane.getBoundingClientRect().top
  }
  reverse.value = index < selected.value
  selected.value = index
  rememberDay(ui.draft, current.value?.dayIndex ?? 0)
  const button = rail.value?.children[index]
  if (!button) return
  if (focus) button.focus({preventScroll:true})
  rail.value.scrollTo({left:button.offsetLeft - (rail.value.clientWidth-button.offsetWidth)/2,
    behavior:matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth'})
}
watch(() => ui.draft, draft => {
  selected.value = planPosition(draft)
  nextTick(() => { if (ui.draft === draft && draft) selectDay(selected.value) })
}, {immediate:true})
let swipe
function beginSwipe(event) {
  const point = event.touches[0]
  swipe = event.touches.length === 1 && point.clientX > 24 && point.clientX < window.innerWidth-24
    && !event.target.closest('button, .day-rail') ? point : null
}
function finishSwipe(event) {
  const start = swipe
  swipe = null
  if (!start || event.touches.length || drag.value || days.value.length < 2) return
  const end = event.changedTouches[0]
  const dx = end.clientX-start.clientX
  if (Math.abs(dx) > Math.max(52, Math.abs(end.clientY-start.clientY)*1.6))
    selectDay(selected.value + (dx < 0 ? 1 : -1))
}
const rowKeys = new WeakMap()
let serial=0
function rowKey(item) {
  if (!rowKeys.has(item)) rowKeys.set(item,++serial)
  return rowKeys.get(item)
}
const photos = ref(new Map())
const cityOf = item => shortCity(item.city || ui.draftCity)
const key = item => cityOf(item) + '/' + item.name
function info(item) {
  const open = item.openTime
  const hours = open && open.length <= 24 && !/未知|未返回|过期|未核验|有效期/.test(open) ? open : ''
  return [ticketLabel(item, ''), hours].filter(Boolean).join(' · ')
}
async function loadStop(item) {
  const city = cityOf(item)
  const id = key(item)
  if (photos.value.has(id)) return
  const place = highlights.find(p => p.city===city && p.name===item.name) ||
    {city, name:item.name, tag:item.level, description:item.description}
  try {
    const items = await recommendations(place)
    if (items.length) photos.value.set(id, {place, image:place.image || albumCover(items).image})
  } catch { /* 离线图片不影响行程文字 */ }
}
const editable = computed(() => ui.showActions && !ui.busy && !ui.saving)
const drag = ref(null)
const cover = computed(() => {
  for (const day of visibleDays.value) {
    for (const item of day.items || []) {
      const image = photos.value.get(key(item))?.image || highlights.find(p=>key(p)===key(item))?.image
      if (image) return image
    }
  }
  return highlights.find(p=>p.city===shortCity(ui.draftCity))?.image
})
watch(current, day => day?.items?.forEach(loadStop), {immediate:true})
function mapDay(day=0) {
  if (day) rememberDay(ui.draft, day)
  ui.mapFocus={day,mode:'OVERVIEW'}
  ui.selectedPoint=null
  emit('show','map')
}
function move(day, from, to) {
  if (!editable.value || from===to || !day.items[from] || !day.items[to]) return
  moveStop(ui.draft,day,from,to)
  updateOrder()
}
function undo(day) {
  if (!editable.value || !canUndoStop(day)) return
  undoStop(ui.draft,day)
  updateOrder()
}
function updateOrder() {
  ui.selectedPoint=null
  ui.draftStatus=ui.draft.reordered ? '顺序已调整 · 未保存' : '草案未保存'
  ui.canPdf=!ui.draft.reordered && !!(ui.draft.guideText || ui.draft.advice)
}
function startDrag(event,day,index) {
  event.dataTransfer.effectAllowed='move'
  event.dataTransfer.setData('text/plain',day.items[index].name)
  drag.value={day,index,target:index}
}
function drop(day,index) {
  if (drag.value?.day===day) move(day,drag.value.index,index)
  drag.value=null
}
function expand(day, event) {
  if (event.target.open) day.items?.forEach(loadStop)
}
</script>
<template>
  <section class="folio" @touchstart.passive="beginSwipe" @touchend.passive="finishSwipe" @touchcancel="swipe=null">
    <header>
      <Transition name="panorama">
        <img v-if="cover" :key="cover" class="landscape" :src="cover" alt="">
      </Transition>
      <svg class="paper-flight" viewBox="0 0 240 86" aria-hidden="true">
        <path class="trail" d="M2 76C53 81 96 14 130 42S97 78 110 52 165 69 209 19" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-dasharray="2 6"/>
        <path class="plane" fill="currentColor" d="M198 13 234 2 219 34 215 20 227 8 212 17Z"/>
      </svg>
      <div>
        <small class="journal-label">出逃计划 <span/> {{ui.draftStatus}}</small>
        <h1>{{ui.draftCity}}</h1>
        <p>{{days.length}} 天 <i/> {{stops}} 站<template v-if="period"><i/>{{period}}</template></p>
      </div>
    </header>
    <nav aria-label="行程操作">
      <button @click="mapDay()"><svg class="ico"><use href="#i-map"/></svg>全程地图</button>
      <button :disabled="ui.busy" @click="editPlan()"><svg class="ico"><use href="#i-edit"/></svg>调整行程</button>
      <button :disabled="ui.busy" @click="regenerate">换一版</button>
      <button v-if="ui.canPdf" @click="exportPdf()">PDF ↓</button>
      <button v-if="ui.canExport" @click="exportText()">TXT ↓</button>
      <button v-if="ui.showActions" class="save" :disabled="ui.busy" @click="openSave">保存行程</button>
    </nav>
    <div v-if="days.length>1" ref="rail" class="day-rail" role="group" aria-label="浏览行程"
      :style="{'--selected':selected}">
      <button v-for="(label,index) in ['全程',...days.map(d=>'DAY '+number(d.dayIndex))]" :key="index"
        :aria-pressed="index===selected" @click="selectDay(index)"
        @keydown.left.prevent="selectDay(index-1,true)" @keydown.right.prevent="selectDay(index+1,true)">
        {{label}}
      </button>
    </div>
    <Transition :name="reverse?'day-back':'day-next'" mode="out-in">
    <div :key="selected" :class="{single:current}">
    <details v-for="day in visibleDays" :key="day.dayIndex" :open="!!current" @toggle="!current && expand(day,$event)">
      <summary>
        <em><small>DAY</small>{{ number(day.dayIndex) }}</em>
        <div>
          <time v-if="day.date" :datetime="day.date">{{day.date}}</time>
          <h3>
            <template v-for="(item,j) in day.items" :key="j">
              <svg v-if="j" class="ico"><use href="#desk-arrow"/></svg>{{item.name}}
            </template>
            {{day.items?.length?'':'自由活动'}}
          </h3>
        </div>
      </summary>
      <div v-if="day.items?.length" class="day-tools">
        <span><time v-if="current && day.date" :datetime="day.date">{{dateLabel(day.date)}} · </time>{{day.items.length}} 站</span>
        <button v-if="editable && canUndoStop(day)" class="undo" aria-label="撤销当天上一次调序" @click="undo(day)">
          <svg viewBox="0 0 20 20" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.6" aria-hidden="true"><path d="M8 3 3 8l5 5M3 8h9a5 5 0 0 1 0 10H9"/></svg>撤销
        </button>
        <button @click="mapDay(day.dayIndex)">当天地图 ↗</button>
      </div>
      <p v-else-if="current" class="free"><time v-if="day.date" :datetime="day.date">{{dateLabel(day.date)}} · </time>自由活动</p>
      <TransitionGroup name="route" tag="div">
      <div v-for="(item,i) in day.items" :key="rowKey(item)" class="stop" :style="{'--step': Math.min(i,5)}"
        :class="{moving:drag?.day===day && drag.index===i, landing:drag?.day===day && drag.target===i && drag.index!==i,
          before:drag?.index>i}"
        :draggable="editable && day.items.length>1"
        @dragstart="startDrag($event,day,i)" @dragend="drag=null"
        @dragover.prevent="drag?.day===day && (drag.target=i)" @drop.prevent="drop(day,i)">
        <span class="order">{{number(i+1)}}</span>
        <button v-if="photos.has(key(item))" :aria-label="'查看'+item.name+'实景'" @click="recommendPlace(photos.get(key(item)).place)">
          <img draggable="false" :src="photos.get(key(item)).image" :alt="item.name" loading="lazy" @error="photos.delete(key(item))">
        </button>
        <div><b>{{item.name}}</b>
          <p v-if="info(item)">{{info(item)}}</p>
          <p v-if="item.note">{{item.note}}</p>
          <small v-if="item.source">来源 {{item.source}}</small>
        </div>
        <div v-if="editable && day.items.length>1" class="move-tools">
          <button :disabled="!i" :aria-label="'上移'+item.name" @click="move(day,i,i-1)">↑</button>
          <button :disabled="i===day.items.length-1" :aria-label="'下移'+item.name" @click="move(day,i,i+1)">↓</button>
        </div>
      </div>
      </TransitionGroup>
    </details>
    </div>
    </Transition>
    <p v-for="c in ui.draft.checks?.filter(c=>c.severity==='HIGH')" :key="c.message" class="warning">{{c.message}} {{c.suggestion}}</p>
    <details v-if="ui.draft.guideText || ui.draft.advice || ui.draft.checks?.length">
      <summary>{{ui.draft.reordered?'调整前的旅行提示与来源':'旅行提示与来源'}}</summary>
      <p v-for="c in ui.draft.checks" :key="c.message">{{c.message}} {{c.suggestion}}</p>
      <p>{{ui.draft.guideText || ui.draft.advice}}</p>
    </details>
  </section>
</template>
<style scoped>
.folio{max-width:1060px;margin:auto;overflow-wrap:anywhere}
.folio header{position:relative;isolation:isolate;border-radius:12px;overflow:hidden;color:white;background:linear-gradient(110deg,#102236,#507798);padding:clamp(18px,3cqw,36px);display:flex;align-items:center;min-height:clamp(168px,29cqw,282px)}
.landscape,.folio header:after{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;z-index:-2}
.folio header:after{content:"";background:linear-gradient(100deg,#081528e0,#08152870 55%,transparent 96%);z-index:-1}
.folio header p,.folio header small{color:#fffe}
header>div{max-width:100%;text-shadow:0 1px 6px #08152890}
.folio header small{font-size:12px;letter-spacing:.12em}
.folio h1{font:600 clamp(34px,6cqw,60px)/1.3 var(--serif);letter-spacing:.06em;margin:4px 0}
.folio header p{display:flex;flex-wrap:wrap;gap:8px;align-items:center;font-size:14px}
.folio i{width:3px;height:3px;border-radius:50%;background:currentColor}
.folio nav,.folio nav button,summary,.stop{display:flex;align-items:center;gap:clamp(12px,2.2cqw,26px)}
.folio nav{flex-wrap:wrap;padding:14px 0;border-bottom:1px solid var(--line);font-size:13px}
.folio nav button{gap:6px;min-height:36px}
.folio nav svg{font-size:16px}
.folio button:hover,summary:hover{color:var(--forest)}
.folio .save{margin-left:auto;background:var(--forest);color:var(--sheet);border-radius:20px;padding:7px 16px;font-weight:600}
.folio .save:hover{filter:brightness(.92)}
details{border-bottom:1px solid var(--line)}
.folio em{font:italic 28px/1 Georgia,serif;color:var(--forest);min-width:38px;text-align:center}
.folio em small{display:block;font:600 10px/1.4 system-ui;letter-spacing:.14em}
.folio time,.stop small{font-size:12px;color:var(--sub)}
.folio h3{font:600 clamp(16px,2cqw,21px)/1.65 var(--serif);letter-spacing:.02em}
.folio p{font-size:13px;line-height:1.75;color:var(--sub);white-space:pre-line}
.folio .warning{color:var(--rust);margin:12px 0}
.folio h3 svg{color:var(--forest);font-size:16px;margin:0 10px}
summary{padding:19px 4px;cursor:pointer;list-style:none;font-size:14px}
summary::-webkit-details-marker{display:none}
summary:after{content:'';margin:0 4px 3px auto;flex:none;width:7px;height:7px;border:solid var(--sub);border-width:0 1.5px 1.5px 0;transform:rotate(45deg)}
details[open] summary:after{transform:rotate(225deg)}
details[open]{padding-bottom:16px}
.stop img{display:block;object-fit:cover;border-radius:10px}
.stop button{flex:none}
.move-tools button:enabled:hover{background:var(--tint);border-radius:50%}
@container(max-width:540px){
  .folio nav{gap:6px 12px;font-size:12px;padding:10px 0}
  .folio nav svg{display:none}
  .folio .save{padding:6px 11px}

  .folio h3 svg{margin:0 5px}
}
.day-tools,.move-tools{display:flex;align-items:center;gap:10px;margin-left:auto}
.day-tools{justify-content:space-between;font-size:13px;color:var(--forest);padding:0 4px 8px}
.day-tools button{min-height:36px;white-space:nowrap}
.day-tools .undo{display:flex;align-items:center;gap:5px;margin-left:auto;color:var(--forest);padding:0 9px;border-radius:18px;background:var(--tint)}
.stop.landing:before{content:"";position:absolute;inset:auto 0 -1px 0;height:2px;background:var(--forest);border-radius:2px}
.stop.landing.before:before{top:-1px;bottom:auto}
.folio header,.single{touch-action:pan-y pinch-zoom}
.folio .stop{position:relative;padding:10px 0;gap:12px}
.stop[draggable=true]{cursor:grab}
.stop.moving{opacity:.42;background:var(--tint)}
.order{flex:none;font:italic 16px Georgia;color:var(--forest);text-align:center;width:40px}
.stop:not(:last-child):after{position:absolute;content:"";left:20px;top:calc(50% + 14px);height:calc(100% - 28px);border-left:1px solid var(--line)}
.stop b{font:600 18px/1.6 var(--serif)}
.move-tools{gap:2px}
.move-tools button{width:34px;height:36px;justify-content:center;font-size:19px}
.move-tools button:disabled{opacity:.2}
@container(max-width:500px){
 .folio .stop{gap:8px}
 .order{width:22px;font-size:14px}
 .stop:not(:last-child):after{left:11px}
 .stop b{font-size:16px}
 .move-tools{flex-direction:column}
 .move-tools button{width:42px;height:40px}
 .day-tools{gap:5px;font-size:12px}
}
@media(prefers-reduced-motion:no-preference){
 .folio,details[open] .stop{animation:route-in .4s var(--ease) backwards}
 details[open] .stop{animation-delay:calc(var(--step)*48ms)}
 .route-move,summary:after{transition:transform .32s var(--ease)}
 @keyframes route-in{from{opacity:0;transform:translateY(8px)}}
}
.journal-label{display:flex;align-items:center;gap:10px}
.journal-label span{width:24px;border-top:1px solid;opacity:.7}
.paper-flight{position:absolute;right:3%;top:15%;width:33%;filter:drop-shadow(0 1px 3px #07162460);pointer-events:none}
.day-rail{display:flex;position:sticky;top:0;z-index:2;background:var(--sheet);overflow-x:auto;scrollbar-width:thin;border-bottom:1px solid var(--line);--tab:clamp(62px,min(20cqw,max(70px,10cqw)),92px)}
.day-rail button{flex:0 0 var(--tab);justify-content:center;height:50px;font:500 12px system-ui;letter-spacing:.08em;color:var(--sub)}
.day-rail button:is(:hover,[aria-pressed=true]){color:var(--forest);background:var(--tint)}
.day-rail button[aria-pressed=true]{font-weight:700}
.day-rail:after{content:"";position:absolute;bottom:0;left:0;width:var(--tab);height:2px;background:var(--forest);transform:translateX(calc(100% * var(--selected)))}
.single summary{display:none}
.single .day-tools{padding:12px 0 3px}
.free{padding-top:18px}
.stop>button{overflow:hidden;border-radius:10px}
.stop>button img{width:clamp(86px,17cqw,146px);aspect-ratio:1.55}
@container(max-width:500px){
 .stop>button img{width:72px;aspect-ratio:1}
 .folio header p{font-size:12px}
 .paper-flight{width:30%;top:24%}
}
@media(prefers-reduced-motion:no-preference){
 .trail{animation:draw-flight 1.15s var(--ease) both}
 .plane{animation:take-off .9s var(--ease) both}
 .panorama-enter-active,.panorama-leave-active{transition:opacity .48s,transform .8s var(--ease)}
 .panorama-enter-from,.panorama-leave-to{opacity:0;transform:scale(1.045)}
 .day-rail:after,.stop img{transition:transform .38s var(--ease)}
 .stop>button:hover img{transform:scale(1.06)}
 .day-back-enter-active,.day-next-enter-active{transition:opacity .24s,transform .32s var(--ease)}
 .day-back-leave-active,.day-next-leave-active{transition:opacity .12s}
 .day-back-enter-from{opacity:0;transform:translateX(-14px)}
 .day-next-enter-from{opacity:0;transform:translateX(14px)}
 .day-back-leave-to,.day-next-leave-to{opacity:0}
 @keyframes draw-flight{from{clip-path:inset(0 100% 0 0)}to{clip-path:inset(0)}}
 @keyframes take-off{from{opacity:0;transform:translate(-46px,27px)}}
}
</style>
