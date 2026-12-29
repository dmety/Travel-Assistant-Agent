<script setup>

import { computed,ref } from 'vue'
import { useLocalAlbums } from '../useLocalAlbums.js'
import { shortCity } from '../discovery.js'
import { weatherTemperatures } from '../assistantWeather.js'
import { ticketLabel } from '../ticketLabel.js';
import { send, editPlan } from '../actions.js';
function reviewUrl(url) {
  try { const u=new URL(url); return u.protocol === 'https:' && ['www.amap.com','ditu.amap.com','uri.amap.com','map.baidu.com','api.map.baidu.com'].includes(u.hostname) ? u.href : ''; } catch { return ''; }
}
function safe(url) { return /^https?:\/\//i.test(url || ''); }
const props=defineProps({card:Object, draft:Object})
defineEmits(['visit'])
const more=ref(false)
const rows=computed(()=>props.card.type==='places' ? (props.card.data || []) : [])
const ranked = computed(() => {
  const ratings = rows.value.filter(p => p.rating != null).map(p => Number(p.rating))
  return ratings.length > 1 && ratings.every((value,i) =>
    Number.isFinite(value) && (!i || value <= ratings[i - 1]))
})
const visible=computed(()=>more.value ? rows.value : rows.value.slice(0,3))
const { count }=useLocalAlbums(()=>visible.value.filter(p=>p.city && p.name))
function checks(plan) {
  const unique = new Map();
  for (const c of plan.checks || []) {
    const missingDate = !plan.departDate && c.severity !== 'HIGH' && c.message?.includes('未提供游览日期，未套用当前日期');
    const item = missingDate ? {...c, message:'尚未按实际游览日核对各景点开放时间', suggestion:'补充日期后再核对闭馆日和预约'} : c;
    unique.set(JSON.stringify([item.severity,item.message,item.suggestion]),item);
  }
  return [...unique.values()];
}
function intro(text) {
  if (!text) return '';
  const first=text.split('。')[0];
  return first.length>85 ? first.slice(0,82)+'…' : first;
}
function activity(item) {
  if (/江滩$/.test(item.name)) return '沿江散步，按可用时间选一小段，不必走完全程。';
  if (/步行街$/.test(item.name)) return '沿街慢逛，留一段自由用餐的时间。';
  if (/博物馆|博物院/.test(item.name)) return '先查闭馆日和预约名额，再挑感兴趣的展厅。';
  if (/东湖生态旅游风景区/.test(item.name)) return '选一处湖岸散步，避免往返多个片区。';
  return '';
}
</script>
<template>
<div v-if="card.type === 'alternatives'" class="qa"><span class="lbl">选择目的地继续</span>
  <button v-for="(a,i) in card.data || []" :key="i" class="chip" @click="send('去' + (a.city || a.name || a.label || a) + '，' + card.base)">{{ a.city || a.name || a.label || a }}</button></div>
<button v-else-if="card.type === 'intake'" class="chip" @click="editPlan()">调整行程</button>
<div v-else-if="card.type === 'weather'" class="wx weather"><div class="wx-h">{{ card.data?.city }} · 逐日预报 · 来源高德</div>
  <div v-for="d in card.data?.days || []" :key="d.date" class="wx-row"><time class="d" :datetime="d.date">{{ String(d.date || '').replace(/^\d{4}-/,'') }}</time><div>{{ [d.dayWeather,d.nightWeather].filter(Boolean).join(' / ') }}</div><div class="t">{{ weatherTemperatures(d) }}</div></div>
  <div class="wx-tip">天气为预报，出行当天请再核实。</div></div>
<div v-else-if="card.type === 'route'" class="wx route"><div class="wx-h">{{ card.data?.origin }} → {{ card.data?.destination }} · {{ card.data?.modeLabel }}</div>
  <b>{{ card.data?.distanceText }} · {{ card.data?.durationText }}</b><details><summary>路线详情</summary>
    <p v-for="(s,i) in card.data?.steps || []" :key="i">{{ s.instruction }} · {{ s.road }}</p></details><div class="wx-tip">距离与耗时为查询时估算。</div></div>
<div v-else-if="card.type === 'places'" class="wx places">
  <div class="wx-h">景点推荐 · {{rows.length}} 处</div>
  <div v-for="(p,i) in visible" :key="i" class="spot-row">
    <div class="spot-name">
      <button v-if="count(p)" @click="$emit('visit',{...p,city:shortCity(p.city)})">{{p.name}} <small>{{count(p)}} 处看点 ↗</small></button>
      <b v-else>{{p.name}}</b>
    </div>
    <div class="brief">{{[p.level,p.rating!=null?'★ '+p.rating:'',ticketLabel(p,'')].filter(Boolean).join(' · ')}}</div>
    <a v-for="c in (p.channels || []).filter(c=>safe(c.url))" :key="c.url" :href="c.url" target="_blank" rel="noopener noreferrer">{{c.name || '官方购票入口'}} ↗</a>
    <details class="review-panel" v-if="p.rating != null || p.reviewSource || p.commentCount != null || reviewUrl(p.reviewUrl)">
      <summary class="review-toggle">评价来源</summary>
      <p v-if="ranked">按评分排序，好评高的在前。</p>
      <p>{{ p.reviewSource || '地图平台' }}<template v-if="p.commentCount != null"> · {{p.commentCount}} 条评价</template></p>
      <p>评论正文由地图平台提供。</p>
      <a v-if="reviewUrl(p.reviewUrl)" :href="reviewUrl(p.reviewUrl)" target="_blank" rel="noopener noreferrer">查看地图评价 ↗</a>
    </details>
  </div>
  <small v-if="visible.some(p => !ticketLabel(p,''))" class="brief">未标价的景点票价未核验</small>
  <button v-if="rows.length>3" class="more" :aria-expanded="more" @click="more=!more">{{more?'收起景点':'再看 '+(rows.length-3)+' 处'}}</button>
</div>
<div v-else-if="card.type === 'vote'" class="vote"><div class="vote-h">评委投票</div><div class="vote-win">{{ card.data?.winner ? '胜出：' + card.data.winner : '本轮没有推荐' }}</div>
  <details><summary>查看候选评分</summary><p v-for="(r,i) in card.data?.ranking || []" :key="i">{{ r.planId }} · {{ r.score }} · {{ r.voterCount }} 票</p>
    <pre v-if="card.data?.draft">{{ JSON.stringify(card.data.draft,null,2) }}</pre></details></div>
<div v-else-if="card.type === 'envelope' && card.intent === 'TICKET_ADVICE'" class="wx"><div class="wx-h">官方购票入口</div>
  <p>{{ card.data?.ticketGuidance?.method }}</p><p v-for="(c,i) in card.data?.ticketGuidance?.channels || []" :key="i">
    <a v-if="safe(c.url)" :href="c.url" target="_blank" rel="noopener noreferrer">{{ c.name }}</a> · {{ c.note }}</p>
  <div class="wx-tip">{{ card.data?.ticketGuidance?.note || '余票未核验，请在官方渠道确认。' }}</div></div>
<div v-else-if="card.type === 'envelope' && card.intent === 'FOOD_RECOMMEND'" class="wx food"><div class="wx-h">美食推荐</div>
  <div v-for="(f,i) in (card.data?.result?.facts || []).filter(x=>x.value?.category==='FOOD')" :key="i" class="wx-row">
    <b>{{ f.value.name || (f.value.names || []).join('、') }}</b>
      <span v-if="f.value.pricePerPersonCny != null"> · 人均 ¥{{ f.value.pricePerPersonCny }}</span>
      <span v-if="f.value.distanceMeters != null"> · {{ f.value.distanceMeters }} 米</span></div>
  <details v-if="card.data?.result?.notices?.length"><summary>数据说明</summary><p v-for="(n,i) in card.data?.result?.notices || []" :key="i">{{ n }}</p></details></div>
<div v-else-if="card.type === 'envelope'" class="plan">
  <div v-for="f in (draft ? [{value:draft}] : (card.data?.result?.facts || []).filter(x=>x.value?.category === 'PLAN_DRAFT'))" :key="f.value.category">
    <div class="plan-head">
      <span class="plan-title">{{ f.value.origin ? f.value.origin+' → ' : '' }}{{ f.value.destination }} · 逐日草案</span>
      <span class="plan-tag">{{ f.value.travelers ? f.value.travelers+' 人 · ' : '' }}{{ f.value.effectiveDays || f.value.dailySchedules?.length || 0 }} 天</span>
    </div>
    <div v-if="!f.value.departDate" class="plan-foot">日期待定 · 以下为建议顺序，开放与交通时间尚未核实</div>
    <div v-for="d in f.value.dailySchedules || []" :key="d.dayIndex" class="day"><span class="day-no">D{{ d.dayIndex }}</span>
      <div class="day-txt"><span v-if="d.date">{{ d.date }}</span>
        <span v-if="d.dayIndex===1 && f.value.origin">{{ f.value.origin }} → {{ f.value.destination }} · 抵达后按剩余时间游览</span>
        <b v-if="!d.items?.length">景点待安排</b>
        <div v-for="(i,j) in d.items || []" :key="j" class="route-stop">
          <b>{{ j ? '接着去 · ' : '' }}{{ i.name }}</b>
          <span v-if="activity(i)">{{ activity(i) }}</span>
          <span v-else-if="i.description">{{ intro(i.description) }}</span>
          <span v-else-if="i.address">{{ i.address }}</span>
          <small>{{ ticketLabel(i) }}<template v-if="i.openTime && !/未知|未核验/.test(i.openTime)"> · {{i.openTime}}</template></small>
          <details v-if="i.source || i.note"><summary>详情</summary>{{i.note}}<small v-if="i.source"> 来源 {{i.source}}</small></details>
        </div>
        <span v-if="d.dayIndex===f.value.effectiveDays && f.value.origin">返回{{ f.value.origin }} · 根据返程时间决定停留时长</span>
      </div></div>
    <div v-for="(c,i) in checks(f.value)" :key="i" :class="['warn',c.severity === 'HIGH' ? 'high' : 'med']">{{ c.message }} · {{ c.suggestion }}</div>
    <details v-if="f.value.guideText || f.value.advice"><summary>交通、餐饮、费用与来源详情</summary><pre>{{ f.value.guideText || f.value.advice }}</pre></details>
  </div>
</div>
</template>
<style scoped>
.wx,.vote,.plan{margin-top:10px;border-radius:14px;font-size:13px}
.wx-h,.vote-h{color:var(--forest);font-weight:600;border-bottom:none}
.weather .wx-row{grid-template-columns:auto minmax(0,1fr) auto;font-size:13px}
.weather time{white-space:nowrap}
.food .wx-row{display:block}
.wx>p,.route>b,.wx>details,.vote>details{display:block;margin:8px 12px}
.wx-tip{background:transparent;color:var(--sub)}
.wx a,.wx .review-panel a,.places .wx-row .rate{color:var(--forest)}
.wx a:hover{text-decoration:underline}
.wx summary,.vote summary,.plan summary{color:var(--forest);cursor:pointer;font-size:12px}
.spot-row,.more{padding:10px 12px;border-top:1px solid var(--line)}
.spot-name button{width:100%;display:flex;align-items:center;justify-content:space-between;gap:8px;font-weight:600;text-align:left}
.spot-name small,.brief,.spot-row details{font-size:12px;color:var(--sub);font-weight:400}
.spot-name small,.more{color:var(--forest);white-space:nowrap}
.spot-row summary{width:fit-content}
.more{width:100%;text-align:center}
@media(prefers-reduced-motion:no-preference){.spot-row:nth-child(n+5){animation:desk-enter .3s var(--ease)}}
</style>
