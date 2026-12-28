<script setup>
import { ref, computed, watch } from 'vue';
import { request } from '../../../services/http.js';
import { closeTrip } from '../selection.js';
import { openCollaboration } from '../actions.js';
import { focusPoint } from '../../../stores/planner.js';
import BudgetSummary from './BudgetSummary.vue';
import LocalReplan from './LocalReplan.vue';
import ExpenseSettlement from './ExpenseSettlement.vue';
const props = defineProps({ id: { type: String, required: true } });
const snapshot = ref(null), dayIndex = ref(0), error = ref(''), busy = ref(false);
const activity = ref({ title:'', location:'', startTime:'', endTime:'' });
const emptyExpense=()=>({category:'',amount:'',note:'',date:'',currency:'CNY',actual:true,paidBy:'',sharedWith:[]});
const expense=ref(emptyExpense()), replan=ref(false), editing=ref(-1);
const trip = computed(() => snapshot.value?.itinerary);
const participants=computed(()=>trip.value ? [trip.value.owner,...(trip.value.members || []).map(m=>m.username)] : []);
const days = computed(() => trip.value?.dailySchedules || []);
const day = computed(() => days.value[dayIndex.value]);
const analysis = computed(() => snapshot.value?.analysis || {});
const checks = computed(() => snapshot.value?.checks || {});
const archived = computed(() => !!trip.value?.archived);
const sums = computed(() => {
  const totals = {};
  for (const x of trip.value?.expenses || []) {
    const c = x.currency || 'CNY'; totals[c] = (totals[c] || 0) + (Number(x.amount) || 0);
  }
  return Object.entries(totals).map(([c,n]) => money(n,c)).join(' / ') || '—';
});
function money(n, c) {
  if (n == null) return '—';
  return (c && c !== 'CNY' ? c + ' ' : '¥') + Number(n).toLocaleString('zh-CN', {maximumFractionDigits:2});
}
const base = () => '/api/itineraries/' + encodeURIComponent(props.id);
let revision = 0;
async function reload() {
  const n = ++revision;
  try {
    const result = await request(base() + '/workstation');
    if (n !== revision) return;
    snapshot.value = result;
    dayIndex.value = Math.min(dayIndex.value, Math.max(0, days.value.length - 1));
    error.value = '';
  } catch (e) { if (n === revision) { snapshot.value = null; error.value = e.message; } }
}
async function mutate(path, method, body) {
  if (busy.value || !trip.value) return false;
  busy.value = true; error.value = '';
  try {
    await request(base() + path, { method, headers:{'Content-Type':'application/json'}, body:body === undefined ? undefined : JSON.stringify(body) });
    await reload(); return true;
  } catch (e) { error.value = e.message; return false; }
  finally { busy.value = false; }
}
const version = () => '?version=' + trip.value.version;
async function addActivity() {
  if (!day.value?.date || !activity.value.title.trim()) return;
  if (await mutate('/activities' + version(), 'POST', { ...activity.value, startTime:activity.value.startTime || null, endTime:activity.value.endTime || null, date:day.value.date }))
    activity.value = { title:'', location:'', startTime:'', endTime:'' };
}
async function deleteActivity(id) {
  const daily = days.value.map((d,i) => ({...d, activities:(d.activities || []).filter(a => i !== dayIndex.value || a.id !== id)}));
  await mutate('/daily' + version(), 'PUT', daily);
}
async function addExpense() {
  if (expense.value.amount === '' || Number(expense.value.amount) < 0) return;
  const entry={...expense.value,amount:Number(expense.value.amount),date:expense.value.date || null};
  if (await mutate('/expenses' + version(), 'POST', entry))
    expense.value=emptyExpense();
}
async function applyReplan(daily) {
  if (await mutate('/daily'+version(),'PUT',daily)) replan.value=false;
}
function editExpense(index) {
  const item=trip.value.expenses[index];
  expense.value={...item,sharedWith:[...(item.sharedWith || [])]}; editing.value=index;
}
async function saveExpense() {
  if (editing.value<0) return addExpense();
  if (expense.value.amount==='' || Number(expense.value.amount)<0) return;
  const list=[...trip.value.expenses];
  list[editing.value]={...expense.value,amount:Number(expense.value.amount),date:expense.value.date || null};
  if (await mutate('/expenses'+version(),'PUT',list)) {editing.value=-1;expense.value=emptyExpense();}
}
function removeExpense(index) {
  const entry=trip.value.expenses[index];
  return entry && mutate('/expenses/'+encodeURIComponent(entry.id)+version(), 'DELETE');
}
function removeList(kind, id) {
  return mutate('/' + kind + version(), 'PUT', (trip.value[kind] || []).filter(x => x.id !== id));
}
function collaborate() { closeTrip(); openCollaboration(props.id); }
function back() { closeTrip();  }
function focusActivity(title) { focusPoint(title); }
watch(() => props.id, () => { snapshot.value = null; dayIndex.value = 0; reload(); }, {immediate:true});
</script>
<template>
<div id="tripWorkstation">
  <p v-if="error" role="alert">{{ error }} <button @click="reload">重试读取</button> <button @click="back">返回行程列表</button></p>
  <div v-if="!trip && !error" class="trip-empty">正在读取行程…</div>
  <div v-if="trip" class="it">
    <div class="it-top"><span class="seal"><svg viewBox="0 0 64 64"><use href="#mark-full"/></svg></span>
      <div><div class="nm">{{ trip.title }}</div><div class="meta">{{ trip.plan?.destination }} · {{ trip.owner }} · {{ (trip.members?.length || 0) + 1 }} 人 {{ archived ? '· 已归档' : '' }}</div></div>
      <span class="sp"></span><div class="kv" id="wsBudgetSummary"><BudgetSummary :analysis="analysis" :warnings="(checks.warnings || []).length"/></div>
      <button class="btn btn-outline" id="wsBack" @click="back">← 返回</button>
      <a class="btn btn-outline" :href="base() + '/export'">导出</a>
      <button class="btn btn-outline" :disabled="busy" @click="mutate(archived ? '/unarchive' : '/archive', 'POST')">{{ archived ? '取消归档' : '归档' }}</button>
    </div>
    <div class="ws-days"><button v-for="(d,i) in days" :key="d.id" class="daytab" role="tab" :aria-selected="i === dayIndex" @click="dayIndex = i">第 {{ i + 1 }} 天 · {{ d.date }}</button>
      <span v-if="!days.length" class="daytab">暂无逐日安排</span></div>
    <div class="it-body"><div class="it-main">
      <div class="block-h">景点安排</div>
      <button v-if="!archived && day" class="btn btn-outline" @click="replan=!replan">局部重新规划</button>
      <LocalReplan v-if="replan && !archived && day" :trip="trip" :day-index="dayIndex" @apply="applyReplan" @close="replan=false"/>
      <div v-for="(a,i) in day?.activities || []" :key="a.id" class="info-row">
        <span class="ord">{{ i + 1 }}</span><div class="nm" @click="focusActivity(a.title)"><div class="ttl">{{ a.title }}</div>
          <div class="meta">{{ [a.startTime || a.time,a.endTime,a.location,a.note].filter(Boolean).join(' · ') }}</div></div>
        <span v-if="a.ticketRecord" class="rt">用户已登记</span>
        <button v-if="!archived" class="btn btn-quiet btn-sm" :disabled="busy" @click="deleteActivity(a.id)">删</button>
      </div>
      <p v-if="!day?.activities?.length" class="trip-empty">这一天还没有安排。</p>
      <form v-if="!archived && day" class="add-row" @submit.prevent="addActivity">
        <input class="field" id="wsActTitle" v-model="activity.title" placeholder="景点 / 活动名称" required>
        <input class="field" id="wsActLoc" v-model="activity.location" placeholder="地点">
        <input class="field" type="time" v-model="activity.startTime" aria-label="开始时间">
        <input class="field" type="time" v-model="activity.endTime" aria-label="结束时间">
        <button class="btn btn-primary" :disabled="busy">添加</button>
      </form>
      <div class="block-h">交通</div>
      <div v-for="x in trip.transports || []" :key="x.id" class="transit">{{ [x.mode,x.from,x.to,x.departTime,x.note].filter(Boolean).join(' · ') }}
        <button v-if="!archived" class="btn btn-quiet btn-sm" @click="removeList('transports',x.id)">删</button></div>
      <p v-if="!trip.transports?.length" class="trip-empty">暂无交通段。</p>
      <div class="block-h">住宿</div>
      <div v-for="x in trip.lodgings || []" :key="x.id" class="info-row">{{ [x.name,x.checkIn,x.checkOut,x.roomType,x.note].filter(Boolean).join(' · ') }}
        <button v-if="!archived" class="btn btn-quiet btn-sm" @click="removeList('lodgings',x.id)">删</button></div>
      <p v-if="!trip.lodgings?.length" class="trip-empty">暂无住宿。</p>
      <div class="block-h">花费 · {{ sums }}</div>
      <table class="tbl" id="wsExp"><thead><tr><th>项目</th><th>类别</th><th>金额</th><th></th></tr></thead>
        <tbody><tr v-for="(x,i) in trip.expenses || []" :key="x.id"><td>{{ x.note || '—' }}</td><td>{{ x.category }}</td><td>{{ money(x.amount,x.currency) }}</td>
          <td><button v-if="!archived" class="btn btn-quiet btn-sm" :disabled="busy" @click="editExpense(i)">改</button><button v-if="!archived" class="btn btn-quiet btn-sm" :disabled="busy" @click="removeExpense(i)">删</button></td></tr>
          <tr v-if="!trip.expenses?.length"><td colspan="4" class="trip-empty">还没有花费记录。</td></tr></tbody></table>
      <form v-if="!archived" class="add-row" @submit.prevent="saveExpense">
        <input class="field" id="wsExpCat" v-model="expense.category" placeholder="类别">
        <input class="field" id="wsExpAmt" v-model="expense.amount" type="number" min="0" step="0.01" placeholder="金额" required>
        <input class="field" id="wsExpNote" v-model="expense.note" placeholder="项目/备注">
        <input class="field" type="date" v-model="expense.date" aria-label="消费日期">
        <select class="field" v-model="expense.currency"><option v-for="c in ['CNY','USD','EUR','JPY','HKD']" :key="c">{{ c }}</option></select>
        <label><input type="checkbox" v-model="expense.actual"> 已支出</label>
        <label>付款人<select v-model="expense.paidBy"><option value="">未指定</option><option v-for="p in participants" :key="p">{{ p }}</option></select></label>
        <label v-for="p in participants" :key="p"><input type="checkbox" v-model="expense.sharedWith" :value="p"> {{ p }} 分摊</label>
        <button class="btn btn-primary" id="wsExpAdd" :disabled="busy">{{ editing < 0 ? '记一笔' : '保存修改' }}</button>
        <button v-if="editing >= 0" type="button" @click="editing=-1;expense=emptyExpense()">取消修改</button>
      </form>
      <ExpenseSettlement :expenses="trip.expenses"/>
    </div>
    <aside class="it-side">
      <div class="side-h">预算分析</div>
      <div v-for="[label,value] in [['总预算',analysis.limit],['预计',analysis.estimatedTotal],['已花费',analysis.actualTotal],['人均花费',analysis.perPersonActual],['剩余',analysis.remaining]]" :key="label" class="budget-line">
        <span>{{ label }}</span><b>{{ money(value,analysis.currency) }}</b></div>
      <div v-for="(w,i) in analysis.warnings || []" :key="i" class="check">{{ w.message }}</div>
      <div class="side-h">待确认项</div><div v-for="(w,i) in checks.warnings || []" :key="i" class="check">{{ w.message }}</div>
      <p v-if="checks.ok && !checks.warnings?.length" class="check">未发现明显问题。</p>
      <div class="side-h">成员</div><div class="budget-line">{{ (trip.members || []).map(m => m.username).join(' / ') || trip.owner }}
        <button class="btn btn-quiet" @click="collaborate">协作</button></div>
    </aside></div>
  </div>
</div>
</template>

