<script setup>
import { computed, ref } from 'vue'
import { plannerUi as ui } from '../../../stores/planner.js'
import { moveStop } from '../scheduleOrder.js'
import { editPlan, openSave, regenerate, exportText, exportPdf, recommendPlace } from '../actions.js'
import { highlights, recommendations, shortCity } from '../discovery.js'
import { ticketLabel } from '../ticketLabel.js'
const emit = defineEmits(['show'])
const days = computed(() => ui.draft?.dailySchedules || [])
const stops = computed(() => days.value.reduce((n, day) => n + (day.items?.length || 0), 0))
const number = n => String(n).padStart(2, '0')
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
    if (items.length) photos.value.set(id, {place, image:place.image || items[0].image})
  } catch { /* 离线图片不影响行程文字 */ }
}
const editable = computed(() => ui.showActions && !ui.busy && !ui.saving)
const drag = ref(null)
const cover = computed(() => {
  const item = days.value.flatMap(day=>day.items || []).find(item=>photos.value.has(key(item)))
  return item && photos.value.get(key(item)).image
})
function mapDay(day=0) {
  ui.mapFocus={day,mode:'OVERVIEW'}
  ui.selectedPoint=null
  emit('show','map')
}
function move(day, from, to) {
  if (!editable.value || from===to || !day.items[from] || !day.items[to]) return
  moveStop(ui.draft,day,from,to)
  ui.selectedPoint=null
  ui.draftStatus=ui.draft.reordered ? '顺序已调整 · 未保存' : '草案未保存'
  ui.canPdf=!ui.draft.reordered && !!(ui.draft.guideText || ui.draft.advice)
}
function startDrag(event,day,index) {
  event.dataTransfer.effectAllowed='move'
  event.dataTransfer.setData('text/plain',day.items[index].name)
  drag.value={day,index}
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
  <section class="folio">
    <header>
      <img v-if="cover" :key="cover" class="landscape" :src="cover" alt="">
      <div>
        <small>{{ui.draftStatus}}</small>
        <h1>{{ui.draftCity}}</h1>
        <p>{{days.length}} 天 <i/> {{stops}} 站</p>
      </div>
    </header>
    <nav aria-label="行程操作">
      <button @click="mapDay()"><svg class="ico"><use href="#i-map"/></svg>地图</button>
      <button :disabled="ui.busy" @click="editPlan()"><svg class="ico"><use href="#i-edit"/></svg>调整行程</button>
      <button :disabled="ui.busy" @click="regenerate">换一版</button>
      <button v-if="ui.canPdf" @click="exportPdf()">PDF ↓</button>
      <button v-if="ui.canExport" @click="exportText()">TXT ↓</button>
      <button v-if="ui.showActions" class="save" :disabled="ui.busy" @click="openSave">保存行程</button>
    </nav>
    <details v-for="(day,d) in days" :key="day.dayIndex" :open="d===0" @toggle="expand(day,$event)">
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
        <span>{{day.items.length}} 站 {{editable && day.items.length>1 ? " · 可调整顺序" : ""}}</span>
        <button @click="mapDay(day.dayIndex)">当天地图 ↗</button>
      </div>
      <TransitionGroup name="route" tag="div">
      <div v-for="(item,i) in day.items" :key="rowKey(item)" class="stop"
        :class="{moving:drag?.day===day && drag.index===i}"
        :draggable="editable && day.items.length>1"
        @dragstart="startDrag($event,day,i)" @dragend="drag=null"
        @dragover.prevent @drop.prevent="drop(day,i)">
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
.folio header{position:relative;isolation:isolate;border-radius:12px;overflow:hidden;color:white;background:linear-gradient(110deg,#102236,#507798);padding:clamp(18px,3cqw,36px);display:flex;align-items:center;min-height:clamp(155px,23cqw,250px)}
.landscape,.folio header:after{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;z-index:-2}
.folio header:after{content:"";background:linear-gradient(100deg,#081528de,transparent 96%);z-index:-1}
.folio header p,.folio header small{color:#fffe}
header>div{max-width:60%}
.folio header small{font-size:12px;letter-spacing:.12em}
.folio h1{font:700 clamp(28px,4.6cqw,52px)/1.3 var(--serif);letter-spacing:.06em;margin:4px 0}
.folio header p{display:flex;gap:10px;align-items:center;font-size:14px}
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
.stop{padding:10px 0 10px clamp(0px,7cqw,68px);gap:14px}
.stop img{display:block;width:98px;aspect-ratio:1.4;object-fit:cover;border-radius:10px}
.stop button{flex:none}
.stop button:hover{transform:scale(1.03)}
@container(max-width:540px){
  .folio nav{gap:6px 12px;font-size:12px;padding:10px 0}
  .folio nav svg{display:none}
  .folio .save{padding:6px 11px}
  .stop{padding-left:0}

  .folio h3 svg{margin:0 5px}
}
.day-tools,.move-tools{display:flex;align-items:center;gap:10px;margin-left:auto}
.day-tools{justify-content:space-between;font-size:13px;color:var(--forest);padding:0 4px 8px}
.day-tools button{min-height:32px}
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
 .stop img{width:64px;aspect-ratio:1}
 .stop b{font-size:16px}
 .move-tools{flex-direction:column}
}
@media(prefers-reduced-motion:no-preference){
 .folio,.landscape,details[open] .stop{animation:route-in .4s var(--ease) backwards}
 .route-move,summary:after{transition:transform .32s var(--ease)}
 @keyframes route-in{from{opacity:0;transform:translateY(8px)}}
}
</style>
