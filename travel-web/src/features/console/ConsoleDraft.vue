<script setup>
import { ref, computed, watch } from 'vue';
import { consoleApi as api, json } from './api.js';
const emit = defineEmits(['saved']);
const form = ref({title:'',destination:'',departDate:'',returnDate:'',days:'',travelers:'',budget:'',currency:'CNY',preferences:''});
const draft = ref(null), request = ref(null), busy = ref(false), message = ref('');
const body = computed(() => {
  const f=form.value, b={destination:f.destination.trim(),currency:f.currency || 'CNY'};
  for (const k of ['departDate','returnDate']) if (f[k]) b[k]=f[k];
  for (const k of ['days','travelers','budget']) if (f[k] !== '') b[k]=Number(f[k]);
  const p=f.preferences.split(/[,，]/).map(x=>x.trim()).filter(Boolean); if (p.length) b.preferences=p;
  return b;
});
watch(body, () => { draft.value=null; request.value=null; });
const canSave = computed(() => draft.value && !(draft.value.questions || []).some(q => ['departDate','returnDate'].includes(q.field)));
async function generate() {
  if (!body.value.destination) return;
  busy.value=true; message.value=''; const snapshot=JSON.stringify(body.value);
  try {
    const r=await api('/api/agent/plan','POST',body.value);
    if (snapshot !== JSON.stringify(body.value)) { message.value='需求已修改，请重新生成。'; return; }
    draft.value=r; request.value=JSON.parse(snapshot); message.value='草案已生成，尚未写库。';
  } catch(e) { message.value=e.message; } finally { busy.value=false; }
}
async function save() {
  if (!canSave.value || !request.value) return;
  const high=(draft.value.checks || []).filter(c=>c.severity === 'HIGH');
  if (high.length && !confirm('草案有高风险提示，仍要保存？')) return;
  busy.value=true;
  try {
    const title=form.value.title.trim() || request.value.destination + '行程';
    const p=await api('/api/agent/plan/materialize','POST',{title,request:request.value,attractionIds:[]});
    const t=await api('/api/itineraries','POST',{title:p.title,plan:p.plan,dailySchedules:p.dailySchedules || []});
    draft.value=null; request.value=null; message.value='已保存 ' + t.title; emit('saved',t.id);
  } catch(e) { message.value=e.message; } finally { busy.value=false; }
}
</script>
<template>
<section class="card"><h1>规划草案 → 确认保存</h1>
  <form @submit.prevent="generate"><label>行程标题<input v-model="form.title"></label>
    <label>目的地<input v-model="form.destination" required></label>
    <label>出发日期<input v-model="form.departDate" type="date"></label><label>返回日期<input v-model="form.returnDate" type="date" :min="form.departDate"></label>
    <label>天数<input v-model="form.days" type="number" min="1"></label><label>人数<input v-model="form.travelers" type="number" min="1"></label>
    <label>预算<input v-model="form.budget" type="number" min="0"></label><label>币种<input v-model="form.currency"></label>
    <label>偏好<input v-model="form.preferences" placeholder="用逗号分隔"></label><button :disabled="busy">① 生成草案</button>
  </form><button :disabled="busy || !canSave" @click="save">② 确认保存</button>
  <p v-if="message" role="status">{{ message }}</p>
  <template v-if="draft"><div v-for="(q,i) in draft.questions || []" :key="i">{{ q.question }} · {{ q.hint }}</div>
    <div v-for="(c,i) in draft.checks || []" :key="i">{{ c.severity }} · {{ c.message }}</div>
    <p v-if="draft.budgetEstimate">{{ draft.budgetEstimate.message }}</p>
    <div v-for="d in draft.dailySchedules || []" :key="d.dayIndex"><h2>第 {{ d.dayIndex }} 天 · {{ d.date }}</h2>
      <p v-for="a in d.items || []" :key="a.attractionId">{{ a.name }} · {{ a.ticket || '票价未知' }} · {{ a.openTime || '开放时间未知' }}</p><p>{{ d.note }}</p></div>
    <p>{{ draft.advice }}</p><p v-for="(n,i) in draft.notices || []" :key="i">{{ n }}</p>
    <details><summary>原始草案 JSON</summary><pre>{{ json(draft) }}</pre></details></template>
</section>
</template>

