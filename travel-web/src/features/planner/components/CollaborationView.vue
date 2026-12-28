<script setup>
import { plannerUi, navigate } from "../../../stores/planner.js";
import { ref, computed, onMounted, onUnmounted, watch } from 'vue';
import { request } from '../../../services/http.js';
const trips = ref([]), trip = ref(null), selected = ref(''), me = ref(''), pane = ref('votes');
const board = ref(null), members = ref([]), sent = ref([]), invitations = ref([]), comments = ref([]), changes = ref([]), report = ref(null);
const error = ref(''), message = ref(''), busy = ref(false), loading = ref(false);
const inviteDialog = ref(null), applyDialog = ref(null), target = ref(null), applyDate = ref('');
const candidate = ref({name:'',kind:'ATTRACTION',city:'',note:''}), invite = ref({username:'',sections:[]}), comment = ref('');
const deadlineDialog=ref(null), deadlineTarget=ref(null), deadlineValue=ref('');
const adviceForm = ref({travelers:'',weather:true});
const sections = [['PLAN','方案'],['DAILY','每日'],['TRANSPORT','交通'],['LODGING','住宿'],['EXPENSE','费用']];
const panes = [['votes','投票板'],['members','成员与邀请'],['discuss','留言与记录'],['advice','决策建议']];
const choices = [['SUPPORT','支持','support'],['OPPOSE','反对','oppose'],['ABSTAIN','弃权','abstain']];
const owner = computed(() => !!trip.value && trip.value.owner === me.value);
const readonly = computed(() => !trip.value || !!trip.value.archived);
const canDaily = computed(() => owner.value || (trip.value?.members || []).some(m => m.username === me.value && m.editSections?.includes('DAILY')));
const base = () => '/api/itineraries/' + encodeURIComponent(selected.value);
function send(path, method, body) {
  return request(path,{method,headers:{'Content-Type':'application/json'},body:body === undefined ? undefined : JSON.stringify(body)});
}
let revision = 0, poll = null;
async function refresh() {
  loading.value = true; error.value = '';
  try {
    const [u,list,inv] = await Promise.all([request('/api/account/me'),request('/api/itineraries'),request('/api/invitations')]);
    me.value = u.username; trips.value = list || []; invitations.value = inv || [];
    let stored = ''; try { stored = sessionStorage.getItem('u:' + me.value + ':clTrip') || ''; } catch {}
    selected.value = trips.value.find(t => t.id === plannerUi.collabId)?.id || trips.value.find(t => t.id === selected.value)?.id || trips.value.find(t => t.id === stored)?.id || trips.value[0]?.id || '';
    if (selected.value) await loadTrip(); else trip.value = null;
  } catch(e) { error.value = e.message; } finally { loading.value = false; }
}
function changeTrip() { plannerUi.collabId=selected.value; loadTrip(); }
async function loadTrip() {
  const n = ++revision, id = selected.value; if (!id) { trip.value = null; return; }
  error.value = ''; board.value = null; report.value = null;
  try {
    const t = await request(base()); if (n !== revision) return;
    trip.value = t; try { sessionStorage.setItem('u:' + me.value + ':clTrip',id); } catch {}
    await loadPane(n);
  } catch(e) { if (n === revision) { trip.value = null; error.value = e.message; } }
}
async function loadPane(n = revision) {
  if (!trip.value) return;
  const path = base(), p = pane.value;
  try {
    if (p === 'votes') { const r = await request(path + '/candidates'); if (n === revision && p === pane.value) board.value = r; }
    if (p === 'members') {
      const [m,i] = await Promise.all([request(path + '/members'),owner.value ? request(path + '/invitations') : Promise.resolve([])]);
      if (n === revision && p === pane.value) { members.value = m || []; sent.value = i || []; }
    }
    if (p === 'discuss') {
      const [c,g] = await Promise.all([request(path + '/comments'),request(path + '/changelog?limit=50')]);
      if (n === revision && p === pane.value) { comments.value = c || []; changes.value = g || []; }
    }
  } catch(e) { if (n === revision) error.value = e.message; }
}
watch(board, value => { plannerUi.voteBoard = value; });
watch(pane, () => { error.value = ''; message.value = ''; loadPane(); });
async function act(fn, success, after) {
  if (busy.value) return;
  busy.value = true; error.value = ''; message.value = '';
  try { await fn(); message.value = success; if (after) after(); await loadTrip(); }
  catch(e) { error.value = e.message; if (/版本|冲突|已被他人/.test(e.message)) await loadTrip(); }
  finally { busy.value = false; }
}
function addCandidate() {
  if (!candidate.value.name.trim()) return;
  const c = candidate.value;
  return act(() => send(base() + '/candidates','POST',{...c,name:c.name.trim(),city:c.city.trim() || null,note:c.note.trim() || null}),'候选已添加',() => { candidate.value = {name:'',kind:'ATTRACTION',city:'',note:''}; });
}
function vote(id, choice) { return act(() => send(base() + '/candidates/' + encodeURIComponent(id) + '/votes','POST',{choice}),'已更新投票'); }
function withdraw(id) { return act(() => send(base() + '/candidates/' + encodeURIComponent(id) + '/votes','DELETE'),'已撤回'); }
function removeCandidate(c) { if (confirm('删除候选「' + c.name + '」？')) return act(() => send(base() + '/candidates/' + encodeURIComponent(c.id),'DELETE'),'候选已删除'); }
function openApply(c) { target.value = c; applyDate.value = ''; error.value = ''; applyDialog.value.showModal(); }
function apply() {
  if (!target.value || !applyDate.value) return;
  const c = target.value;
  return act(() => send(base() + '/candidates/' + encodeURIComponent(c.id) + '/apply?version=' + board.value.itineraryVersion,'POST',{date:applyDate.value,title:c.name,location:c.city || null,note:c.note || null}),'已写入每日安排',() => applyDialog.value.close());
}
function openDeadline(c) {
  deadlineTarget.value=c;
  const d=c.voteDeadline ? new Date(c.voteDeadline) : null;
  deadlineValue.value=d ? new Date(d.getTime()-d.getTimezoneOffset()*60000).toISOString().slice(0,16) : '';
  deadlineDialog.value.showModal();
}
function saveDeadline() {
  const c=deadlineTarget.value;
  const deadline=deadlineValue.value ? new Date(deadlineValue.value).toISOString() : null;
  return act(()=>send(base()+'/candidates/'+encodeURIComponent(c.id)+'/deadline','PUT',{deadline}),'截止时间已更新',()=>deadlineDialog.value.close());
}
function restoreVersion(g) {
  if (!confirm('恢复 v'+g.version+'？当前方案、日程、交通、住宿和费用将被替换，成员权限保持不变。')) return;
  return act(()=>send(base()+'/restore/'+g.version+'?version='+trip.value.version,'POST'),'已恢复历史内容并生成新版本');
}
function sendInvite() {
  if (!invite.value.username.trim()) return;
  return act(() => send(base() + '/invitations','POST',{username:invite.value.username.trim(),editSections:invite.value.sections}),'邀请已发出',() => { invite.value = {username:'',sections:[]}; });
}
function cancelInvite(id) { return act(() => send('/api/invitations/' + encodeURIComponent(id),'DELETE'),'已撤回'); }
function updateMember(m) { return act(() => send(base() + '/members/' + encodeURIComponent(m.username) + '?version=' + trip.value.version,'PUT',{editSections:m.editSections || []}),'已更新编辑权'); }
function removeMember(m) { if (confirm('移除成员「' + m.username + '」？')) return act(() => send(base() + '/members/' + encodeURIComponent(m.username) + '?version=' + trip.value.version,'DELETE'),'已移除'); }
function leave() { if (confirm('退出此行程？')) return act(() => send(base() + '/leave','POST',{}),'已退出行程',() => { selected.value = ''; refresh(); }); }
function postComment() {
  if (!comment.value.trim()) return;
  return act(() => send(base() + '/comments','POST',{content:comment.value.trim()}),'留言已发表',() => { comment.value = ''; });
}
function archive() {
  if (!trip.value || (!trip.value.archived && !confirm('归档后行程转为只读，确认归档？'))) return;
  return act(() => send(base() + (trip.value.archived ? '/unarchive' : '/archive'),'POST',{}),'已更新归档状态',refresh);
}
async function getAdvice() {
  if (busy.value) return; busy.value = true; error.value = '';
  try { report.value = await send('/api/agent/itineraries/' + encodeURIComponent(selected.value) + '/advice','POST',{travelers:adviceForm.value.travelers === '' ? null : Number(adviceForm.value.travelers),includeWeather:adviceForm.value.weather}); }
  catch(e) { error.value = e.message; } finally { busy.value = false; }
}
async function showInvites() { inviteDialog.value.showModal(); try { invitations.value = await request('/api/invitations') || []; } catch(e) { error.value = e.message; } }
function respond(id, action) {
  return act(() => send('/api/invitations/' + encodeURIComponent(id) + '/' + action,'POST',{}),'邀请已处理',() => { inviteDialog.value.close(); refresh(); });
}
function mine(row) { return (row.votes || []).find(v => v.voter === me.value)?.choice; }
function kind(k) { return {ATTRACTION:'景点',LODGING:'住宿',OTHER:'其他'}[k] || k; }
watch(()=>plannerUi.activeView, v=>{if(v === 'collab') { if(plannerUi.collabId) selected.value=plannerUi.collabId; pane.value=plannerUi.collabPane; refresh(); }},{immediate:true});
onMounted(() => {
  poll = setInterval(async () => {
    if (pane.value !== 'discuss' || !trip.value || document.hidden || plannerUi.activeView !== 'collab') return;
    try { comments.value = await request(base() + '/comments') || []; } catch {}
  },4000);
});
onUnmounted(() => { clearInterval(poll); });
</script>
<template>
<section class="view" id="viewCollab" :hidden="plannerUi.activeView !== 'collab'" aria-label="协作"><div class="cl-shell">
  <div class="trips-head"><h1>同行协作</h1><span class="sub">{{ trip ? trip.title + ' · v' + trip.version + ' · ' + (owner ? '创建者' : '成员') : '选一个行程，开始多人决策' }}</span>
    <button class="btn btn-outline" @click="showInvites">我的邀请 {{ invitations.length || '' }}</button></div>
  <div class="cl-bar"><select class="cl-select" aria-label="选择同行行程" v-model="selected" :disabled="!trips.length" @change="changeTrip"><option v-if="!trips.length" value="">暂无可选行程</option><option v-for="t in trips" :key="t.id" :value="t.id">{{ t.title }} {{ t.archived ? '（已归档）' : '' }} · v{{ t.version }}</option></select>
    <button class="btn btn-outline" @click="refresh">刷新</button><button v-if="owner" class="btn btn-outline" :disabled="busy" @click="archive">{{ trip.archived ? '取消归档' : '归档' }}</button></div>
  <p v-if="error" role="alert">{{ error }}</p><p v-if="message" role="status">{{ message }}</p>
  <p v-if="trip?.archived" class="cl-archived">此行程已归档，内容只读。</p>
  <template v-if="trip">
    <nav class="cl-subtabs" role="tablist"><button v-for="[key,label] in panes" :key="key" role="tab" :aria-selected="pane === key" @click="pane = key">{{ label }}</button></nav>
    <div class="cl-pane" v-if="pane === 'votes'">
      <div v-if="board" class="cl-stats">应参与 {{ board.participantCount }} · 已表态 {{ board.voterCount }} · 候选 {{ board.candidateCount }} · 总票 {{ board.totalVotes }}</div>
      <p v-for="n in board?.notes || []" :key="n" class="cl-notes">{{ n }}</p>
      <form v-if="!readonly" class="cl-form" @submit.prevent="addCandidate"><div class="cl-row">
        <label>名称<input v-model="candidate.name" maxlength="80" required></label><label>类型<select v-model="candidate.kind"><option v-for="[k,l] in [['ATTRACTION','景点'],['LODGING','住宿'],['OTHER','其他']]" :key="k" :value="k">{{ l }}</option></select></label>
        <label>城市<input v-model="candidate.city" maxlength="40"></label></div><label>备注<input v-model="candidate.note" maxlength="500"></label><button class="btn btn-primary" :disabled="busy">添加候选</button></form>
      <p v-if="board && !board.candidates?.length" class="trip-empty">还没有候选。</p>
      <article v-for="row in board?.candidates || []" :key="row.candidate.id" class="cl-card">
        <div class="cl-cand-head"><h3>{{ row.candidate.name }} <span class="cl-kind">{{ kind(row.candidate.kind) }}</span> <span v-if="board.leaderId === row.candidate.id" class="cl-lead">领先</span></h3><span class="cl-score">净支持 {{ row.score }}</span></div>
        <p class="m">{{ row.candidate.city }} · {{ row.candidate.proposedBy }}</p>
        <p v-if="row.candidate.voteDeadline">投票截止 {{ new Date(row.candidate.voteDeadline).toLocaleString() }}</p><p>{{ row.candidate.note }}</p>
        <div class="cl-voters"><span v-for="v in row.votes || []" :key="v.voter" class="cl-voter">{{ v.voter }} · {{ choices.find(c => c[0] === v.choice)?.[1] || v.choice }}</span></div>
        <div class="cl-voteacts"><button v-for="[k,l,cls] in choices" :key="k" :class="'cl-vbtn ' + cls" :aria-pressed="mine(row) === k" :disabled="readonly || busy" @click="vote(row.candidate.id,k)">{{ l }}</button>
          <button v-if="mine(row)" class="cl-vbtn" :disabled="readonly || busy" @click="withdraw(row.candidate.id)">撤回</button>
          <button v-if="!readonly && (owner || row.candidate.proposedBy === me)" class="cl-vbtn" @click="openDeadline(row.candidate)">设置截止</button>
          <button v-if="!readonly && (owner || row.candidate.proposedBy === me)" class="cl-vbtn" @click="removeCandidate(row.candidate)">删除</button>
          <button v-if="!readonly && canDaily" class="cl-vbtn" @click="openApply(row.candidate)">采纳进日程</button></div>
      </article>
    </div>
    <div class="cl-pane" v-if="pane === 'members'">
      <form v-if="owner && !readonly" class="cl-form" @submit.prevent="sendInvite"><label>受邀账号<input v-model="invite.username" maxlength="40" required></label>
        <p>接受后可编辑的板块</p><label v-for="[k,l] in sections" :key="k" class="cl-chip"><input type="checkbox" v-model="invite.sections" :value="k">{{ l }}</label>
        <button class="btn btn-primary" :disabled="busy">发起邀请</button></form>
      <div v-if="owner" class="cl-card"><h3>发出的邀请</h3><div v-for="i in sent" :key="i.id" class="cl-member">{{ i.invitee }} · {{ i.status }}
        <button v-if="i.status === 'PENDING' && !readonly" class="cl-vbtn" @click="cancelInvite(i.id)">撤回</button></div><p v-if="!sent.length">暂无邀请</p></div>
      <div class="cl-card"><h3>成员</h3><p>{{ trip.owner }} · 创建者</p>
        <div v-for="m in members" :key="m.username" class="cl-member"><div>{{ m.username }}<div class="cl-secs">
          <label v-for="[k,l] in sections" :key="k" class="cl-chip"><input type="checkbox" v-model="m.editSections" :value="k" :disabled="!owner || readonly || busy" @change="updateMember(m)">{{ l }}</label></div></div>
          <button v-if="owner && !readonly" class="cl-vbtn" @click="removeMember(m)">移除</button></div>
        <button v-if="!owner" class="btn btn-outline" @click="leave">退出行程</button></div>
    </div>
    <div class="cl-pane" v-if="pane === 'discuss'">
      <form v-if="!readonly" class="cl-form" @submit.prevent="postComment"><label>发表留言<textarea v-model="comment" maxlength="2000" required></textarea></label><button class="btn btn-primary" :disabled="busy">发表留言</button></form>
      <div class="cl-card"><h3>留言</h3><div v-for="c in comments" :key="c.id" class="cl-comment"><b>{{ c.author }}</b> · {{ c.createdAt }}<p>{{ c.content }}</p></div><p v-if="!comments.length">还没有留言。</p></div>
      <div class="cl-card"><h3>修改记录</h3><div v-for="(g,i) in changes" :key="i" class="cl-log">{{ g.at }} · {{ g.section }} · {{ g.summary }} · {{ g.actor }} · v{{ g.version }}
        <button v-if="owner && !readonly && g.restorable && g.version !== trip.version" class="cl-vbtn" :disabled="busy" @click="restoreVersion(g)">恢复此版本</button></div></div>
    </div>
    <div class="cl-pane" v-if="pane === 'advice'"><form class="cl-form" @submit.prevent="getAdvice"><label>分摊人数<input v-model="adviceForm.travelers" type="number" min="1" max="99"></label>
      <label><input v-model="adviceForm.weather" type="checkbox"> 查询天气</label><button class="btn btn-primary" :disabled="busy">生成综合建议</button></form>
      <div v-if="report" class="cl-card"><h3>风险</h3><div v-for="(r,i) in report.risks || []" :key="i" :class="'cl-risk ' + r.severity"><b>{{ r.message }}</b><p>{{ r.basis }}</p><p>{{ r.suggestion }}</p></div>
        <h3>可讨论的调整</h3><p v-for="(s,i) in report.suggestions || []" :key="i">{{ s }}</p><h3>模型建议</h3><p>{{ report.advice || '模型未配置或本次调用失败。' }}</p>
        <p v-for="(n,i) in report.notices || []" :key="i">{{ n }}</p><p>{{ (report.sources || []).join('、') }} · v{{ report.version }}</p></div></div>
  </template>
  <div v-else class="trip-empty" role="status">
    <svg class="ico tool-symbol" aria-hidden="true"><use href="#i-collab"/></svg>
    {{loading?'正在读取…':trips.length?'选择一份行程，一起安排。':'保存行程或接受邀请后，就能一起规划。'}}
    <button v-if="!loading && !trips.length" class="desk-red" @click="plannerUi.board=plannerUi.draft?'draft':'popular';navigate('plan')">{{plannerUi.draft?'查看当前计划':'去规划行程'}} ↗</button>
  </div>
  <dialog ref="deadlineDialog"><form @submit.prevent="saveDeadline"><h2>投票截止时间</h2>
    <p>{{ deadlineTarget?.name }}</p><label>本地时间<input type="datetime-local" v-model="deadlineValue"></label>
    <p>留空表示不设截止时间。</p><button class="btn btn-primary" :disabled="busy">保存</button>
    <button type="button" @click="deadlineDialog.close()">取消</button></form></dialog>
  <dialog ref="inviteDialog"><h2>我的待处理邀请</h2><div v-for="i in invitations" :key="i.id" class="cl-card">{{ i.itineraryTitle || i.itineraryId }} · {{ i.inviter }}
    <div><button class="btn btn-primary" :disabled="busy" @click="respond(i.id,'accept')">接受</button><button class="btn btn-outline" :disabled="busy" @click="respond(i.id,'reject')">拒绝</button></div></div>
    <p v-if="!invitations.length">没有待处理的邀请。</p><button @click="inviteDialog.close()">关闭</button></dialog>
  <dialog ref="applyDialog"><form @submit.prevent="apply"><h2>采纳候选写入日程</h2><p>{{ target?.name }}</p><label>写入哪一天<input v-model="applyDate" type="date" required></label>
    <p v-if="error" role="alert">{{ error }}</p><button class="btn btn-primary" :disabled="busy">写入每日安排</button><button type="button" @click="applyDialog.close()">取消</button></form></dialog>
</div></section>
</template>

