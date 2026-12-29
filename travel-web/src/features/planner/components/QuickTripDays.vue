<script setup>
import { ref } from 'vue'
import { plannerUi } from '../../../stores/planner.js'
import { planTrip } from '../actions.js'

const props = defineProps({city:{type:String,required:true}})
const selected = ref(0)
async function choose(days) {
  if (plannerUi.busy || !props.city) return
  selected.value = days
  try { await planTrip({city:props.city,days}) }
  finally { selected.value = 0 }
}
</script>

<template>
  <div class="quick-length" role="group" :aria-label="'直接规划'+city+'行程'" :aria-busy="!!selected">
    <button v-for="days in [1,2,3,4,5]" :key="days" :disabled="plannerUi.busy"
      :class="{pending:selected===days}" :aria-label="'规划'+city+days+'日游'" @click="choose(days)">
      <strong>{{ days }}</strong>天
    </button>
  </div>
</template>

<style scoped>
.quick-length{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:6px}
.quick-length button{display:flex;min-height:44px;justify-content:center;align-items:baseline;gap:3px;padding:7px 0;border:1px solid var(--line);border-radius:10px;font-size:12px;color:var(--sub);background:var(--sheet)}
.quick-length strong{font:600 19px/1.4 var(--serif);color:var(--forest)}
.quick-length button:is(:hover,:focus-visible,.pending){background:var(--tint);border-color:var(--forest);color:var(--forest)}
.quick-length button.pending{opacity:1;cursor:progress}
@media(prefers-reduced-motion:no-preference){
  .quick-length button{transition:background .2s,border-color .2s,transform .2s}
  .quick-length button:enabled:hover{transform:translateY(-2px)}
}
</style>
