<script setup>
import { ref } from 'vue';
import { send, supplement } from '../actions.js';
function reviewUrl(url) {
  try { const u=new URL(url); return u.protocol === 'https:' && ['www.amap.com','ditu.amap.com','uri.amap.com','map.baidu.com','api.map.baidu.com'].includes(u.hostname) ? u.href : ''; } catch { return ''; }
}
function safe(url) { return /^https?:\/\//i.test(url || ''); }
const props=defineProps({card:Object});
const expanded=ref(false), picks=ref({days:'',travelers:'',budget:'',departDate:'',returnDate:''});
const labels={days:'天数',travelers:'人数',budget:'预算',departDate:'出发日期',returnDate:'返回日期'};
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
function submit() {
  const extra=Object.fromEntries(Object.entries(picks.value).filter(([,v])=>v !== '').map(([k,v])=>[k,['days','travelers','budget'].includes(k) ? Number(v) : v]));
  if (extra.departDate && extra.returnDate && extra.returnDate<extra.departDate) return;
  supplement(extra); expanded.value=false;
}
</script>
<template>
<div v-if="card.type === 'alternatives'" class="qa"><span class="lbl">选择目的地继续</span>
  <button v-for="(a,i) in card.data || []" :key="i" class="chip" @click="send('去' + (a.city || a.name || a.label || a) + '，' + card.base)">{{ a.city || a.name || a.label || a }}</button></div>
<div v-else-if="card.type === 'intake'" class="opts"><b>补充规划信息</b><button class="fold-btn" @click="expanded=!expanded">{{ expanded ? '收起' : '填写信息' }}</button>
  <form v-if="expanded" class="opts-body" @submit.prevent="submit"><label v-for="[k,l] in Object.entries(labels)" :key="k">{{ l }}
    <input v-model="picks[k]" :type="k.endsWith('Date') ? 'date' : 'number'" :min="k === 'returnDate' ? picks.departDate : k.endsWith('Date') ? undefined : 1"></label>
    <button class="opt-go">按这些重排</button></form></div>
<div v-else-if="card.type === 'weather'" class="wx"><div class="wx-h">{{ card.data?.city }} · 逐日预报 · 来源高德</div>
  <div v-for="d in card.data?.days || []" :key="d.date" class="wx-row"><div class="d">{{ d.date }}</div><div>{{ d.dayWeather }} / {{ d.nightWeather }}</div><div class="t">{{ d.nightTemp }}~{{ d.dayTemp }}℃</div></div>
  <div class="wx-tip">天气为预报，出行当天请再核实。</div></div>
<div v-else-if="card.type === 'route'" class="wx route"><div class="wx-h">{{ card.data?.origin }} → {{ card.data?.destination }} · {{ card.data?.modeLabel }}</div>
  <b>{{ card.data?.distanceText }} · {{ card.data?.durationText }}</b><details><summary>路线详情</summary>
    <p v-for="(s,i) in card.data?.steps || []" :key="i">{{ s.instruction }} · {{ s.road }}</p></details><div class="wx-tip">距离与耗时为查询时估算。</div></div>
<div v-else-if="card.type === 'places'" class="wx places"><div class="wx-h">景点 · 好评高的在前</div>
  <div v-for="(p,i) in card.data || []" :key="i" class="wx-row"><b>{{ p.name }}</b> · {{ p.level }} · {{ p.rating == null ? '评分未知' : '★ ' + p.rating }}
    <div>{{ p.ticket || '票价未核验' }}</div><a v-for="c in (p.channels || []).filter(c=>safe(c.url))" :key="c.url" :href="c.url" target="_blank" rel="noopener noreferrer">{{ c.name || '官方购票入口' }}</a><details class="review-panel"><summary class="review-toggle">评价来源</summary><p>评论正文由地图平台提供，本系统不会生成评论。{{ p.reviewSource || '地图平台' }} · {{ p.commentCount ?? '未知' }} 条评价</p>
      <a v-if="reviewUrl(p.reviewUrl)" :href="reviewUrl(p.reviewUrl)" target="_blank" rel="noopener noreferrer">查看地图评价</a></details></div></div>
<div v-else-if="card.type === 'vote'" class="vote"><div class="vote-h">评委投票</div><div class="vote-win">{{ card.data?.winner ? '胜出：' + card.data.winner : '本轮没有推荐' }}</div>
  <details><summary>查看候选评分</summary><p v-for="(r,i) in card.data?.ranking || []" :key="i">{{ r.planId }} · {{ r.score }} · {{ r.voterCount }} 票</p>
    <pre v-if="card.data?.draft">{{ JSON.stringify(card.data.draft,null,2) }}</pre></details></div>
<div v-else-if="card.type === 'envelope' && card.intent === 'TICKET_ADVICE'" class="wx"><div class="wx-h">官方购票入口</div>
  <p>{{ card.data?.ticketGuidance?.method }}</p><p v-for="(c,i) in card.data?.ticketGuidance?.channels || []" :key="i">
    <a v-if="safe(c.url)" :href="c.url" target="_blank" rel="noopener noreferrer">{{ c.name }}</a> · {{ c.note }}</p>
  <div class="wx-tip">{{ card.data?.ticketGuidance?.note || '余票未核验，请在官方渠道确认。' }}</div></div>
<div v-else-if="card.type === 'envelope' && card.intent === 'FOOD_RECOMMEND'" class="wx"><div class="wx-h">美食推荐</div>
  <div v-for="(f,i) in card.data?.result?.facts || []" :key="i" class="wx-row">
    <template v-if="f.value?.category === 'FOOD'"><b>{{ f.value.name || (f.value.names || []).join('、') }}</b>
      <span v-if="f.value.pricePerPersonCny != null"> · 人均 ¥{{ f.value.pricePerPersonCny }}</span>
      <span v-if="f.value.distanceMeters != null"> · {{ f.value.distanceMeters }} 米</span></template></div>
  <details><summary>数据说明</summary><p v-for="(n,i) in card.data?.result?.notices || []" :key="i">{{ n }}</p></details></div>
<div v-else-if="card.type === 'envelope'" class="plan">
  <div v-for="f in (card.data?.result?.facts || []).filter(x=>x.value?.category === 'PLAN_DRAFT')" :key="f.value.category">
    <div class="plan-head">
      <span class="plan-title">{{ f.value.origin ? f.value.origin+' → ' : '' }}{{ f.value.destination }} · 逐日草案</span>
      <span class="plan-tag">{{ f.value.travelers ? f.value.travelers+' 人 · ' : '' }}{{ f.value.effectiveDays || f.value.dailySchedules?.length || 0 }} 天</span>
    </div>
    <div v-if="!f.value.departDate" class="plan-foot">日期待定 · 以下为建议顺序，开放与交通时间尚未核实</div>
    <div v-for="d in f.value.dailySchedules || []" :key="d.dayIndex" class="day">
      <span class="day-no">D{{ d.dayIndex }}</span>
      <div class="day-txt">
        <span v-if="d.date">{{ d.date }}</span>
        <span v-if="d.dayIndex===1 && f.value.origin">{{ f.value.origin }} → {{ f.value.destination }} · 抵达后按剩余时间游览</span>
        <div v-for="(i,j) in d.items || []" :key="i.attractionId || j" class="draft-stop">
          <b>{{ j ? '接着去 · ' : '' }}{{ i.name }}</b>
          <span v-if="activity(i)">{{ activity(i) }}</span>
          <span v-else-if="i.description">{{ intro(i.description) }}</span>
          <span v-else-if="i.address">{{ i.address }}</span>
        </div>
        <span v-if="!d.items?.length">暂无合适候选</span>
        <span v-if="d.dayIndex===f.value.effectiveDays && f.value.origin">返回{{ f.value.origin }} · 根据返程时间决定停留时长</span>
        <details v-if="d.items?.length" class="draft-facts">
          <summary>门票、开放时间与来源</summary>
          <div v-for="i in d.items" :key="i.attractionId || i.name">
            <b v-if="d.items.length>1">{{ i.name }}</b>
            <span v-if="activity(i) && i.description">{{ intro(i.description) }}</span>
            <span>门票 · {{ i.ticket || '待确认' }}</span>
            <span>开放 · {{ i.openTime || '待确认' }}</span>
            <span v-if="i.address">地址 · {{ i.address }}</span>
            <span>景点来源 · {{ i.source || '未标注' }}</span>
          </div>
        </details>
      </div>
    </div>
    <template v-for="c in checks(f.value).filter(c=>c.severity==='HIGH')" :key="c.message">
      <div class="warn high">{{ c.message }} {{ c.suggestion }}</div>
    </template>
    <details v-if="checks(f.value).some(c=>c.severity!=='HIGH')">
      <summary>出发前需核对 · {{ checks(f.value).filter(c=>c.severity!=='HIGH').length }} 项</summary>
      <div v-for="(c,i) in checks(f.value).filter(c=>c.severity!=='HIGH')" :key="i" class="warn med">{{ c.message }} {{ c.suggestion }}</div>
    </details>
    <details v-if="f.value.guideText || f.value.advice"><summary>交通、餐饮、费用与来源详情</summary><pre>{{ f.value.guideText || f.value.advice }}</pre></details>
    <div v-if="f.value.questions?.length" class="qa"><b>完善行程（初稿可暂不填）</b><p v-for="q in f.value.questions" :key="q.field">{{ q.question }} · {{ q.hint }}</p>
      <button class="fold-btn" @click="expanded=!expanded">{{ expanded ? '收起' : '填写信息' }}</button>
      <form v-if="expanded" class="opts-body" @submit.prevent="submit"><label v-for="[k,l] in Object.entries(labels)" :key="k">{{ l }}
        <input v-model="picks[k]" :type="k.endsWith('Date') ? 'date' : 'number'"></label><button class="opt-go">按这些重排</button></form></div>
  </div>
</div>
</template>

<style scoped>
.draft-stop { margin: 5px 0 9px; }
.draft-facts { font-size: var(--fs-xs); color: var(--text-2); }
.draft-facts summary { cursor: pointer; color: var(--primary); }
.draft-facts div { margin-top: 6px; }
</style>
