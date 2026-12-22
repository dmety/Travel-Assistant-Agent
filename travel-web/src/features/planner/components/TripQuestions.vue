<script setup>
import { onMounted, ref, reactive } from 'vue'
import { plannerUi as ui } from '../../../stores/planner.js'
import { send } from '../actions.js'
const modal=ref()
const s=ui.intake
const values=reactive({})
const fields=[
  ['目的地','text'],['出发地','text'],['游玩天数','number','天'],['同行人数','number','人'],
  ['预算金额','number','元'],['预算口径',['全团总额','人均']],['出发日期','date'],
  ['交通方式',['自驾','公共交通','包车','由你安排']],['老人','number','人'],['儿童','number','人']
].filter(([label])=>{
  const details=s.planning?.details || {}
  const known={'目的地':s.city,'出发地':details.origin,'游玩天数':s.days,'同行人数':s.travelers,
    '预算金额':s.budget,'老人':details.seniors,'儿童':details.children}
  return s.missing.includes(label) && known[label]==null
})
onMounted(()=>modal.value.showModal())
function submit(){
  const parts=fields.filter(([label])=>String(values[label]??'').trim()).map(([label,,unit])=>label+'：'+values[label]+(unit||''))
  ui.intake=null
  send(parts.length ? parts.join('，')+'。请按这些条件先出初稿' : '先出初稿')
}
</script>
<template>
<dialog ref="modal" @cancel="ui.intake=null" aria-labelledby="question-title">
  <form @submit.prevent="submit">
    <button type="button" aria-label="关闭" class="close" @click="ui.intake=null">×</button>
    <h2 id="question-title">{{fields.length?'还想补充什么？':'确认旅行安排'}}</h2>
    <p>{{s.summary.replace(/(^|\n)\s*- /g,' · ').replace(/^ · /,'')}}</p>
    <div class="fields">
      <label v-for="[label,type] in fields" :key="label">{{label}}
        <select v-if="Array.isArray(type)" v-model="values[label]">
          <option :value="undefined">待定</option><option v-for="v in type" :key="v">{{v}}</option>
        </select>
        <input v-else :type="type" v-model="values[label]" :min="['老人','儿童'].includes(label)?0:1" :max="label==='游玩天数'?30:undefined" maxlength="32" placeholder="待定">
      </label>
    </div>
    <p v-if="fields.length">没定的可以留空，稍后再调整。</p>
    <button class="generate" :disabled="ui.busy || (!s.city && !values['目的地']?.trim())">生成行程初稿</button>
  </form>
</dialog>
</template>
<style scoped>
dialog{width:min(420px,92vw);max-height:88dvh;border:1px solid var(--line);padding:24px;border-radius:14px;background:var(--surface-warm);color:var(--ink)}
dialog::backdrop{background:#18241f55}
.close{position:absolute;right:18px;top:12px;font-size:22px}
h2{font:700 22px/1.5 SimSun,serif}
p{font-size:13px;color:var(--text-3);margin:12px 0;overflow-wrap:anywhere}
.fields{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
label{font-size:13px}
input,select{display:block;width:100%;min-width:0;padding:7px;background:var(--surface);border:1px solid var(--line-strong);border-radius:6px;margin-top:4px;height:40px}
.generate{background:#a44331;color:white;border-radius:7px;width:100%;padding:10px}
.generate:disabled{opacity:.5}
</style>
