<script setup>
import { computed } from 'vue';
import { plannerUi as ui } from '../../../stores/planner.js';
import { useDraggablePanel } from '../../../composables/useDraggablePanel.js';
const days=computed(()=>ui.draft?.dailySchedules || []);
const {panel,dragging,style,down,move,up,reset}=useDraggablePanel('travel.daystripPos');
function select(item) { ui.selectedPoint=item; }
</script>
<template>
<div ref="panel" :class="['daystrip',{dragging}]" :style="[style(),{display:ui.collapsed ? 'none' : ''}]" aria-label="逐日安排">
  <template v-if="days.length"><div class="daystrip-grip" title="拖动移动日程，双击复位" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up" @dblclick="reset">⠿</div>
    <div v-for="d in days" :key="d.dayIndex" class="day-card"><div class="h"><b>DAY {{ d.dayIndex }}</b><span>{{ d.date || '日期待定' }}</span></div>
      <ul v-if="d.items?.length"><li v-for="(i,n) in d.items" :key="n" @click="select(i)"><span class="dn"><i>{{ n+1 }}</i>{{ i.name }}</span><em>{{ i.ticket || '票价未知' }}</em></li></ul>
      <div v-else class="empty">候选不足，留空。</div></div>
    <button class="day-card add" @click="ui.drawer='pool'">+ 添加景点</button></template>
</div>
</template>

