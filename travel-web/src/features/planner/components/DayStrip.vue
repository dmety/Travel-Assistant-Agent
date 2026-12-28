<script setup>
import { computed } from 'vue';
import { plannerUi as ui } from '../../../stores/planner.js';
import { useDraggablePanel } from '../../../composables/useDraggablePanel.js';
import { ticketLabel } from '../ticketLabel.js';
import { numberedDays } from '../usePlannerMap.js';
const days=computed(()=>numberedDays(ui.draft,ui.mapFocus.day));
const {panel,dragging,style,down,move,up,reset}=useDraggablePanel('travel.daystripPos');
function select(item) { ui.selectedPoint=item; }
</script>
<template>
<div ref="panel" :class="['daystrip',{dragging}]" :style="[style(),{display:ui.collapsed ? 'none' : ''}]" aria-label="逐日安排">
  <template v-if="days.length"><div class="daystrip-grip" title="拖动移动日程，双击复位" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up" @dblclick="reset">⠿</div>
    <div v-for="d in days" :key="d.dayIndex" class="day-card"><div class="h"><b>第 {{ d.dayIndex }} 天</b><span v-if="d.date">{{ d.date }}</span></div>
      <ul v-if="d.items?.length"><li v-for="(i,n) in d.items" :key="n" :class="{chosen:ui.selectedPoint?.number===i.number}" role="button" :aria-pressed="ui.selectedPoint?.number===i.number" tabindex="0" @keydown.space.prevent="select(i)" @keydown.enter="select(i)" @click="select(i)"><span class="dn"><i>{{ i.number }}</i>{{ i.name }}</span><em>{{ ticketLabel(i,'') }}</em></li></ul>
      <div v-else class="empty">候选不足，留空。</div></div>
    <button class="day-card add" @click="ui.drawer='pool'">+ 添加景点</button></template>
</div>
</template>

