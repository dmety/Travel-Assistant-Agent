<script setup>
import { plannerUi, navigate } from "../../../stores/planner.js";
import { exportText, exportPdf as downloadPdf, openTickets } from "../actions.js";
import { ref, computed, watch } from 'vue';
import { selectedTrip, openTrip } from '../selection.js';
import { request } from '../../../services/http.js';
import { highlights, shortCity } from '../discovery.js'
import TripWorkstation from './TripWorkstation.vue';
const trips = ref([]), loading = ref(false), error = ref(''), message = ref('');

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
const query = ref('')
const visible = computed(() => {
  const q = query.value.trim().toLowerCase()
  return trips.value.filter(t => [t.title,t.plan?.destination,t.plan?.departDate,t.plan?.returnDate]
    .some(value=>String(value || '').toLowerCase().includes(q)))
})
const meta = computed(() => {
  if (loading.value) return '正在读取行程'
  if (error.value) return ''
  return query.value.trim() ? '找到 '+visible.value.length+' 个行程' : '共 '+trips.value.length+' 个行程'
})
function dismiss(event) {
  const menu=event.currentTarget
  if (event.type==='focusout' && menu.contains(event.relatedTarget)) return
  menu.open=false
  if (event.type==='keydown') menu.querySelector('summary').focus()
}
function picture(t) {
  const city=shortCity(t.plan?.destination)
  return highlights.find(p=>p.city===city || p.name===city)
}
function dates(t) {
  const {departDate,returnDate}=t.plan || {}
  if (!departDate) return t.updatedAt ? '更新于 '+t.updatedAt.slice(0,10) : ''
  return [departDate,returnDate!==departDate && returnDate].filter(Boolean).join(' — ')
}
function resume() {
  plannerUi.board=plannerUi.draft?'draft':'popular'
  navigate('plan')
}
watch(()=>[plannerUi.activeView,selectedTrip.value], ([view,id])=>{if(view === 'trips' && !id) refresh();},{immediate:true});
</script>
<template>
<section class="view" id="viewTrips" :hidden="plannerUi.activeView !== 'trips'" aria-label="我的行程">
  <div v-if="!selectedTrip" class="trips-head"><h1>我的行程</h1><span class="sub">{{ meta }}</span>
    <button v-if="trips.length" class="new-plan" @click="resume">{{plannerUi.draft?'继续当前计划':'发现灵感'}} ↗</button></div>
  <TripWorkstation v-if="selectedTrip" :id="selectedTrip" />
  <div v-show="!selectedTrip">
    <p v-if="message" role="status">{{ message }}</p>
    <div class="journal-tools">
      <label><svg class="ico"><use href="#i-search"/></svg>
        <input v-model="query" type="search" aria-label="搜索行程" placeholder="搜索行程、目的地或日期">
      </label>
      <button :disabled="loading" @click="refresh">刷新</button>
    </div>
    <div v-if="loading" class="journal-grid" role="status" aria-label="读取行程"><i v-for="n in 3" :key="n"/></div>
    <div v-else-if="error" role="alert" class="trip-empty">{{error}} <button @click="refresh">重试</button></div>
    <div v-else-if="!visible.length" class="no-trips">
      <svg class="ico"><use href="#i-route"/></svg>
      <h2>{{ trips.length?'没有匹配的行程':'下一段旅程，去哪儿？' }}</h2>
      <button v-if="trips.length" @click="query=''">清空搜索</button>
      <button v-else @click="resume">{{plannerUi.draft?'查看当前计划':'去探索目的地'}} →</button>
    </div>
    <div v-else class="journal-grid">
      <article v-for="t in visible" :key="t.id">
        <button class="trip-cover" @click="openTrip(t.id)">
          <img v-if="picture(t)" :src="picture(t).image" alt="" loading="lazy" :style="{objectPosition:picture(t).position}">
          <span>{{t.plan?.destination}}<template v-if="t.dailySchedules?.length"> · {{t.dailySchedules.length}} 天</template></span>
          <strong>{{t.title || '未命名行程'}}</strong>
          <small>{{dates(t)}}</small>
        </button>
        <div class="journal-actions">
          <button @click="openTrip(t.id)">管理行程 ↗</button>
          <button @click="tickets(t)">购票</button>
          <details name="trip-options" @keydown.esc.stop="dismiss" @focusout="dismiss">
            <summary>更多</summary>
            <div>
              <button @click="exportText(t.id)">导出行程单</button>
              <button @click="downloadPdf(t.id,t.title)">打印 / 保存 PDF</button>
              <button class="danger" @click="remove(t)">删除行程</button>
            </div>
          </details>
        </div>
      </article>
    </div>
    <details class="photo-notes" v-if="!loading && !error && visible.some(picture)">
      <summary>封面摄影与许可</summary>
      <p v-for="p in new Set(visible.map(picture).filter(Boolean))" :key="p.file">
        <a :href="'https://commons.wikimedia.org/wiki/File:'+p.file" target="_blank" rel="noopener">{{p.city}} · {{p.name}} © {{p.author}}</a> ·
        <a :href="'https://creativecommons.org/licenses/'+p.license+'/'" target="_blank" rel="noopener">CC {{p.license}} · 裁切</a>
      </p>
    </details>
  </div>
