<script setup>
import { ref, computed, watch, onMounted } from 'vue';
import { consoleApi as api, json } from './api.js';
import ConsoleDraft from './ConsoleDraft.vue';
const trips = ref([]), trip = ref(null), title = ref(''), plan = ref(''), tab = ref('sections');
const edits = ref({}), message = ref(''), busy = ref(false), members = ref({username:'',sections:[]});
const invite = ref({username:'',sections:[]}), received = ref([]), sent = ref([]), comments = ref([]), changes = ref([]), comment = ref('');
const board = ref(null), candidate = ref({name:'',kind:'ATTRACTION'}), advice = ref(null), travelers = ref(''), weather = ref(true), stats = ref(null);
const sections = [['plan','方案','plan'],['daily','每日安排','dailySchedules'],['transports','交通','transports'],['lodgings','住宿','lodgings'],['expenses','费用','expenses']];
const perms = [['PLAN','方案'],['DAILY','每日'],['TRANSPORT','交通'],['LODGING','住宿'],['EXPENSE','费用']];
const tabs = [['sections','行程数据'],['members','成员与邀请'],['comments','留言记录'],['votes','候选投票'],['advice','预算与建议'],['archive','归档']];
const base = () => '/api/itineraries/' + encodeURIComponent(trip.value?.id || '');
async function run(fn) {
  if (busy.value) return;
  busy.value = true; message.value = '';
  try { await fn(); } catch(e) { message.value = e.message; } finally { busy.value = false; }
}
async function list() { trips.value = await api('/api/itineraries') || []; received.value = await api('/api/invitations') || []; }
function setTrip(t) {
  trip.value = t; edits.value = Object.fromEntries(sections.map(([k,,field]) => [k,json(t[field] ?? (k === 'plan' ? {} : []))]));
}
async function open(id) { setTrip(await api('/api/itineraries/' + encodeURIComponent(id))); tab.value = 'sections'; await loadPane(); }
async function loadPane() {
  if (!trip.value) return;
  const b = base();
  if (tab.value === 'members') sent.value = await api(b + '/invitations') || [];
  if (tab.value === 'comments') [comments.value,changes.value] = await Promise.all([api(b + '/comments'),api(b + '/changelog?limit=50')]);
  if (tab.value === 'votes') board.value = await api(b + '/candidates');
  if (tab.value === 'archive') stats.value = await api(b);
}
watch(tab, () => run(loadPane));
async function create() {
  if (!title.value.trim()) return;
  const t = await api('/api/itineraries','POST',{title:title.value.trim(),plan:plan.value.trim() ? JSON.parse(plan.value) : null});
  title.value = ''; plan.value = ''; await list(); await open(t.id); message.value = '已创建行程';
}
async function saveSection(k) {
  const t = await api(base() + '/' + k + '?version=' + trip.value.version,'PUT',JSON.parse(edits.value[k]));
  setTrip(t); message.value = '已保存 · v' + t.version;
}
async function remove() {
  if (!confirm('确认删除该行程？')) return;
  await api(base(),'DELETE'); trip.value = null; await list(); message.value = '已删除';
}
async function inviteSend() {
  await api(base() + '/invitations','POST',{username:invite.value.username,editSections:invite.value.sections});
  invite.value = {username:'',sections:[]}; await loadPane(); message.value = '邀请已发出';
}
function editMember(m) { members.value = {username:m.username,sections:[...(m.editSections || [])]}; }
async function memberSave() {
  const m=members.value;
  const t = await api(base() + '/members?version=' + trip.value.version,'POST',{username:m.username,editSections:m.sections});
  setTrip(t); message.value = '成员已更新';
}
async function memberRemove(name) {
  if (!confirm('移除成员？')) return;
  setTrip(await api(base() + '/members/' + encodeURIComponent(name) + '?version=' + trip.value.version,'DELETE'));
}
async function respond(id,action) { await api('/api/invitations/' + encodeURIComponent(id) + '/' + action,'POST',{}); await list(); }
async function commentSend() { await api(base() + '/comments','POST',{content:comment.value}); comment.value=''; await loadPane(); }
async function addCandidate() { await api(base() + '/candidates','POST',candidate.value); candidate.value.name=''; await loadPane(); }
async function vote(id,choice) { board.value = await api(base() + '/candidates/' + encodeURIComponent(id) + '/votes','POST',{choice}); }
async function withdraw(id) { board.value = await api(base() + '/candidates/' + encodeURIComponent(id) + '/votes','DELETE'); }
async function removeCandidate(id) { if (confirm('删除候选？')) { await api(base() + '/candidates/' + encodeURIComponent(id),'DELETE'); await loadPane(); } }
async function apply(c) {
  const date = prompt('写入哪一天？（yyyy-mm-dd）'); if (!date) return;
  setTrip(await api(base() + '/candidates/' + encodeURIComponent(c.id) + '/apply?version=' + trip.value.version,'POST',{date,title:c.name})); await loadPane();
}
async function budget() { const b=base(); stats.value = {budget:await api(b + '/budget'),checks:await api(b + '/checks')}; }
async function getAdvice() { advice.value = await api('/api/agent/itineraries/' + encodeURIComponent(trip.value.id) + '/advice','POST',{travelers:travelers.value === '' ? null : Number(travelers.value),includeWeather:weather.value}); }
async function archive() { setTrip(await api(base() + (trip.value.archived ? '/unarchive' : '/archive'),'POST',{})); await list(); message.value='归档状态已更新'; }
onMounted(() => run(list));
</script>
<template>
<section class="card"><h1>我的行程</h1><p v-if="message" role="status" class="status">{{ message }}</p>
  <button class="secondary" :disabled="busy" @click="run(list)">刷新列表</button>
  <div class="list"><button v-for="t in trips" :key="t.id" class="secondary" @click="run(() => open(t.id))">{{ t.title }} · v{{ t.version }}</button></div>
  <form class="create" @submit.prevent="run(create)"><label>新行程标题<input v-model="title" required></label>
    <details><summary>方案 JSON（可选）</summary><textarea v-model="plan" rows="3"></textarea></details><button :disabled="busy">创建行程</button></form>
