<script setup>
import { computed, onMounted, onUnmounted } from 'vue';
import { plannerUi as ui, navigate } from '../../../stores/planner.js';
import { send } from '../actions.js';
import TripCalendar from './TripCalendar.vue';
const questions=computed(()=>ui.draft?.questions || []);
const dateQuestion=q=>['departDate','returnDate'].includes(q.field);
const pool=computed(()=>{const used=new Set((ui.draft?.dailySchedules || []).flatMap(d=>(d.items || []).map(i=>i.name))); return (ui.draft?.candidates || []).filter(c=>!used.has(c.name));});
function plan(c) { ui.drawer=''; navigate('plan'); send('把「' + c.name + '」排进当前行程草案，其余安排尽量不变。'); }
function answer() { ui.drawer=''; navigate('plan'); ui.chatOpen=true; requestAnimationFrame(()=>document.getElementById('prompt')?.focus()); }
function votes() { ui.drawer=''; navigate('collab',{pane:'votes'}); }
function escape(e) { if (e.key==='Escape') ui.drawer=''; }
onMounted(()=>window.addEventListener('keydown',escape)); onUnmounted(()=>window.removeEventListener('keydown',escape));
</script>
<template>
<template v-if="ui.drawer"><div class="drawer-mask open" @click="ui.drawer=''"></div>
  <aside class="drawer open" role="dialog" aria-modal="true"><div class="drawer-head"><h2>{{ ui.drawer === 'pool' ? '待规划地点' : '待你定' }}</h2><button class="x" @click="ui.drawer=''">×</button></div>
    <div class="drawer-body" v-if="ui.drawer === 'pool'"><p v-if="!pool.length" class="trip-empty">暂无待规划地点。</p>
      <div v-for="c in pool" :key="c.name" class="drawer-row"><b>{{ c.name }}</b><div class="m">{{ c.city }} · {{ c.ticket || '票价未核验' }}</div>
        <button class="btn btn-outline" @click="plan(c)">让 AI 排入</button></div></div>
    <div class="drawer-body" v-else><p v-if="!ui.draft?.questions?.length && !ui.voteBoard?.tie" class="trip-empty">暂无待确认事项。</p>
      <TripCalendar v-if="questions.some(dateQuestion)" :key="ui.draft"/>
      <div v-for="q in questions.filter(q=>!dateQuestion(q))" :key="q.field" class="drawer-row"><b>{{ q.question }}</b><p>{{ q.hint }}</p><button class="btn btn-outline" @click="answer">去回答</button></div>
      <div v-if="ui.voteBoard?.tie" class="drawer-row">候选投票平票 <button class="btn btn-outline" @click="votes">去投票</button></div></div>
  </aside></template>
</template>

