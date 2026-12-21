<script setup>
import FloatingMascot from "../../components/FloatingMascot.vue";
import { ref, onMounted } from 'vue';
import { useTheme } from '../../composables/useTheme.js';
const { mode, dark, cycle } = useTheme();
const profile = ref(null);
const notify = ref(true);
try { notify.value = localStorage.getItem('travel.notify') !== 'off'; } catch {}
function toggleNotify() {
  notify.value = !notify.value;
  try { localStorage.setItem('travel.notify', notify.value ? 'on' : 'off'); } catch {}
}
onMounted(async () => {
  try { const r = await fetch('/api/account/me', { credentials: 'same-origin' }); if (r.ok) profile.value = await r.json(); } catch {}
});
async function logout() {
  try { await fetch('/api/logout', { method: 'POST', credentials: 'same-origin' }); }
  finally { location.replace('/'); }
}
function security() { alert('账号安全：登录限流已启用（8 次/分）。完整的密码与登录设备管理即将上线。'); }
function about() { alert('出逃计划 v1.0 · 旅行助手\n看板娘：游小满'); }
</script>
<template>
<div style="display: contents">

<header class="app-topbar">
  <RouterLink class="back" to="/planner" title="返回工作台" aria-label="返回工作台">‹</RouterLink>
  <h1>设置</h1>
  <span class="sub">个人中心</span>
  <span class="sp"></span>
  <button class="iconbtn" type="button" id="themeBtn" @click="cycle" title="外观：跟随系统" aria-label="切换外观">
    <svg class="ico" id="themeIcon"><use :href="dark ? '#i-sun' : '#i-moon'"/></svg>
  </button>
</header>

<main class="set">
  <div class="set-head">
    <span class="av" id="avatar"><img v-if="profile?.avatarUrl" :src="profile.avatarUrl" :alt="profile.username"><template v-else>{{ profile?.username?.charAt(0).toUpperCase() || '·' }}</template></span>
    <div>
      <div class="nm" id="uname">{{ profile?.username || '加载中…' }}</div>
      <div class="rl" id="urole">{{ profile ? (profile.role || '用户') + ' · 已登录' : '—' }}</div>
    </div>
    <span class="sp"></span>
    <button class="btn btn-outline btn-sm" type="button" id="logoutBtn" @click="logout">注销</button>
  </div>

  <div class="set-row">
    <svg class="ico" aria-hidden="true"><use href="#i-theme"/></svg>
    <div class="tx"><div class="t">主题</div><div class="d">跟随系统 / 浅色 / 深色</div></div>
    <div class="theme-seg" id="themeSeg" role="group" aria-label="主题">
      <button type="button" data-mode="auto" :aria-pressed="mode === 'auto'" @click="mode = 'auto'">系统</button>
      <button type="button" data-mode="light" :aria-pressed="mode === 'light'" @click="mode = 'light'">浅色</button>
      <button type="button" data-mode="dark" :aria-pressed="mode === 'dark'" @click="mode = 'dark'">深色</button>
    </div>
  </div>
  <div class="set-row">
    <svg class="ico" aria-hidden="true"><use href="#i-bell"/></svg>
    <div class="tx"><div class="t">协作动态通知</div><div class="d">成员投票、采纳、邀请时提醒</div></div>
    <span class="switch" id="notifySwitch" role="switch" :aria-checked="notify" :class="{ on: notify }" @click="toggleNotify" @keydown.enter.prevent="toggleNotify" @keydown.space.prevent="toggleNotify" tabindex="0"></span>
  </div>
  <div class="set-row is-btn" id="securityRow" @click="security" @keydown.enter="security" @keydown.space.prevent="security" role="button" tabindex="0">
    <svg class="ico" aria-hidden="true"><use href="#i-shield"/></svg>
    <div class="tx"><div class="t">账号安全</div><div class="d">登录限流已启用（8 次/分）</div></div>
    <span class="sp">›</span>
  </div>
  <div class="set-row is-btn" id="aboutRow" @click="about" @keydown.enter="about" @keydown.space.prevent="about" role="button" tabindex="0">
    <svg class="ico" aria-hidden="true"><use href="#i-info"/></svg>
    <div class="tx"><div class="t">关于</div><div class="d">出逃计划 v1.0 · 旅行助手</div></div>
    <span class="sp">›</span>
  </div>

  <p class="notice-bar" style="margin-top:16px">本地演示环境 · 设置仅保存在本机浏览器与会话中。</p>
</main>

<!-- 图标符号（与 index.html / planner.html 同源，保持一致） -->
<svg id="glyphDefs" xmlns="http://www.w3.org/2000/svg" width="0" height="0" style="position:absolute;overflow:hidden" aria-hidden="true">
<symbol id="i-theme" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="8.5"/><path d="M12 3.5 A8.5 8.5 0 0 1 12 20.5 Z" fill="currentColor" stroke="none"/></symbol>
<symbol id="i-auto" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="8.5"/><path d="M12 3.5 V20.5 M3.8 9 H20.2 M3.8 15 H20.2"/></symbol>
<symbol id="i-sun" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M20.5 12 A8.5 8.5 0 1 1 12 3.5 A8.5 8.5 0 0 1 20.5 12 Z"/><circle cx="12" cy="12" r="3.4"/><path d="M12 2 V3.7 M12 20.3 V22 M2 12 H3.7 M20.3 12 H22 M5.4 5.4 L6.6 6.6 M17.4 17.4 L18.6 18.6 M18.6 5.4 L17.4 6.6 M6.6 17.4 L5.4 18.6" opacity=".7"/></symbol>
<symbol id="i-moon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M15.8 3.6 A8.7 8.7 0 1 0 20.3 15.4 A6.9 6.9 0 0 1 15.8 3.6 Z"/></symbol>
<symbol id="i-bell" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M6 17 H18 L16.5 13 V10 a4.5 4.5 0 0 0 -9 0 V13 Z"/><circle cx="12" cy="19.5" r="1.6" fill="currentColor" stroke="none"/></symbol>
<symbol id="i-shield" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3 L19 6 V11 C19 16 16 19.5 12 21 C8 19.5 5 16 5 11 V6 Z"/><path d="M9 11.5 L11 13.5 L15.5 9" opacity=".7"/></symbol>
<symbol id="i-info" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="8.5"/><path d="M12 11 V16"/><circle cx="12" cy="8" r="1" fill="currentColor" stroke="none"/></symbol>
</svg>




</div>
<FloatingMascot />
</template>
