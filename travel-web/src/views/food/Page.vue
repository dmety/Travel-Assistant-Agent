<script setup>
import FloatingMascot from "../../components/FloatingMascot.vue";
import { ref, computed } from 'vue';
import { useTheme } from '../../composables/useTheme.js';
import FoodResults from './FoodResults.vue';
import { request } from '../../services/http.js';
const { dark, cycle } = useTheme();
const query = ref('');
const city = ref('');
const result = ref(null);
const loading = ref(false);
const error = ref('');
const restaurants = computed(() => (result.value?.facts || []).filter(f => f?.type === 'CONTENT' && f.value?.category === 'FOOD' && f.value.kind !== 'DISH_HINT'));
const hints = computed(() => (result.value?.facts || []).find(f => f?.value?.kind === 'DISH_HINT')?.value?.names?.slice(0, 8) || []);
const note = computed(() => error.value || (loading.value ? '正在检索「' + query.value + '」附近的餐馆…' :
  result.value ? (restaurants.value.length ? '已返回 ' + restaurants.value.length + ' 家餐馆。人均与营业状态出行前请再核实。' : '本次没有找到可展示的餐馆。') +
  ' ' + (result.value.notices || []).join(' ') : '输入城市或景点后点「找吃的」。餐馆、评分、人均、距离都来自实时检索。'));
async function search() {
  const q = query.value.trim();
  if (!q || loading.value) return;
  loading.value = true; error.value = ''; result.value = null;
  try {
    const find = key => request('/api/attractions?limit=1&' + key + '=' + encodeURIComponent(q));
    let anchor = (await find('city'))?.items?.[0];
    if (!anchor) anchor = (await find('name'))?.items?.[0];
    if (anchor?.lat == null || anchor.lon == null || !anchor.coordinateSystem) {
      error.value = '知识库里没有「' + q + '」的可用坐标锚点。可换个收录的城市试试。'; return;
    }
    city.value = anchor.city || q.replace(/景区|风景名胜区|市$/g, '');
    const response = await request('/api/agent/invoke', { method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ intent: 'FOOD_RECOMMEND', context: { city: city.value, includeInspiration: true,
        anchor: { lat: anchor.lat, lon: anchor.lon, coordinateSystem: anchor.coordinateSystem, source: 'KB', referenceName: anchor.name } } }) });
    const data = response?.result || {};
    if (data.status === 'REFUSED') { error.value = '本次未返回餐馆（' + ((data.unknownFields || []).join('、') || data.advice || '条件不足') + '）。'; return; }
    result.value = data;
  } catch (e) { error.value = '检索失败：' + e.message; }
  finally { loading.value = false; }
}
</script>
<template>
<div style="display: contents">

<header class="app-topbar">
  <RouterLink class="back" to="/planner" title="返回工作台" aria-label="返回工作台">‹</RouterLink>
  <h1>美食推荐</h1>
  <span class="sub" id="locLabel">{{ city || '实时检索' }}</span>
  <span class="sp"></span>
  <button class="iconbtn" type="button" id="themeBtn" @click="cycle" title="外观：跟随系统" aria-label="切换外观">
    <svg class="ico" id="themeIcon"><use :href="dark ? '#i-sun' : '#i-moon'"/></svg>
  </button>
</header>

<main class="app-wrap">
  <div class="food-head">
    <h2>想吃这一口</h2>
    <span class="sp"></span>
    <span class="loc">城市或景点 · 实时检索</span>
  </div>
  <form class="set-row" id="askForm" @submit.prevent="search" style="background:var(--surface);border:1px solid var(--line);border-radius:var(--r-card);margin-bottom:6px">
    <svg class="ico" aria-hidden="true"><use href="#i-ai"/></svg>
    <input class="field" id="askInput" v-model="query" style="margin:0;flex:1" placeholder="例如：武当山 / 杭州" autocomplete="off" />
    <button class="btn btn-primary btn-sm" type="submit" id="askBtn" :disabled="loading">找吃的</button>
  </form>
  <p class="notice-bar" id="askNote" style="margin-top:8px" role="status">{{ note }}</p>

  <FoodResults :result="result" :restaurants="restaurants" :hints="hints" />
</main>

<svg id="glyphDefs" xmlns="http://www.w3.org/2000/svg" width="0" height="0" style="position:absolute;overflow:hidden" aria-hidden="true">
<symbol id="i-bowl" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 11 H20 a8 8 0 0 1 -16 0 Z"/><path d="M8 4 C8 6 6 6 6 8 M12 3 C12 5 10 5 10 7.5 M16 4 C16 6 14 6 14 8" opacity=".6"/></symbol>
<symbol id="i-ai" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3.5 17.5 L8 10 L6.5 6.5 L12 8.5 L17 4.5"/><path d="M3.5 20.5 H20.5"/><circle cx="17" cy="4.5" r="2.2" fill="currentColor" stroke="none"/><path d="M17 12.5 L20.5 9" opacity=".55"/></symbol>
<symbol id="i-map" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4.5 3.5 H18 A2 2 0 0 1 20 5.5 V14 L14 20.5 H5.5 A2 2 0 0 1 3.5 18.5 V5.5 A2 2 0 0 1 4.5 3.5 Z"/><path d="M6.5 15 L10 9 L9 12 L14 13 L17 8"/><circle cx="17" cy="8" r="1.7" fill="currentColor" stroke="none"/></symbol>
<symbol id="i-sun" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M20.5 12 A8.5 8.5 0 1 1 12 3.5 A8.5 8.5 0 0 1 20.5 12 Z"/><circle cx="12" cy="12" r="3.4"/><path d="M12 2 V3.7 M12 20.3 V22 M2 12 H3.7 M20.3 12 H22 M5.4 5.4 L6.6 6.6 M17.4 17.4 L18.6 18.6 M18.6 5.4 L17.4 6.6 M6.6 17.4 L5.4 18.6" opacity=".7"/></symbol>
<symbol id="i-moon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M15.8 3.6 A8.7 8.7 0 1 0 20.3 15.4 A6.9 6.9 0 0 1 15.8 3.6 Z"/></symbol>
</svg>




</div>
<FloatingMascot />
</template>
