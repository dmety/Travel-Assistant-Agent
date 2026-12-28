<script setup>
import { plannerUi, navigate } from "../../../stores/planner.js";
import { ref, computed, watch } from 'vue';
import { request } from '../../../services/http.js';
const catalog = ref([]), trips = ref([]), selected = ref(''), scope = ref(null);
const loading = ref(false), error = ref(''), notice = ref(''), advice = ref(null), cfg = ref(null), result = ref(null);
const detail = ref(null), recordDialog = ref(null), recordKey = ref(''), saving = ref(false), asking = ref(false);
const form = ref({product:'',session:'',travelers:1,paidTotal:''});
const activities = computed(() => {
  const out = [];
  for (const t of trips.value) {
    if (scope.value && t.id !== scope.value.id) continue;
    for (const d of t.dailySchedules || []) for (const a of d.activities || []) {
      if (/^(早餐|午餐|晚餐|就餐|用餐)/.test((a.title || '').trim())) continue;
      const parts = [...new Set([a.title,a.location].filter(Boolean).map(x => String(x).trim()))];
      const text = parts.join(' ').trim();
      for (const s of catalog.value) if (text.includes(s.name) || (text.length >= 3 && s.name.includes(text))) {
        out.push({key:[t.id,a.id,s.id].join(':'),site:s,trip:t.title,tripId:t.id,activityId:a.id,version:t.version,title:a.title, date:d.date});
      }
    }
  }
  return out;
});
const sites = computed(() => [...new Map(activities.value.map(a => [a.site.id,a])).values()]);
const entry = computed(() => sites.value.find(a => a.site.id === selected.value));
const site = computed(() => entry.value?.site);
const candidates = computed(() => activities.value.filter(a => a.site.id === selected.value && a.tripId && a.activityId && a.date && Number.isFinite(Number(a.version))));
const record = computed(() => candidates.value.find(a => a.key === recordKey.value));
const prices = computed(() => Object.entries(site.value?.fields?.price?.value || {}));
const channels = computed(() => advice.value?.channels || []);
const officialUrl = computed(() => isHttp(channels.value[0]?.officialUrl || '') ? channels.value[0].officialUrl : '');
const spots = computed(() => {
  const values = [];
  for (const t of trips.value) {
    if (scope.value && t.id !== scope.value.id) continue;
    for (const d of t.dailySchedules || []) for (const a of d.activities || []) {
      const text = [...new Set([a.title,a.location].filter(Boolean))].join(' ').trim();
      if (text && !/→|^(早餐|午餐|晚餐|就餐|用餐|休息|机动|缓冲|交通|前往|返程|抵达|到达|出发|入住|退房)/.test(text) && !/(火车站|汽车站|客运站|机场)$/.test(text) && !values.includes(text)) values.push(text);
    }
  }
  return values.slice(0,8);
});
let revision = 0;
async function refresh() {
  const n = ++revision; loading.value = true; error.value = ''; notice.value = '';
  try {
    const [c,t,config] = await Promise.all([request('/api/tickets/catalog'),request('/api/itineraries?archived=false'),request('/api/tickets/channels').catch(() => null)]);
    if (n !== revision) return;
    catalog.value = Array.isArray(c) ? c : []; trips.value = Array.isArray(t) ? t : []; cfg.value = config;
    selected.value = sites.value.some(a => a.site.id === selected.value) ? selected.value : sites.value[0]?.site.id || '';
  } catch (e) { if (n === revision) { trips.value = []; selected.value = ''; error.value = e.message; } }
  finally { if (n === revision) loading.value = false; }
}
async function loadAdvice() {
  const id = selected.value;
  advice.value = null; result.value = null;
  if (!id) return;
  try { const r = await request('/api/tickets?attractionId=' + encodeURIComponent(id)); if (selected.value === id) advice.value = r; }
  catch (e) { if (selected.value === id) notice.value = e.message; }
}
watch(selected, loadAdvice);
function refreshFromLegacy() { scope.value=plannerUi.ticketScope; return refresh(); }
watch(()=>[plannerUi.activeView,plannerUi.ticketScope], ([view])=>{if(view === 'ticket') refreshFromLegacy();}, {immediate:true});
function go(view) {
  if (view==='plan') plannerUi.board=plannerUi.draft?'draft':'popular'
  navigate(view)
}
async function ask() {
  if (!site.value || asking.value) return;
  asking.value = true; notice.value = '';
  try {
    result.value = await request('/api/agent/tickets/advice',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({message:'',needs:{attraction:site.value.name,date:null,product:null,visitors:null,startTime:null,endTime:null},itineraryId:null,activityId:null})});
    notice.value = '建议已生成，余票请在官方渠道核对。';
  } catch(e) { notice.value = e.message; } finally { asking.value = false; }
}
function openRecord() {
  recordKey.value = candidates.value[0]?.key || '';
  form.value = {product:'',session:'',travelers:1,paidTotal:''};
  notice.value = ''; recordDialog.value?.showModal();
}
async function save() {
  const a = record.value, f = form.value;
  if (!a || !f.product.trim() || !Number.isInteger(Number(f.travelers)) || Number(f.travelers)<1 || Number(f.travelers)>100 || (f.paidTotal !== '' && (!Number.isFinite(Number(f.paidTotal)) || Number(f.paidTotal)<0))) { notice.value = '请检查购买产品、人数和金额。'; return; }
  saving.value = true;
  try {
    const path = '/api/itineraries/' + encodeURIComponent(a.tripId) + '/activities/' + encodeURIComponent(a.activityId) + '/ticket-record?version=' + encodeURIComponent(a.version);
    await request(path,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({attractionId:a.site.id,product:f.product.trim(),visitDate:a.date,session:f.session.trim() || null,travelers:Number(f.travelers),paidTotal:f.paidTotal === '' ? null : Number(f.paidTotal)})});
    recordDialog.value.close(); await refresh(); notice.value = '已登记用户自报购票结果，未经平台核验。';
  } catch(e) { notice.value = e.message; } finally { saving.value = false; }
}
async function copyLink() {
  try { await navigator.clipboard.writeText(officialUrl.value); notice.value = '已复制官方入口。'; }
  catch(e) { notice.value = '复制失败，请手动打开官方入口。'; }
}
function isHttp(value) { return /^https?:/i.test(value || '') && String(value).slice(0,8).includes('//'); }
function priceText(value) { return value == null ? '未知' : typeof value === 'number' ? (value === 0 ? '免费' : '¥' + value) : String(value); }
</script>
<template>
<div class="view" id="viewTicket" :hidden="plannerUi.activeView !== 'ticket'">
  <div class="trips-head"><h1>票务查询</h1><span class="sub">查看行程中的景点门票与预约信息</span></div>
  <div class="tk">
    <div v-if="loading || error || !site" class="trip-empty" aria-live="polite">
      <svg class="ico tool-symbol" aria-hidden="true"><use href="#i-ticket"/></svg>
      <b>{{ loading ? '正在读取行程' : error ? '行程读取失败' : spots.length ? '票价尚未核验' : '还没有行程景点' }}</b>
      <p>{{ error || (loading ? '正在获取行程与票务数据…' : spots.length ? '购票前请查看景区公告。' : '保存行程后，在这里查看景点门票与预约信息。') }}</p>
      <div v-if="!loading && !error" class="tk-spot-links">
        <div v-for="s in spots" :key="s" class="tk-spot-row"><span>{{ s }}</span>
          <a class="btn btn-outline btn-sm" :href="'https://www.baidu.com/s?wd=' + encodeURIComponent(s + ' 门票 购票')" target="_blank" rel="noopener noreferrer">找购票入口</a>
          <a class="btn btn-outline btn-sm" :href="'https://uri.amap.com/search?keyword=' + encodeURIComponent(s) + '&callnative=0'" target="_blank" rel="noopener noreferrer">查位置</a>
        </div>
      </div>
      <button v-if="error" class="btn btn-outline" @click="refreshFromLegacy">重新加载</button>
      <button v-if="!loading" class="desk-red" @click="go('plan')">{{plannerUi.draft?'查看当前计划':'去规划行程'}} ↗</button>
    </div>
    <template v-else>
      <div class="tk-head"><div><h2>{{ site.name }} · 购票辅助</h2><div class="sub">来自行程：{{ entry.trip }} · {{ advice?.city }} {{ advice?.queriedAt }}</div></div>
        <span class="sp"></span><span :class="['st',channels.length ? 'st-verified' : 'st-unknown']">{{ channels.length ? '有官方入口' : '未核验' }}</span>
        <select v-model="selected" aria-label="行程中的景点"><option v-for="s in sites" :key="s.site.id" :value="s.site.id">{{ s.site.name }} · {{ s.trip }}</option></select>
        <button class="btn btn-outline btn-sm" :disabled="!candidates.length" @click="openRecord">登记已购票</button>
        <button class="btn btn-outline btn-sm" @click="go('trips')">返回行程</button>
      </div>
      <div class="price-grid"><div v-for="[k,v] in prices" :key="k" class="price"><div class="lab">{{ site.fields?.priceLabels?.value?.[k] || k }}</div><div class="val">{{ priceText(v) }}</div>
        <div class="note">{{ site.fields?.price?.verifiedAt || '核验日期未记录' }}</div></div>
        <p v-if="!prices.length" class="tk-empty">后端未返回经核验的票价字段。</p></div>
      <div class="tk-cols"><div class="tk-card"><div class="ch">官方入口白名单</div><div class="cb">
        <div v-for="c in channels" :key="c.officialUrl" class="chan"><div>
          <a v-if="isHttp(c.officialUrl || '')" :href="c.officialUrl" target="_blank" rel="noopener noreferrer">{{ c.channelName || c.attractionName || '官方入口' }}</a>
          <div class="meta">{{ [c.city,c.verifiedAt,c.note,...(c.rules || []),c.source].filter(Boolean).join(' · ') }}</div></div></div>
        <p v-if="!channels.length">{{ advice?.notice || '后端未返回经核验的官方入口。' }}</p>
        <p v-if="cfg?.verificationNote">{{ cfg.verificationNote }}</p>
      </div></div><div class="tk-card"><div class="ch">附近售票站点</div><div class="cb">后端暂无售票站点数据源。</div></div></div>
      <div class="tk-card mt"><div class="ch">AI 购票建议 <span class="sp"></span>
        <button class="btn btn-outline btn-sm" :disabled="asking" @click="ask">查看购票建议</button>
        <button class="btn btn-outline btn-sm" @click="detail?.showModal()">购票详情</button></div>
        <div class="cb advice"><div>旅行助手 · 购票建议</div>
          <template v-if="result"><div v-if="result.questions?.length">还需确认：{{ result.questions.join('；') }}</div>
            <div>门票估算：{{ result.estimatedTotal == null ? '未知／资料不全' : result.estimatedTotal + ' 元' }}</div>
            <div v-for="(m,i) in result.matches || []" :key="i">{{ m.visitor }} · {{ m.ticket }} · {{ m.price == null ? '未知' : m.price + ' 元' }}</div>
            <div v-for="(m,i) in result.notices || []" :key="i">{{ m }}</div></template>
          <template v-else><div>{{ advice?.notice || '后端未返回购票建议说明。' }}</div><div>{{ advice?.source }}</div></template>
        </div></div>
    </template>
    <p v-if="notice" class="tk-empty" role="status">{{ notice }}</p>
  </div>
  <dialog ref="detail" aria-label="购票详情"><div class="tk-detail-h"><b>购票详情</b><button @click="detail.close()">关闭</button></div>
    <p v-for="[k,v] in prices" :key="k">{{ site?.fields?.priceLabels?.value?.[k] || k }} · {{ priceText(v) }}</p>
    <div v-for="c in channels" :key="c.officialUrl"><a v-if="isHttp(c.officialUrl || '')" :href="c.officialUrl" target="_blank" rel="noopener noreferrer">{{ c.channelName || '官方入口' }}</a></div>
    <p>{{ advice?.notice }}</p><button class="btn btn-primary" :disabled="!officialUrl" @click="copyLink">复制官方购票链接</button>
  </dialog>
  <dialog ref="recordDialog" aria-label="登记实际购票结果"><form class="tk-record-grid" @submit.prevent="save">
    <b>登记实际购票结果</b><label>关联行程活动<select v-model="recordKey" required><option v-for="a in candidates" :key="a.key" :value="a.key">{{ a.trip }} · {{ a.title }} · {{ a.date }}</option></select></label>
    <label>实际购买产品<input v-model="form.product" maxlength="100" required></label>
    <label>游玩日期<input :value="record?.date" type="date" readonly></label>
    <label>场次（可选）<input v-model="form.session" maxlength="100"></label>
    <label>人数<input v-model.number="form.travelers" type="number" min="1" max="100" required></label>
    <label>实付总额（元，可留空）<input v-model="form.paidTotal" type="number" min="0" step="0.01"></label>
    <p>此记录为用户自报，不代表平台核验。</p><p v-if="notice" role="status">{{ notice }}</p>
    <button class="btn btn-primary" :disabled="saving">确认登记</button><button type="button" @click="recordDialog.close()">关闭</button>
  </form></dialog>
</div>
</template>

