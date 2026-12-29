<script setup>
import { computed, ref, watch } from 'vue';
import { plannerUi as ui } from '../../../stores/planner.js';
import { useDraggablePanel } from '../../../composables/useDraggablePanel.js';
import { ticketLabel } from '../ticketLabel.js';
import { numberedDays } from '../routeDays.js'
import { highlights, guideKey } from '../discovery.js'
import { useLocalAlbums } from '../useLocalAlbums.js'
const days=computed(()=>numberedDays(ui.draft,ui.mapFocus.day));
const {panel,dragging,style,down,move,up,reset}=useDraggablePanel('travel.daystripPos');
const track = ref()
const singleDay = computed(() => ui.mapFocus.day && days.value[0])
const covers = new Map(highlights.map(place => [guideKey(place),place]))
const stops = computed(() => (singleDay.value?.items || []).map(item => {
  const place = {...item, city:item.city || ui.draftCity}
  return {...place, image:covers.get(guideKey(place))?.image}
}))
const {picture} = useLocalAlbums(() => stops.value.filter(p => !p.image))
const broken = ref(new Set())
function photo(stop) {
  const url = stop.image || picture(stop)
  return broken.value.has(url) ? '' : url
}
watch([track, () => ui.selectedPoint?.number], ([el,number]) => {
  if (!el || !number) return
  const card = el.querySelector('[aria-pressed=true]')
  if (card) el.scrollTo({left:card.offsetLeft-(el.clientWidth-card.offsetWidth)/2,
    behavior:matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth'})
}, {flush:'post'})
function select(item) { ui.selectedPoint=item; }
</script>
<template>
<div v-if="singleDay" class="day-stops">
  <div class="day-caption">
    <strong>DAY {{String(singleDay.dayIndex).padStart(2,'0')}}</strong>
    <span v-if="singleDay.date">{{singleDay.date}}</span>
    <span>{{stops.length ? stops.length+' 站' : '自由活动'}}</span>
    <button @click="ui.drawer='pool'">＋ 添加景点</button>
  </div>
  <div ref="track" :key="singleDay.dayIndex" class="stop-track" role="group" aria-label="当天路线">
    <button v-for="p in stops" :key="p.number" :aria-pressed="ui.selectedPoint?.number===p.number"
      :aria-label="'第'+p.number+'站 '+p.name" @click="select(p)">
      <img v-if="photo(p)" :src="photo(p)" alt="" @error="broken.add($event.target.getAttribute('src'))">
      <span class="stop-label"><small>{{String(p.number).padStart(2,'0')}}</small><strong>{{p.name}}</strong></span>
    </button>
  </div>
</div>
<div v-else ref="panel" :class="['daystrip',{dragging}]" :style="[style(),{display:ui.collapsed ? 'none' : ''}]" aria-label="逐日安排">
  <template v-if="days.length"><div class="daystrip-grip" title="拖动移动日程，双击复位" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up" @dblclick="reset">⠿</div>
    <div v-for="d in days" :key="d.dayIndex" class="day-card"><div class="h"><b>第 {{ d.dayIndex }} 天</b><span v-if="d.date">{{ d.date }}</span></div>
      <ul v-if="d.items?.length"><li v-for="(i,n) in d.items" :key="n" :class="{chosen:ui.selectedPoint?.number===i.number}" role="button" :aria-pressed="ui.selectedPoint?.number===i.number" tabindex="0" @keydown.space.prevent="select(i)" @keydown.enter="select(i)" @click="select(i)"><span class="dn"><i>{{ i.number }}</i>{{ i.name }}</span><em>{{ ticketLabel(i,'') }}</em></li></ul>
      <div v-else class="empty">自由活动</div></div>
    <button class="day-card add" @click="ui.drawer='pool'">+ 添加景点</button></template>
</div>
</template>

