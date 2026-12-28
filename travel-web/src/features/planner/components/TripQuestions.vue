<script setup>
import { computed, onMounted, ref } from 'vue'
import { plannerUi as ui } from '../../../stores/planner.js'
import { request } from '../../../services/http.js'
import { planTrip, returnDay } from '../actions.js'
import { highlights, shortCity } from '../discovery.js'

const props = defineProps({topic:String})
const emit = defineEmits(['cancel','ask'])
const question = ref({city:'',details:{}})
const form = computed(() => ui.intake || question.value)
const groups = ref([])
const popular = [...new Set(highlights.map(p=>p.city))]
const cities = computed(() => [...new Set([
  ...popular, form.value.city, form.value.details.origin
].filter(Boolean))])
const error = ref('')
onMounted(async () => {
  try { groups.value = await request('/api/attractions/provinces') }
  catch { error.value = '城市列表暂不可用，可以先选热门城市。' }
})
function cancel() {
  ui.intake = null
  emit('cancel')
}
function selectCity(field, value) {
  const s = form.value
  if (field === 'city') {
    s.city = value
    delete s.details.mustVisit
  } else s.details.origin = value
}
function submit() {
  const s = form.value
  if (ui.busy || !s.city) return
  if (props.topic) {
    emit('ask', props.topic, s.city)
    return
  }
  if ((s.details.children || 0) + (s.details.seniors || 0) > s.travelers && s.travelers) {
    error.value = '老人和儿童人数不能超过同行总人数'
    return
  }
  error.value = ''
  const options = {...s,details:{...s.details},returnDate:returnDay(s.departDate,s.days)}
  for (const obj of [options,options.details]) {
    for (const k in obj) if (obj[k] === '' || obj[k] == null) delete obj[k]
  }
  planTrip(options)
}
</script>
<template>
<form class="choices" @submit.prevent="submit" @keydown.esc.stop="cancel">
  <header>
    <h3>{{ topic ? '想看哪里的' + topic + '？' : ui.draft ? '调整行程' : '安排旅程' }}</h3>
    <button type="button" @click="cancel" aria-label="收起"><svg class="ico"><use href="#i-close"/></svg></button>
  </header>
  <div v-if="topic" class="popular">
    <button v-for="city in popular" :key="city" type="button" :disabled="ui.busy" @click="emit('ask', topic, city)">{{city}}</button>
  </div>
  <label v-for="field in (topic ? ['city'] : ['city','origin'])" :key="field" :class="{full:topic}">
    {{topic ? '其他城市' : field==='city' ? '目的地' : '出发地'}}
    <select :value="(field==='city'?form.city:form.details.origin) || ''" @change="selectCity(field, $event.target.value)">
      <option value="">{{field==='city'?'选择城市':'待定'}}</option>
      <optgroup label="常用城市"><option v-for="c in cities" :key="c">{{c}}</option></optgroup>
      <optgroup v-for="g in groups" :key="g.province" :label="g.province">
        <option v-for="c in g.cities" :key="c.city">{{shortCity(c.city)}}</option>
      </optgroup>
    </select>
  </label>
  <template v-if="!topic">
    <label>天数<select v-model="form.days"><option v-for="n in 30" :value="n" :key="n">{{n}} 天</option></select></label>
    <label>交通<select v-model="form.details.transportMode">
      <option :value="undefined">不限</option>
      <option value="TRANSIT">公交地铁</option><option value="DRIVING">自驾</option>
      <option value="WALKING">步行</option><option value="CYCLING">骑行</option>
    </select></label>
    <label class="full">出行日期<span>选填</span>
      <div class="dates">
        <input v-model="form.departDate" type="date" aria-label="出发日期" @click="$event.target.showPicker?.()">
        <small aria-live="polite">{{form.departDate ? '→ '+returnDay(form.departDate,form.days).slice(5)+' 返程' : '自动计算返程'}}</small>
      </div>
    </label>
    <label>同行人数<select v-model="form.travelers">
      <option :value="undefined">待定</option>
      <option v-for="n in 30" :key="n" :value="n">{{n}} 人</option>
    </select></label>
    <label>总预算<select v-model="form.budget">
      <option :value="undefined">待定</option>
      <option v-for="n in [...new Set([form.budget,500,1000,2000,3000,5000,8000,10000,15000,20000,30000].filter(Boolean))]" :key="n" :value="n">¥{{n}}</option>
    </select></label>
    <details><summary>老人和儿童</summary>
      <div class="guests">
        <label v-for="k in ['seniors','children']" :key="k">{{k==='seniors'?'老人':'儿童'}}<select v-model="form.details[k]">
          <option :value="undefined">待定</option>
          <option v-for="n in (form.travelers||30)+1" :value="n-1" :key="n">{{n-1}} 人</option>
        </select></label>
      </div>
    </details>
  </template>
  <small v-if="error" role="alert">{{error}}</small>
  <button class="apply" :disabled="ui.busy || !form.city">{{topic ? '查看'+topic : ui.busy ? '规划中…' : '生成行程'}}</button>
</form>
</template>
<style scoped>
.choices,.guests{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
.choices{background:var(--canvas);padding:14px 16px 16px;border-radius:18px;font-size:13px}
header,.full,details,.choices>small,.apply,.popular{grid-column:1/-1}
header{display:flex;align-items:center;justify-content:space-between}
header h3{font:650 19px/1.4 var(--serif)}
header button{display:grid;place-items:center;color:var(--sub);width:32px;height:32px;border-radius:50%;font-size:16px}
header button:hover{background:var(--sheet);color:var(--forest)}
label,small,summary{font-size:12px;color:var(--sub)}
label span{margin-left:6px}
select,input{display:block;width:100%;min-width:0;margin-top:4px;padding:0 8px;border-radius:10px;border:1px solid var(--line);height:38px;background:var(--sheet);color:var(--ink);cursor:pointer;font:inherit;font-size:14px}
select:focus-visible,input:focus-visible{outline-color:var(--forest)}
.dates{display:flex;align-items:center;gap:4px;flex-wrap:wrap}
.dates input{width:auto;min-width:135px;flex:1}
.dates small{flex:auto;text-align:center;white-space:nowrap;font-variant-numeric:tabular-nums}
summary{cursor:pointer;padding:4px 0}
.guests{margin-top:6px}
.choices>small{color:var(--err)}
.apply{background:var(--forest);color:var(--sheet);font-size:14px;font-weight:600;min-height:40px;border-radius:20px}
.apply:enabled:hover{box-shadow:0 0 0 4px var(--tint)}
.popular{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px}
.popular button{background:var(--sheet);border-radius:10px;min-height:38px;font-size:14px}
.popular button:hover{background:var(--tint);color:var(--forest)}
</style>