</section>
<ConsoleDraft @saved="async id => { await run(async () => { await list(); await open(id); }); }"/>
<section v-if="trip" class="card"><h1>{{ trip.title }}</h1><p>v{{ trip.version }} · {{ trip.owner }} {{ trip.archived ? '· 已归档' : '' }}</p>
  <button class="secondary" @click="run(() => open(trip.id))">刷新</button><button class="danger" @click="run(remove)">删除</button>
  <nav class="tabs"><button v-for="[k,l] in tabs" :key="k" :class="['tab',{active:tab === k}]" @click="tab = k">{{ l }}</button></nav>
  <div v-if="tab === 'sections'"><form v-for="[k,l] in sections" :key="k" @submit.prevent="run(() => saveSection(k))">
    <h2>{{ l }}</h2><textarea v-model="edits[k]" rows="5"></textarea><button :disabled="busy || trip.archived">保存{{ l }}</button></form></div>
  <div v-if="tab === 'members'">
    <form @submit.prevent="run(memberSave)"><h2>添加 / 更新成员</h2><input v-model="members.username" required placeholder="账号">
      <label v-for="[k,l] in perms" :key="k"><input type="checkbox" v-model="members.sections" :value="k">{{ l }}</label><button>保存成员</button></form>
    <div v-for="m in trip.members || []" :key="m.username" class="mem">{{ m.username }} · {{ (m.editSections || []).join(', ') }}
      <button @click="editMember(m)">编辑</button><button @click="run(() => memberRemove(m.username))">移除</button></div>
    <button @click="run(() => api(base() + '/leave','POST',{}).then(async () => { trip = null; await list(); }))">退出行程</button>
    <form @submit.prevent="run(inviteSend)"><h2>发起邀请</h2><input v-model="invite.username" required>
      <label v-for="[k,l] in perms" :key="k"><input type="checkbox" v-model="invite.sections" :value="k">{{ l }}</label><button>发出邀请</button></form>
    <div v-for="i in sent" :key="i.id">{{ i.invitee }} · {{ i.status }} <button v-if="i.status === 'PENDING'" @click="run(async () => { await api('/api/invitations/' + i.id,'DELETE'); await loadPane(); })">撤回</button></div>
  </div>
  <div v-if="tab === 'comments'"><form @submit.prevent="run(commentSend)"><textarea v-model="comment" required maxlength="2000"></textarea><button>发表留言</button></form>
    <button @click="run(loadPane)">刷新</button><h2>留言</h2><p v-for="c in comments" :key="c.id">{{ c.author }} · {{ c.content }}</p>
    <h2>修改记录</h2><pre>{{ json(changes) }}</pre></div>
  <div v-if="tab === 'votes'"><form @submit.prevent="run(addCandidate)"><input v-model="candidate.name" required placeholder="候选名称">
    <select v-model="candidate.kind"><option>ATTRACTION</option><option>LODGING</option><option>OTHER</option></select><button>添加候选</button></form>
    <button @click="run(loadPane)">刷新</button>
    <div v-for="r in board?.candidates || []" :key="r.candidate.id" class="mem">{{ r.candidate.name }} · {{ r.score }}
      <button v-for="c in ['SUPPORT','OPPOSE','ABSTAIN']" :key="c" @click="run(() => vote(r.candidate.id,c))">{{ c }}</button>
      <button @click="run(() => withdraw(r.candidate.id))">撤票</button><button @click="run(() => removeCandidate(r.candidate.id))">删除</button>
      <button @click="run(() => apply(r.candidate))">采纳</button></div><pre>{{ json(board) }}</pre></div>
  <div v-if="tab === 'advice'"><button @click="run(budget)">预算汇总与检查</button><pre v-if="stats">{{ json(stats) }}</pre>
    <form @submit.prevent="run(getAdvice)"><label>分摊人数<input v-model="travelers" type="number" min="1" max="99"></label>
      <label><input v-model="weather" type="checkbox">查询天气</label><button>生成综合建议</button></form><pre v-if="advice">{{ json(advice) }}</pre></div>
  <div v-if="tab === 'archive'"><button @click="run(archive)">{{ trip.archived ? '取消归档' : '归档' }}</button>
    <a :href="base() + '/export'" target="_blank">导出文本摘要</a><button @click="run(loadPane)">查看状态</button><pre>{{ json(stats) }}</pre></div>
</section>
<section v-if="received.length" class="card"><h2>我收到的邀请</h2><div v-for="i in received" :key="i.id">{{ i.itineraryTitle }} · {{ i.inviter }}
  <button @click="run(() => respond(i.id,'accept'))">接受</button><button @click="run(() => respond(i.id,'reject'))">拒绝</button></div></section>
</template>

