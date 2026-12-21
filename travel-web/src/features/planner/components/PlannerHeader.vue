<script setup>
import { computed } from 'vue';
import { plannerUi, navigate } from '../../../stores/planner.js';
import { exportText, exportPdf } from '../actions.js';
import { useTheme } from '../../../composables/useTheme.js';
import { http } from '../../../services/http.js';
const { mode, dark, cycle } = useTheme();
const modes = {auto:'跟随系统',light:'浅色',dark:'深色'};
const tabs = [['plan','规划','map'],['ticket','票务','ticket'],['trips','行程','list'],['collab','协作','collab'],['kb','知识库','search'],['food','美食','bowl']];
const themeLabel = computed(() => '外观：' + modes[mode.value]);

function windowExport(pdf) { if (pdf) exportPdf(); else exportText(); }
function logout() {
  http.post('/api/logout').catch(() => {}).finally(() => {
    try { sessionStorage.clear(); } catch {}
    location.replace('/');
  });
}
</script>
<template>
<header class="topbar">
  <div class="brand"><span class="seal"><svg viewBox="0 0 64 64" aria-hidden="true"><use href="#mark-full"/></svg></span><div><b>旅行助手</b><small>行程工作台</small></div></div>
  <span class="top-sep"></span>
  <nav class="vtabs" role="tablist" aria-label="视图切换">
    <button v-for="[key,label,icon] in tabs" :key="key" type="button" role="tab" :data-view="key" :aria-selected="plannerUi.activeView === key" @click="navigate(key)">
      <svg class="ico"><use :href="'#i-' + icon"/></svg><span>{{ label }}</span></button>
  </nav>
  <div class="trip-name">{{ plannerUi.title }}</div><div class="trip-meta">{{ plannerUi.meta }}</div>
  <div class="avatars" title="行程成员"><i v-for="(m,i) in plannerUi.members" :key="m + i" :class="{owner:i === 0}" :title="m">{{ m.slice(0,1) }}</i></div>
  <div class="top-right"><span class="who"><span class="dot">{{ plannerUi.user.slice(0,1).toUpperCase() }}</span><span>{{ plannerUi.user }}</span></span>
    <button class="iconbtn" type="button" :title="themeLabel" aria-label="切换外观" @click="cycle"><svg class="ico"><use :href="dark ? '#i-sun' : '#i-moon'"/></svg></button>
    <RouterLink class="tbtn keep" to="/settings">设置</RouterLink>
    <button class="tbtn keep" type="button" :disabled="!plannerUi.canExport" aria-label="下载 TXT 行程单" @click="windowExport(false)"><svg class="ico"><use href="#i-export"/></svg><span>TXT</span></button>
    <button class="tbtn keep" type="button" :disabled="!plannerUi.canPdf" aria-label="下载 PDF 攻略" @click="windowExport(true)"><svg class="ico"><use href="#i-export"/></svg><span>PDF</span></button>
    <button class="tbtn keep" type="button" @click="logout">退出</button>
  </div>
</header>
</template>

