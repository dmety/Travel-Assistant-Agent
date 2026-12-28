<script setup>
import { computed, nextTick, watch, ref } from 'vue'
import { plannerUi as ui } from '../../../stores/planner.js'
import { closeSave, confirmSave, returnDay } from '../actions.js'

const dialog = ref()
const days = computed(() => ui.draft?.dailySchedules?.length || 1)
watch(() => ui.saveOpen, async open => {
  if (!open) return dialog.value?.close()
  await nextTick()
  dialog.value?.showModal()
}, { immediate:true })
function close() { if (!ui.saving) closeSave() }
</script>
<template>
<dialog v-if="ui.saveOpen" ref="dialog" aria-labelledby="saveTitle" @cancel.prevent="close" @click.self="close">
  <form @submit.prevent="confirmSave()">
    <header>
      <h2 id="saveTitle">保存行程</h2>
      <button type="button" autofocus @click="close" aria-label="关闭"><svg class="ico"><use href="#i-close"/></svg></button>
    </header>
    <label>行程标题<input v-model="ui.saveForm.title" autocomplete="off" required></label>
    <div class="dates">
      <label>出发日期<input v-model="ui.saveForm.depart" type="date" required
        @click="$event.target.showPicker?.()"
        @input="ui.saveForm.returnDate=returnDay($event.target.value,days)"></label>
      <span aria-hidden="true">→</span>
      <div>返程日期<output aria-live="polite">{{ui.saveForm.returnDate || '自动计算'}}</output></div>
    </div>
    <small v-if="ui.draft?.reordered">调整过的日期只保存景点和新顺序。原攻略保留在备注中，餐饮、交通和时间需重新确认。</small>
    <p v-if="ui.saveError" role="alert">{{ui.saveError}}</p>
    <footer>
      <button type="button" @click="close" :disabled="ui.saving">取消</button>
      <button class="save" :disabled="ui.saving">{{ui.saving ? '正在保存…' : '确认保存'}}</button>
    </footer>
  </form>
</dialog>
</template>
<style scoped>
dialog{--accent:light-dark(#146957,#96d7ba);padding:0;border:none;max-width:calc(100vw - 28px);width:400px;border-radius:22px;background:light-dark(#fff,#172723);color:var(--ink)}
dialog::backdrop{background:#0e262365;backdrop-filter:blur(4px)}
form{padding:20px clamp(16px,4vw,26px) 24px}
header,footer,.dates{display:flex;align-items:center;gap:10px;justify-content:space-between}
header h2{font:650 23px/1.4 "Songti SC","STSong","SimSun",serif}
header button{display:grid;place-items:center;width:36px;height:36px;border-radius:50%;font-size:18px}
label,.dates{font-size:13px;color:var(--text-3);margin-top:16px}
label{display:block}
.dates>label{margin:0;flex:1.4}
.dates>div{flex:1}
.dates span{align-self:end;line-height:42px}
input,output{display:block;width:100%;margin-top:6px;font:14px/40px var(--font);font-variant-numeric:tabular-nums;color:var(--ink);height:42px}
input{background:var(--surface);border-radius:10px;border:1px solid var(--line-strong);padding:0 10px;min-width:0}
input[type=date]{cursor:pointer}
input:focus-visible{outline-color:var(--accent)}
p{font-size:13px;margin-top:10px;color:var(--err)}
footer{justify-content:flex-end;margin-top:24px}
footer button{border-radius:24px;height:40px;padding:0 18px}
button:hover{background:var(--surface-2)}
button:disabled{opacity:.6;cursor:default}
.save{background:var(--accent);color:var(--surface);font-weight:600}
.save:hover{background:var(--ink)}
@media(max-width:350px){
  .dates{flex-wrap:wrap}
  .dates span{display:none}
  .dates>div{flex-basis:100%;display:flex;align-items:center;gap:12px}
  output{width:auto;margin:0}
}
</style>
