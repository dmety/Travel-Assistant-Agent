<script setup>
import { ref, computed, watch } from 'vue';
import { request } from '../../../services/http.js';
const props=defineProps({trip:Object,dayIndex:Number});
const emit=defineEmits(['apply','close']);
const candidates=ref([]), allPlaces=ref([]), locked=ref([]), replacements=ref({}), error=ref(''), loading=ref(false), preview=ref(false);
const day=computed(()=>props.trip?.dailySchedules?.[props.dayIndex]);
const activities=computed(()=>day.value?.activities || []);
const used=computed(()=>new Set((props.trip?.dailySchedules || []).flatMap(d=>(d.activities || []).map(a=>a.title))));
const changes=computed(()=>activities.value.flatMap(a=>{
  const next=candidates.value.find(c=>c.id===replacements.value[a.id]);
  return next && !locked.value.includes(a.id) && !a.ticketRecord ? [{before:a,after:next}] : [];
}));
let sequence=0;
watch(()=>[props.trip?.id,props.dayIndex],async ()=>{
  const n=++sequence;
  locked.value=activities.value.filter(a=>a.ticketRecord).map(a=>a.id);
  replacements.value={}; preview.value=false; candidates.value=[]; allPlaces.value=[]; error.value=''; loading.value=false;
  const city=props.trip?.plan?.destination;
  if (!city) {error.value='行程没有填写目的地，无法检索替代景点。';return;}
  loading.value=true;
  try {
    const r=await request('/api/attractions?city='+encodeURIComponent(city)+'&limit=100');
    if (n===sequence) {
      allPlaces.value=r.items || [];
      candidates.value=allPlaces.value.filter(c=>!used.value.has(c.name));
    }
  } catch(e) { if (n===sequence) error.value=e.message; }
  finally { if (n===sequence) loading.value=false; }
},{immediate:true});
function ticketPrice(p) {
  if (p?.ticketStatus !== 'verified' || !p.ticket) return null;
  const m=String(p.ticket).trim().match(/^(\d+(?:\.\d{1,2})?)\s*(?:元|元\/人)?$/);
  return m ? Number(m[1]) : null;
}
function suggest(cheaper=false) {
  const available=[...candidates.value], result={};
  for (const a of activities.value) {
    if (locked.value.includes(a.id) || a.ticketRecord || !available.length) continue;
    let index=0;
    if (cheaper) {
      const current=ticketPrice(allPlaces.value.find(p=>p.name===a.title));
      index=available.findIndex(p=>current != null && ticketPrice(p) != null && ticketPrice(p)<current);
      if (index<0) continue;
    }
    const [c]=available.splice(index,1); result[a.id]=c.id;
  }
  replacements.value=result; preview.value=false;
  if (cheaper && !Object.keys(result).length) error.value='没有找到可核对票价且更便宜的替代景点。';
  else error.value='';
}
function apply() {
  const map=new Map(changes.value.map(c=>[c.before.id,c.after]));
  const daily=props.trip.dailySchedules.map((d,i)=>i!==props.dayIndex ? d : {...d,
    activities:(d.activities || []).map(a=>{
      const c=map.get(a.id);
      return c ? {...a,title:c.name,location:c.address || c.name,note:'替换自「'+a.title+'」；请核对开放时间与交通',ticketRecord:null} : a;
    })});
  emit('apply',daily);
}
</script>
<template>
<section class="cl-card">
  <h3>局部重新规划 · 第 {{ dayIndex+1 }} 天</h3>
  <p>锁定满意的安排，选择需要替换的地点。已登记购票的活动自动锁定。</p>
  <p v-if="error" role="alert">{{ error }}</p><p v-if="loading">正在检索替代景点…</p>
  <template v-if="!preview">
    <div v-for="a in activities" :key="a.id" class="cl-member">
      <label><input type="checkbox" v-model="locked" :value="a.id" :disabled="!!a.ticketRecord"> 锁定 {{ a.title }}</label>
      <select v-model="replacements[a.id]" :disabled="locked.includes(a.id) || !!a.ticketRecord" @change="preview=false">
        <option value="">保留原安排</option>
        <option v-for="c in candidates" :key="c.id" :value="c.id" :disabled="Object.entries(replacements).some(([id,v])=>id!==a.id && v===c.id)">
          {{ c.name }} · 开放 {{ c.openTimeStatus === 'verified' ? c.openTime : '待核验' }}
        </option>
      </select>
    </div>
    <button class="btn btn-outline" :disabled="loading || !candidates.length" @click="suggest(false)">生成替换建议</button>
    <button class="btn btn-outline" :disabled="loading || !candidates.length" @click="suggest(true)">寻找低票价替代</button>
    <button class="btn btn-primary" :disabled="!changes.length" @click="preview=true">预览差异</button>
  </template>
  <template v-else>
    <p v-for="c in changes" :key="c.before.id">{{ c.before.title }} → {{ c.after.name }}</p>
    <p>仅更新所选日期的替换项，现有交通时间需重新核对。</p>
    <button class="btn btn-primary" @click="apply">确认写入</button>
    <button class="btn btn-outline" @click="preview=false">返回调整</button>
  </template>
  <button class="btn btn-outline" @click="emit('close')">关闭</button>
</section>
</template>
