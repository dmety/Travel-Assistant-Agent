<script setup>
import { plannerUi, navigate } from "../../../stores/planner.js";
import { exportText, exportPdf as downloadPdf, openTickets } from "../actions.js";
import { ref, computed, watch } from 'vue';
import { selectedTrip, openTrip } from '../selection.js';
import { request } from '../../../services/http.js';
import TripWorkstation from './TripWorkstation.vue';
const trips = ref([]), loading = ref(false), error = ref(''), message = ref('');
const meta = computed(() => loading.value ? '正在读取行程' : '共 ' + trips.value.length + ' 个行程');
let revision = 0;
async function refresh() {
  const n = ++revision; loading.value = true; error.value = '';
  try { const list = await request('/api/itineraries?archived=false'); if (n === revision) trips.value = Array.isArray(list) ? list : []; }
  catch(e) { if (n === revision) error.value = e.message; }
  finally { if (n === revision) loading.value = false; }
}
function tickets(t) { openTickets(t); }
async function remove(t) {
  if (!confirm('删除行程「' + (t.title || '未命名') + '」？此操作不可撤销。')) return;
  try { await request('/api/itineraries/' + encodeURIComponent(t.id),{method:'DELETE'}); message.value = '已删除'; await refresh(); }
  catch(e) { message.value = '删除失败：' + e.message; }
}
function bits(t) { return [(t.dailySchedules || []).length ? t.dailySchedules.length + ' 天' : '',t.plan?.destination,'v' + t.version,t.updatedAt?.slice(0,10)].filter(Boolean).join(' · '); }
watch(()=>[plannerUi.activeView,selectedTrip.value], ([view,id])=>{if(view === 'trips' && !id) refresh();},{immediate:true});
</script>
<template>
<section class="view" id="viewTrips" :hidden="plannerUi.activeView !== 'trips'" aria-label="我的行程">
  <div class="trips-head"><h1>我的行程</h1><span class="sub">{{ meta }}</span>
    <button class="btn btn-outline" type="button" @click="refresh"><svg class="ico"><use href="#i-search"/></svg>刷新</button></div>
  <TripWorkstation v-if="selectedTrip" :id="selectedTrip" />
  <div v-show="!selectedTrip">
    <p v-if="message" role="status">{{ message }}</p>
    <div v-if="loading || error || !trips.length" class="trip-empty">{{ loading ? '正在读取…' : error || '保存后的旅行计划会出现在这里。' }}
      <button v-if="!loading && !error" class="desk-red" @click="plannerUi.board=plannerUi.draft?'draft':'popular';navigate('plan')">{{ plannerUi.draft?'查看当前计划':'发现旅行灵感' }}</button>
    </div>
    <div v-else class="trip-list">
      <div v-for="t in trips" :key="t.id" class="trip-card"><h3>{{ t.title || '未命名行程' }}</h3><div class="m">{{ bits(t) }}</div>
        <div class="acts"><button class="btn btn-outline" @click="exportText(t.id)">导出行程单</button>
          <button class="btn btn-outline" @click="downloadPdf(t.id,t.title)">打印 / 保存 PDF</button>
          <button class="btn btn-outline" @click="tickets(t)">按此行程购票</button>
          <button class="btn btn-outline" @click="remove(t)">删除</button>
          <button class="btn btn-outline" @click="openTrip(t.id)">管理</button></div>
      </div>
    </div>
  </div>
</section>
</template>

