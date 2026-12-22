<script setup>
import { plannerUi } from "../../../stores/planner.js";
import { ref, computed, watch } from 'vue';
import { request } from '../../../services/http.js';
const status = ref(null), groups = ref([]), expanded = ref([]), query = ref(''), searched = ref(''), items = ref([]), selected = ref(null);
const loading = ref(false), searching = ref(false), error = ref(''), searchError = ref(''), groupError = ref('');
const meta = computed(() => status.value?.available ? '已加载 · 覆盖 ' + (status.value.cityCount ?? '未知') + ' 城 · ' + (status.value.count ?? '未知') + ' 条' : '检索城市或景点');
let revision = 0, searchRevision = 0;
async function refresh() {
  const n = ++revision; loading.value = true; error.value = ''; groupError.value = '';
  try {
    const s = await request('/api/attractions/status'); if (n !== revision) return;
    status.value = s;
    if (s.available) {
      try { const g = await request('/api/attractions/provinces'); if (n === revision) groups.value = Array.isArray(g) ? g : []; }
      catch(e) { if (n === revision) groupError.value = e.message; }
    }
  } catch(e) { if (n === revision) { error.value = e.message; status.value = null; } }
  finally { if (n === revision) loading.value = false; }
}
function toggle(p) { expanded.value = expanded.value.includes(p) ? expanded.value.filter(x => x !== p) : [...expanded.value,p]; }
async function search(city) {
  if (typeof city === 'string') query.value = city;
  const q = query.value.trim(); if (!q) return;
  const n = ++searchRevision; searched.value = q; searching.value = true; searchError.value = ''; selected.value = null; items.value = [];
  try {
    const find = key => request('/api/attractions?limit=50&' + key + '=' + encodeURIComponent(q));
    let data = await find('city'); if (!data.items?.length) data = await find('name');
    if (n === searchRevision) items.value = data.items || [];
  } catch(e) { if (n === searchRevision) searchError.value = e.message; }
  finally { if (n === searchRevision) searching.value = false; }
}
function ticketStatus(s) { return s?.toUpperCase() === 'VERIFIED' ? '已核验' : '待核验'; }
watch(()=>plannerUi.activeView, v=>{if(v === 'kb') refresh();},{immediate:true});
</script>
<template>
<section class="view" id="viewKb" :hidden="plannerUi.activeView !== 'kb'" aria-label="景点知识库">
  <div class="trips-head"><h1>景点知识库</h1><span class="sub">{{ meta }}</span>
    <button class="btn btn-outline" @click="refresh">刷新状态</button></div>
  <div v-if="loading || error || !status?.available" class="trip-empty">{{ loading ? '正在读取知识库状态…' : error || status?.reason || '知识库尚未就绪。' }}</div>
  <div v-else class="kb"><aside class="kb-side">
    <form class="kb-search" @submit.prevent="search()"><input class="field" v-model="query" placeholder="城市或景点"><button class="btn btn-primary btn-sm">搜</button></form>
    <div class="kb-status ok">知识库 {{ meta }}</div><div class="city-grp">全部城市 · 按省份</div>
    <p v-if="groupError">{{ groupError }}</p>
    <template v-for="g in groups" :key="g.province">
      <button :class="['kb-prov',{open:expanded.includes(g.province)}]" @click="toggle(g.province)"><span class="car">▶</span> {{ g.province }} <span class="cnt">{{ g.count }}</span></button>
      <div v-if="expanded.includes(g.province)" class="kb-prov-body">
        <button v-for="c in g.cities || []" :key="c.city" class="city" @click="search(c.city)">{{ c.city }} <span class="cnt">{{ c.count }}</span></button>
      </div>
    </template>
  </aside>
  <div class="kb-main"><div class="kb-list"><div class="lh">{{ searching ? '检索中…' : searched ? '“' + searched + '” · ' + items.length + ' 条' : '检索城市或景点' }}</div>
    <p v-if="searchError" class="trip-empty">{{ searchError }}</p>
    <p v-else-if="!searching && !items.length" class="trip-empty">{{ searched ? '没有匹配结果。' : '输入城市或景点名开始检索。' }}</p>
    <button v-for="a in items" :key="a.id || a.name" :class="['spot',{'is-active':selected === a}]" @click="selected = a">
      <div><div class="nm">{{ a.name }}</div><div class="meta">{{ [a.level,a.rating && '评分 ' + a.rating,a.city].filter(Boolean).join(' · ') }}</div></div>
      <span class="sp"></span><span v-if="a.ticketStatus" class="st">{{ ticketStatus(a.ticketStatus) }}</span>
    </button>
  </div><div v-if="selected" class="kb-detail">
    <div class="detail-h"><span class="seal"><svg viewBox="0 0 64 64"><use href="#mark-full"/></svg></span><h3>{{ selected.name }}</h3></div>
    <div class="detail-meta">{{ [selected.city,selected.province,selected.level].filter(Boolean).join(' · ') }}</div>
    <div class="kv"><div v-for="[label,value] in [['门票',selected.ticketText ?? selected.ticket],['开放',selected.openTimeText ?? selected.openTime],['建议游',selected.suggestedDuration],['地址',selected.address]]" :key="label" class="k">{{ label }}<b>{{ value || '—' }}</b></div></div>
    <div v-if="selected.description" class="detail-sec"><div class="t">简介</div><p>{{ selected.description }}</p></div>
    <div class="detail-sec"><div class="t">贴士</div><p>{{ selected.tips || '—' }}</p></div>
  </div></div></div>
</section>
</template>
