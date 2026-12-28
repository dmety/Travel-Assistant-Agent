<script setup>
import ToolDestinations from './ToolDestinations.vue'
import { plannerUi } from "../../../stores/planner.js";
import { ref, computed, watch } from 'vue';
import { request } from '../../../services/http.js';
import FoodResults from '../../../views/food/FoodResults.vue';
const query = ref(''), result = ref(null), loading = ref(false), error = ref('');
const suggestions = computed(()=>[...new Set([plannerUi.draftCity,plannerUi.browseCity,plannerUi.city,'武汉','杭州','丽江','成都','北京'].filter(Boolean))].slice(0,5))
const restaurants = computed(() => (result.value?.facts || []).filter(f => f?.type === 'CONTENT' && f.value?.category === 'FOOD' && f.value.kind !== 'DISH_HINT'));
const hints = computed(() => (result.value?.facts || []).find(f => f?.value?.kind === 'DISH_HINT')?.value?.names?.slice(0,8) || []);
const note = computed(() => error.value || (loading.value ? '正在检索「' + query.value + '」附近的餐馆…' : result.value ?
  (restaurants.value.length ? '已返回 ' + restaurants.value.length + ' 家餐馆，请出行前核实。' : '本次没有找到可展示的餐馆。') + ' ' + (result.value.notices || []).join(' ') : ''));
async function search() {
  const q = query.value.trim();
  if (!q || loading.value) return;
  loading.value = true; error.value = ''; result.value = null;
  try {
    const find = key => request('/api/attractions?limit=1&' + key + '=' + encodeURIComponent(q));
    let a = (await find('city'))?.items?.[0];
    if (!a) a = (await find('name'))?.items?.[0];
    if (a?.lat == null || a.lon == null || !a.coordinateSystem) { error.value = '暂时找不到这个地点的位置，试试附近的景点。'; return; }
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
  <div class="trips-head"><h1>当地美食</h1><span class="sub">按城市或景点查找当地风味</span></div>
  <form class="fd-form" @submit.prevent="search"><input class="field" v-model="query" placeholder="搜索城市或景点" aria-label="目的地">
    <button class="btn btn-primary" :disabled="loading"><svg class="ico"><use href="#i-bowl"/></svg>找吃的</button></form>
  <ToolDestinations v-if="!result && !loading && !error" class="food-scenes" :cities="suggestions" food @choose="query=$event;search()"/>
  <div v-else class="food-shortcuts" aria-label="常用目的地">
    <button v-for="city in suggestions" :key="city" :disabled="loading" @click="query=city;search()">{{city}}</button>
  </div>
  <p v-if="note" class="fd-note" role="status">{{ note }}</p>
  <FoodResults :result="result" :restaurants="restaurants" :hints="hints"/>
</div></section>
</template>
