<script setup>
import { computed, ref } from 'vue'
import { plannerUi as ui } from '../../../stores/planner.js'
import { applyDates } from '../actions.js'

const now=new Date()
const iso=d=>d.toISOString().slice(0,10)
const today=iso(new Date(Date.UTC(now.getFullYear(),now.getMonth(),now.getDate())))
const shift=(day,n)=>iso(new Date(Date.parse(day)+n*86400000))
const length=ui.draft.dailySchedules?.length || 1
const start=ref(ui.draft.departDate || '')
const end=ref(ui.draft.returnDate || '')
const pickingEnd=ref(!!start.value && !end.value)
const error=ref('')
const monthOf=s=>new Date(s.slice(0,7)+'-01T00:00:00Z')
const month=ref(monthOf(start.value || today))
const count=computed(()=>start.value && end.value ? (Date.parse(end.value)-Date.parse(start.value))/86400000+1 : 0)
const cells=computed(()=>{
  const first=month.value
  const n=new Date(Date.UTC(first.getUTCFullYear(),first.getUTCMonth()+1,0)).getUTCDate()
  return Array.from({length:n},(_,i)=>shift(iso(first),i))
})
function move(n) {
  month.value=new Date(Date.UTC(month.value.getUTCFullYear(),month.value.getUTCMonth()+n,1))
}
function pick(s) {
  error.value=''
  if (!pickingEnd.value || !start.value || s<start.value) {
    start.value=s
    end.value=shift(s,length-1)
    pickingEnd.value=true
  } else {
    end.value=s
    pickingEnd.value=false
  }
}
async function confirm() {
  error.value=''
  try { await applyDates(start.value,end.value) }
  catch(e) { error.value=e.message }
}
</script>
<template>
<section class="calendar" aria-label="行程日期">
  <div class="range">
    <button :class="{active:!pickingEnd}" @click="pickingEnd=false">出发日期<b>{{start || '请选择'}}</b></button>
    <button :disabled="!start" :class="{active:pickingEnd}" @click="pickingEnd=true">返回日期<b>{{end || '请选择'}}</b></button>
  </div>
  <header><button aria-label="上个月" @click="move(-1)">‹</button>
    <b aria-live="polite">{{month.getUTCFullYear()}} 年 {{month.getUTCMonth()+1}} 月</b>
    <button aria-label="下个月" @click="move(1)">›</button></header>
  <div class="days">
    <span v-for="w in '一二三四五六日'" :key="w">{{ w }}</span>
    <button v-for="(s,i) in cells" :key="s" :style="i===0?{gridColumnStart:(month.getUTCDay()+6)%7+1}:null"
      :aria-label="s" :aria-pressed="s===start || s===end" :disabled="s<today || ui.busy"
      :class="{between:s>start && s<end,today:s===today}" @click="pick(s)">{{ i+1 }}</button>
  </div>
  <p v-if="error" role="alert">{{error}}</p>
  <p v-else-if="count>30" role="alert">行程最长 30 天，请重新选择返回日期。</p>
  <p v-else>{{ !start ? '选择出发日期，将按现有行程推算返回日期。' : count!==length ? '天数有变化，确认后会重新规划。' : '可点选其他返回日期，确认后更新行程草案。' }}</p>
  <button class="confirm" :disabled="ui.busy || count<1 || count>30" @click="confirm">{{ ui.busy?'正在更新…':count?'确认日期 · 共 '+count+' 天':'确认日期' }}</button>
</section>
</template>
<style scoped>
.calendar{padding:12px 0 20px;--accent:light-dark(#a44331,#f29a85)}
.range,.days{display:grid;grid-template-columns:repeat(2,1fr);gap:8px}
.range button{border:1px solid var(--line);padding:9px;border-radius:8px;text-align:left;font-size:13px}
.range b{display:block;font-size:15px}
.range .active{border-color:var(--accent);color:var(--accent)}
header{display:flex;align-items:center;justify-content:space-between;margin:16px 0 8px}
header button{width:36px;font-size:24px}
.days{grid-template-columns:repeat(7,1fr);gap:4px 0;text-align:center}
.days span,p{font-size:13px;color:var(--text-3)}
.days button{height:39px;border-radius:7px;font-variant-numeric:tabular-nums}
button:disabled{opacity:.42;cursor:default}
.today{color:var(--accent);font-weight:bold}
.days button:not(:disabled):hover,.between{background:color-mix(in srgb,var(--accent) 14%,transparent)}
.days button[aria-pressed=true],.days button[aria-pressed=true]:hover,.confirm{background:#a44331;color:white}
p{margin:14px 0}
[role=alert]{color:var(--accent)}
.confirm{width:100%;padding:10px;border-radius:7px}
</style>
