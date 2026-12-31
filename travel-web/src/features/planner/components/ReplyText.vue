<script setup>
import { computed, ref, useId, watch } from 'vue'
const props = defineProps({text:String, showFull:Boolean})
const open = ref(false)
const id = useId()
watch(()=>props.text,()=>{open.value=false})
const full = computed(()=>String(props.text || '').replaceAll('下方攻略卡','工作台的旅行计划').replaceAll('下方实际安排','工作台的实际安排').trim())
// 只在整句边界折叠，含执行限制的答复保留全文。
const preview = computed(()=>{
  const text=full.value
  if (props.showFull) return text
  if (text.length<=110 || /预约|限流|闭[馆园]|关闭|停运|暂停|危险|安全|预警|风险|冲突|不可|无法|未能|失败|取消|超出|拒绝|注意|务必|确认开始规划/.test(text)) return text
  const ends=[...text.matchAll(/[。！？\n]/gu)].map(m=>m.index+1)
  const end=ends.find(n=>n>=46 && n<=110) || ends.find(n=>n>=18 && n<=125)
  if (!end || text.length-end<32 || (text.slice(0,end).match(/\*\*/g)||[]).length%2) return text
  return text.slice(0,end).trim()
})
const lines=computed(()=>(open.value?full.value:preview.value).split('\n').map(line=>line.split(/(\*\*[^*]+\*\*)/g)))
</script>
<template>
  <div v-if="full" :id="id" class="reply-text">
    <div v-for="(line,j) in lines" :key="j">
      <template v-for="(part,k) in line" :key="k"><b v-if="part.startsWith('**')">{{part.slice(2,-2)}}</b><span v-else>{{part}}</span></template>
    </div>
  </div>
  <button v-if="preview!==full" class="reply-more" :aria-expanded="open" :aria-controls="id" @click="open=!open">{{open?'收起全文':'展开完整回答'}} <span aria-hidden="true">⌄</span></button>
</template>
<style scoped>
.reply-text{overflow-wrap:anywhere}
.reply-more{display:flex;align-items:center;gap:6px;min-height:34px;color:var(--forest);font-size:13px}
.reply-more[aria-expanded=true] span{transform:rotate(180deg)}
@media(prefers-reduced-motion:no-preference){.reply-more span{transition:transform .25s var(--ease)}}
</style>
