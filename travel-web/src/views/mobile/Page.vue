<script setup>
import { ref, computed, onMounted, nextTick } from 'vue';
import { useTheme } from '../../composables/useTheme.js';
import { request } from '../../services/http.js';
const { mode, dark, cycle } = useTheme();
const panel = ref('pLogin'), main = ref('pTrips'), profile = ref(null), trips = ref([]), messages = ref([]);
const username = ref(''), password = ref(''), host = ref(''), error = ref(''), busy = ref(false);
const chatInput = ref(''), chat = ref([]), chatBusy = ref(false), expanded = ref('');
const notify = ref(true);
try { notify.value = localStorage.getItem('travel.notify') !== 'off'; } catch {}
const titles = { pTrips:'行程', pPlanning:'待规划', pChat:'问小满', pFood:'美食推荐', pMsgs:'消息', pMine:'我的', pSettings:'设置' };
const active = computed(() => trips.value.filter(t => !t.archived));
const pending = computed(() => active.value.filter(t => !t.plan?.destination || !t.dailySchedules?.length));
const list = computed(() => panel.value === 'pPlanning' ? pending.value : active.value);
function toggleNotify() {
  notify.value = !notify.value;
  try { localStorage.setItem('travel.notify', notify.value ? 'on' : 'off'); } catch {}
}
async function loadTrips() {
  try { trips.value = await request('/api/itineraries'); error.value = ''; }
  catch (e) { error.value = e.message; }
}
async function loadMessages() {
  try {
    const rows = await Promise.all(active.value.slice(0, 6).map(async t =>
      (await request('/api/itineraries/' + encodeURIComponent(t.id) + '/changelog?limit=4')).map(c => ({ ...c, title:t.title }))));
    messages.value = rows.flat().sort((a,b) => (b.at || '').localeCompare(a.at || '')).slice(0,20);
  } catch (e) { error.value = e.message; }
}
function show(id) {
  panel.value = id; error.value = '';
  if (['pTrips','pPlanning','pMsgs','pMine'].includes(id)) main.value = id;
  if (id === 'pTrips' || id === 'pPlanning') loadTrips();
  if (id === 'pMsgs') loadMessages();
}
async function login() {
  if (!username.value.trim() || !password.value || busy.value) { error.value = '请输入用户名和密码'; return; }
  busy.value = true; error.value = '';
  try {
    const r = await fetch('/api/login', { method:'POST', credentials:'same-origin',
      headers:{'Content-Type':'application/x-www-form-urlencoded'}, body:new URLSearchParams({ username:username.value.trim(), password:password.value }) });
    if (!r.ok) throw Error('用户名或密码错误');
    password.value = ''; profile.value = await request('/api/account/me'); show('pTrips');
  } catch (e) { error.value = e.message; } finally { busy.value = false; }
}
async function logout() {
  try { await fetch('/api/logout', {method:'POST', credentials:'same-origin'}); }
  finally { profile.value = null; trips.value = []; messages.value = []; chat.value = []; panel.value = 'pLogin'; }
}
async function sendChat() {
  const text = chatInput.value.trim(); if (!text || chatBusy.value) return;
  chat.value.push({who:'我',text}); chatInput.value = ''; chatBusy.value = true;
  try {
    const d = await request('/api/chat', { method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({message:text}) });
    chat.value.push({who:'旅行助手',text:d.reply || d.note || '小满暂时没法回答'});
  } catch (e) { chat.value.push({who:'旅行助手',text:e.message}); }
  finally { chatBusy.value = false; await nextTick(); document.getElementById('chatLog')?.lastElementChild?.scrollIntoView({block:'nearest'}); }
}
function dateRange(t) { return t.plan?.departDate && t.plan?.returnDate ? t.plan.departDate + ' ~ ' + t.plan.returnDate : '未设定日期'; }
function days(t) {
  if (t.dailySchedules?.length) return t.dailySchedules.length + ' 天';
  if (!t.plan?.departDate || !t.plan?.returnDate) return '—';
  const n = Math.round((new Date(t.plan.returnDate) - new Date(t.plan.departDate)) / 86400000) + 1;
  return n > 0 ? n + ' 天' : '—';
}
function back() { show(main.value); }
onMounted(async () => {
  try { const r = await fetch('/api/account/me', { credentials:'same-origin' }); if (r.ok) { profile.value = await r.json(); if (profile.value?.username) show('pTrips'); } } catch {}
});
</script>
<template>
<div style="display: contents">
<div class="phone-stage"><div class="phone" role="application" aria-label="旅行助手移动端">
  <div class="appbar" id="appbar" v-show="panel !== 'pLogin'">
    <button class="back" id="backBtn" @click="back" v-if="!['pTrips','pPlanning','pMsgs','pMine'].includes(panel)">‹</button>
    <h2 id="appTitle">{{ titles[panel] || '旅行助手' }}</h2><span class="sp"></span>
    <button class="iconbtn" id="themeBtn" @click="cycle" aria-label="切换外观"><svg class="ico"><use :href="dark ? '#i-sun' : '#i-moon'"/></svg></button>
  </div>
  <div class="screen">
    <section class="panel m-login" :class="{active:panel === 'pLogin'}" id="pLogin">
      <div class="m-login-mount"><div class="mascot-svg"><img class="m-idle" src="/mascot/mascot-v4-front-idle.png" alt=""></div></div>
      <div class="mascot-cap-m">嗨，我是小满。想去哪儿，说一句就行。</div>
      <form class="login-form" @submit.prevent="login">
        <input class="field" id="loginUser" v-model="username" placeholder="用户名" autocomplete="username">
        <input class="field" id="loginPass" v-model="password" type="password" placeholder="密码" autocomplete="current-password">
        <button class="btn btn-primary" id="loginBtn" :disabled="busy">登录</button>
        <RouterLink to="/?mode=register">注册</RouterLink>
      </form>
    </section>
    <section v-for="id in ['pTrips','pPlanning']" :key="id" :id="id" class="panel" :class="{active:panel === id}">
      <div class="list-head">{{ titles[id] }} <span class="muted">{{ list.length ? '共 ' + list.length + ' 个' : '' }}</span></div>
      <button v-for="t in list" :key="t.id" class="trip-card" @click="expanded = expanded === t.id ? '' : t.id">
        <div class="tc-top"><span class="tc-title">{{ t.title }}</span><span class="tc-badge">进行中</span></div>
        <div class="tc-sub">{{ t.plan?.destination || '未设定目的地' }} · {{ dateRange(t) }}</div>
        <div class="tc-meta">天数 {{ days(t) }} · 成员 {{ (t.members?.length || 0) + 1 }} 人</div>
        <div v-if="expanded === t.id" class="tc-detail"><div class="row">目的地 {{ t.plan?.destination || '未设定' }}</div>
          <div class="row">日期 {{ dateRange(t) }}</div><div class="row">创建者 {{ t.owner }}</div>
          <RouterLink to="/planner#trips" @click.stop>在网页端打开 ›</RouterLink></div>
      </button>
      <div v-if="!list.length" class="empty">暂无{{ titles[id] }}。</div>
    </section>
    <section class="panel" id="pChat" :class="{active:panel === 'pChat'}">
      <div class="m-hero"><div class="mascot-svg"><img class="m-idle" src="/mascot/mascot-v4-front-idle.png" alt=""></div><div class="cap">嗨，我是小满。想去哪儿，说一句就行。</div></div>
      <div id="chatLog"><div v-for="(item,i) in chat" :key="i" class="chat-msg" :class="{ai:item.who === '旅行助手'}"><div class="who">{{ item.who }}</div><div class="m-bubble">{{ item.text }}</div></div></div>
      <form class="chat-box" @submit.prevent="sendChat"><input class="field" id="chatInput" v-model="chatInput" placeholder="问小满：帮我规划…"><button class="btn btn-primary" id="chatSend" :disabled="chatBusy">发送</button></form>
    </section>
    <section class="panel" id="pFood" :class="{active:panel === 'pFood'}"><div class="list-head">美食推荐</div><RouterLink to="/food">打开实时美食检索 ›</RouterLink></section>
    <section class="panel" id="pMsgs" :class="{active:panel === 'pMsgs'}"><div class="list-head">协作动态</div>
      <div v-for="(m,i) in messages" :key="i" class="msg-row"><div class="mr-top">{{ m.actor }} · {{ m.title }}</div><div class="mr-sum">{{ m.summary }}</div><div class="mr-time">{{ m.at }}</div></div>
      <div v-if="!messages.length" class="empty">还没有协作动态。</div></section>
    <section class="panel" id="pMine" :class="{active:panel === 'pMine'}">
      <div class="m-pf"><span class="av">{{ profile?.username?.charAt(0).toUpperCase() || '·' }}</span><div><div class="nm">{{ profile?.username || '未登录' }}</div><div class="rl">已登录</div></div></div>
      <div class="mine-rows"><button v-for="item in [['pTrips','我的行程'],['pMsgs','协作消息'],['pFood','美食推荐'],['pSettings','设置']]" :key="item[0]" class="mine-row" @click="show(item[0])">{{ item[1] }}<span class="sp">›</span></button>
      <button class="mine-row danger" @click="logout">退出登录</button></div>
    </section>
    <section class="panel" id="pSettings" :class="{active:panel === 'pSettings'}">
      <button class="m-set" @click="show('pTrips')">我的行程 ›</button>
      <div class="m-set">主题 <span class="sp"></span><div class="theme-seg">
        <button v-for="item in [['auto','系统'],['light','浅'],['dark','深']]" :key="item[0]" :aria-pressed="mode === item[0]" @click="mode = item[0]">{{ item[1] }}</button>
      </div></div>
      <div class="m-set">协作通知 <span class="sp"></span><button class="switch" :class="{on:notify}" role="switch" :aria-checked="notify" @click="toggleNotify"></button></div>
      <button class="m-set" @click="show('pMine')">返回我的</button>
    </section>
    <p v-if="error" role="alert">{{ error }}</p>
  </div>
  <nav class="tabbar" id="tabbar" v-show="panel !== 'pLogin'" role="tablist">
    <button v-for="item in [['pTrips','行程','route'],['pPlanning','待规划','calendar'],['pChat','＋','plus'],['pMsgs','消息','chat'],['pMine','我的','user']]" :key="item[0]" role="tab" :aria-selected="panel === item[0]" @click="show(item[0])">
      <svg class="ico"><use :href="'#i-' + item[2]"/></svg>{{ item[1] }}
    </button>
  </nav>
