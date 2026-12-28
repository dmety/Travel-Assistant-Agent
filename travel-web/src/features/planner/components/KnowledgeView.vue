<script setup>
import ToolDestinations from './ToolDestinations.vue'
import { plannerUi } from "../../../stores/planner.js";
import { ref, computed, watch } from 'vue';
import { request } from '../../../services/http.js';
import { useLocalAlbums } from '../useLocalAlbums.js'
import { recommendPlace } from '../actions.js'
import { ticketLabel } from '../ticketLabel.js'
import { shortCity } from '../discovery.js'
const status = ref(null), groups = ref([]), expanded = ref([]), query = ref(''), searched = ref(''), items = ref([]), selected = ref(null);
const { picture, count } = useLocalAlbums(() => plannerUi.activeView==='kb' ? items.value : [])
function openAlbum(a) {
  recommendPlace({ ...a, city:shortCity(a.city), tag:a.level || a.province, description:a.description || a.address })
}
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
    <form class="kb-search" @submit.prevent="search()"><input class="field" v-model="query" placeholder="城市或景点" aria-label="知识库搜索"><button class="btn btn-primary btn-sm">搜</button></form>
    <div class="city-grp">全部城市 · 按省份</div>
    <p v-if="groupError">{{ groupError }}</p>
    <template v-for="g in groups" :key="g.province">
      <button :class="['kb-prov',{open:expanded.includes(g.province)}]" @click="toggle(g.province)"><span class="car">▶</span> {{ g.province }} <span class="cnt">{{ g.count }}</span></button>
      <div v-if="expanded.includes(g.province)" class="kb-prov-body">
        <button v-for="c in g.cities || []" :key="c.city" class="city" @click="search(c.city)">{{ c.city }} <span class="cnt">{{ c.count }}</span></button>
      </div>
    </template>
  </aside>
  <div class="kb-main"><div class="kb-list"><div class="lh">{{ searching ? '检索中…' : searched ? '“' + searched + '” · ' + items.length + ' 条' : '检索城市或景点' }}</div>
    <ToolDestinations v-if="!searched" :cities="['武汉','杭州','丽江','黄山']" @choose="search"/>
    <p v-if="searchError" class="trip-empty">{{ searchError }}</p>
    <p v-else-if="searched && !searching && !items.length" class="trip-empty">没有匹配结果。</p>
    <button v-for="a in items" :key="a.id || a.name" :class="['spot',{'is-active':selected === a}]" @click="selected = a">
      <img v-if="picture(a)" :src="picture(a)" alt="" loading="lazy">
      <div><div class="nm">{{ a.name }}</div><div class="meta">{{ [a.level,a.rating && '评分 ' + a.rating,a.city].filter(Boolean).join(' · ') }}</div></div>
      <span v-if="a.ticketStatus" class="st" :title="'票价'+ticketStatus(a.ticketStatus)">{{ ticketStatus(a.ticketStatus) }}</span>
    </button>
  </div><div v-if="selected" class="kb-detail">
    <div class="detail-h"><span class="seal"><svg viewBox="0 0 64 64"><use href="#mark-full"/></svg></span><h3>{{ selected.name }}</h3>
      <button v-if="picture(selected)" class="open-album" @click="openAlbum(selected)">{{ count(selected) ? count(selected)+' 处看点' : '实景照片' }} ↗</button>
    </div>
    <div class="detail-meta">{{ [selected.city,selected.province,selected.level].filter(Boolean).join(' · ') }}</div>
    <div class="kv">
      <div class="k">门票<b>{{ ticketLabel(selected) }}</b></div>
      <div v-if="selected.openTime" class="k">开放<b>{{selected.openTime}}</b></div>
      <div v-if="selected.suggestedDuration" class="k">建议游玩<b>{{selected.suggestedDuration}}</b></div>
      <div v-if="selected.address" class="k">地址<b>{{selected.address}}</b></div>
    </div>
    <details v-if="selected.ticketStatus==='verified' && selected.ticket && ticketLabel(selected)!==selected.ticket && !/过期|有效期/.test(selected.ticket)" class="fare">
      <summary>票价详情</summary><p>{{selected.ticket}}</p>
    </details>
    <div v-if="selected.description" class="detail-sec"><div class="t">简介</div><p>{{ selected.description }}</p></div>
    <div v-if="selected.tips" class="detail-sec"><div class="t">贴士</div><p>{{ selected.tips }}</p></div>
  </div></div></div>
</section>
</template>
<style scoped>
.kb-list .spot{border-radius:12px;min-width:0;overflow-wrap:anywhere;text-align:left;flex-wrap:wrap}
.kb-list .spot img{width:54px;height:54px;border-radius:9px;object-fit:cover}
.kb-list .spot>div:first-of-type{flex:1;min-width:86px}
.kb-list .spot .st{font-size:11px;font-weight:400;color:var(--sub)}
.kb-list .spot.is-active,.kb-list .spot:hover{border-color:var(--forest)}
.kb-list .spot .meta{color:var(--sub)}
.fare{margin-top:8px;color:var(--sub);font-size:13px}
.fare summary{cursor:pointer;color:var(--forest);width:fit-content}
.kb-detail .kv{margin-top:10px;gap:8px 24px}
.kb-detail .kv b{font-size:14px}
.detail-h{flex-wrap:wrap}
.open-album{margin-left:auto;padding:6px 12px;border-radius:20px;background:var(--tint);color:var(--forest);font-size:13px}
.open-album:hover{background:var(--forest);color:var(--sheet)}
</style>
