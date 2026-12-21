<script setup>
import { plannerUi } from "../../../stores/planner.js";
import { ref, computed, watch } from 'vue';
import { request } from '../../../services/http.js';
import FoodResults from '../../../views/food/FoodResults.vue';
const query = ref(''), result = ref(null), loading = ref(false), error = ref('');
const restaurants = computed(() => (result.value?.facts || []).filter(f => f?.type === 'CONTENT' && f.value?.category === 'FOOD' && f.value.kind !== 'DISH_HINT'));
const hints = computed(() => (result.value?.facts || []).find(f => f?.value?.kind === 'DISH_HINT')?.value?.names?.slice(0,8) || []);
const note = computed(() => error.value || (loading.value ? '正在检索「' + query.value + '」附近的餐馆…' : result.value ?
  (restaurants.value.length ? '已返回 ' + restaurants.value.length + ' 家餐馆，请出行前核实。' : '本次没有找到可展示的餐馆。') + ' ' + (result.value.notices || []).join(' ') : '输入城市或景点后点「找吃的」。'));
async function search() {
  const q = query.value.trim();
  if (!q || loading.value) return;
  loading.value = true; error.value = ''; result.value = null;
  try {
    const find = key => request('/api/attractions?limit=1&' + key + '=' + encodeURIComponent(q));
    let a = (await find('city'))?.items?.[0];
    if (!a) a = (await find('name'))?.items?.[0];
    if (a?.lat == null || a.lon == null || !a.coordinateSystem) { error.value = '知识库没有该地点的可用坐标锚点。'; return; }
    const d = await request('/api/agent/invoke',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({intent:'FOOD_RECOMMEND',context:{
      city:a.city || q.replace(/景区|风景名胜区|市$/g,''),includeInspiration:true,
      anchor:{lat:a.lat,lon:a.lon,coordinateSystem:a.coordinateSystem,source:'KB',referenceName:a.name}
    }})});
    const data = d?.result || {};
    if (data.status === 'REFUSED') { error.value = data.advice || '本次没有返回可用餐馆。'; return; }
    result.value = data;
  } catch(e) { error.value = '检索失败：' + e.message; } finally { loading.value = false; }
}
watch(()=>plannerUi.activeView, v=>{if(v === 'food' && !query.value) query.value=plannerUi.city;});
</script>
<template>
<section class="view" id="viewFood" :hidden="plannerUi.activeView !== 'food'" aria-label="美食推荐"><div class="fd-wrap">
  <div class="trips-head"><h1>美食推荐</h1><span class="sub">由美食 Agent 实时检索</span></div>
  <form class="fd-form" @submit.prevent="search"><input class="field" v-model="query" placeholder="城市或景点，例如：武当山 / 杭州" aria-label="目的地">
    <button class="btn btn-primary" :disabled="loading"><svg class="ico"><use href="#i-bowl"/></svg>找吃的</button></form>
  <p class="fd-note" role="status">{{ note }}</p>
  <FoodResults :result="result" :restaurants="restaurants" :hints="hints"/>
</div></section>
</template>