</section>
</template>
<style scoped>
.new-plan{margin-left:auto;font-size:14px;min-height:38px;color:var(--forest)}
.journal-tools,.journal-tools label,.journal-actions{display:flex;align-items:center;gap:14px;color:var(--sub);font-size:13px}
.journal-tools{margin-bottom:18px}
.journal-tools label{flex:1;gap:9px;background:var(--sheet);border:1px solid var(--line);height:42px;padding:0 14px;border-radius:9px;min-width:0}
.journal-tools label:focus-within{border-color:var(--forest);box-shadow:0 0 0 3px var(--tint)}
.journal-tools input{background:none;border:none;outline:none;width:100%;min-width:0;color:var(--ink);font-size:14px}
.journal-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,310px),1fr));gap:24px 18px}
.journal-grid article{min-width:0}
.journal-grid i,.trip-cover{width:100%;height:clamp(184px,24cqw,248px);border-radius:12px}
.journal-grid i{background:var(--tint)}
.journal-grid .trip-cover{position:relative;isolation:isolate;overflow:hidden;display:flex;flex-direction:column;align-items:flex-start;justify-content:flex-end;gap:6px;background:linear-gradient(125deg,#163952,#698ca6);padding:20px;color:white;text-align:left}
.trip-cover img,.trip-cover:after{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;z-index:-2}
.trip-cover:after{content:"";background:linear-gradient(0deg,#071527ec,transparent 85%);z-index:-1}
.trip-cover span,.trip-cover small{font:400 12px/1.6 system-ui;letter-spacing:.09em}
.trip-cover strong{font:600 clamp(22px,3cqw,30px)/1.3 var(--serif);display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2;overflow:hidden;overflow-wrap:anywhere}
.journal-actions{padding:5px 2px 0;gap:20px}
.journal-actions button,.journal-actions summary,.journal-tools button{min-height:36px;display:flex;align-items:center;cursor:pointer}
.journal-actions>button:first-child{margin-right:auto;color:var(--forest);font-weight:600}
.journal-actions details{position:relative}
.journal-actions summary{list-style:none}
.journal-actions summary::-webkit-details-marker{display:none}
.journal-actions details>div{position:absolute;bottom:100%;right:0;background:var(--sheet);border-radius:10px;box-shadow:0 6px 24px #06152630;border:1px solid var(--line);padding:6px;z-index:2;width:152px}
.journal-actions details button{padding:0 10px;width:100%;border-radius:6px}
.journal-actions details button:hover{background:var(--tint)}
.journal-actions .danger{color:var(--rust)}
.photo-notes{margin-top:26px;font-size:12px;color:var(--sub);line-height:2}
.photo-notes summary{cursor:pointer;width:fit-content}
.no-trips{text-align:center;padding:12vh 0;color:var(--forest)}
.no-trips svg{font-size:36px}
.no-trips h2{margin:16px 0;font:600 23px/1.5 var(--serif);color:var(--ink)}
@media(prefers-reduced-motion:no-preference){
 .journal-grid article,.journal-actions details[open]>div{animation:journal-in .36s var(--ease) backwards}
 .journal-grid article:nth-child(2){animation-delay:55ms}
 .journal-grid article:nth-child(3){animation-delay:110ms}
 .trip-cover img{transition:transform .6s var(--ease)}
 .trip-cover:hover img{transform:scale(1.045)}
 .journal-grid i{animation:journal-in .85s infinite alternate}
 @keyframes journal-in{from{opacity:.2;transform:translateY(7px)}}
}
</style>