</div></div>
<svg id="glyphDefs" xmlns="http://www.w3.org/2000/svg" width="0" height="0" style="position:absolute;overflow:hidden" aria-hidden="true">
<symbol id="i-ai" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3.5 17.5 L8 10 L6.5 6.5 L12 8.5 L17 4.5"/><path d="M3.5 20.5 H20.5"/><circle cx="17" cy="4.5" r="2.2" fill="currentColor" stroke="none"/></symbol>
<symbol id="i-bowl" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 11 H20 a8 8 0 0 1 -16 0 Z"/><path d="M8 4 C8 6 6 6 6 8 M12 3 C12 5 10 5 10 7.5 M16 4 C16 6 14 6 14 8" opacity=".6"/></symbol>
<symbol id="i-theme" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="8.5"/><path d="M12 3.5 A8.5 8.5 0 0 1 12 20.5 Z" fill="currentColor" stroke="none"/></symbol>
<symbol id="i-bell" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M6 17 H18 L16.5 13 V10 a4.5 4.5 0 0 0 -9 0 V13 Z"/><circle cx="12" cy="19.5" r="1.6" fill="currentColor" stroke="none"/></symbol>
<symbol id="i-route" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5 L9 5 L7 11 L14 12 L18 19"/><circle cx="4" cy="5" r="2.1"/><circle cx="18" cy="19" r="2.4" fill="currentColor" stroke="none"/></symbol>
<symbol id="i-shield" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3 L19 6 V11 C19 16 16 19.5 12 21 C8 19.5 5 16 5 11 V6 Z"/></symbol>
<symbol id="i-info" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="8.5"/><path d="M12 11 V16"/><circle cx="12" cy="8" r="1" fill="currentColor" stroke="none"/></symbol>
<symbol id="i-sun" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M20.5 12 A8.5 8.5 0 1 1 12 3.5 A8.5 8.5 0 0 1 20.5 12 Z"/><circle cx="12" cy="12" r="3.4"/><path d="M12 2 V3.7 M12 20.3 V22 M2 12 H3.7 M20.3 12 H22 M5.4 5.4 L6.6 6.6 M17.4 17.4 L18.6 18.6 M18.6 5.4 L17.4 6.6 M6.6 17.4 L5.4 18.6" opacity=".7"/></symbol>
<symbol id="i-moon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M15.8 3.6 A8.7 8.7 0 1 0 20.3 15.4 A6.9 6.9 0 0 1 15.8 3.6 Z"/></symbol>
<symbol id="i-plus" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 5 V19 M5 12 H19"/></symbol>
<symbol id="i-user" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="8" r="3.6"/><path d="M5 20 C5 16 8.4 14 12 14 C15.6 14 19 16 19 20"/></symbol>
<symbol id="i-calendar" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="4" y="5.5" width="16" height="15" rx="2"/><path d="M4 9.5 H20 M8 3 V6.5 M16 3 V6.5"/></symbol>
<symbol id="i-chat" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M5 5 H19 V14 H9.5 L6 18 V14 H5 Z"/><path d="M9 9 H15 M9 11.5 H13" opacity=".7"/></symbol>
<symbol id="i-logout" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14.5 4 H20 V20 H14.5"/><path d="M9.5 8 L4.5 12 L9.5 16"/><path d="M4.5 12 H14.5"/></symbol>
</svg>
</div>
</template>
