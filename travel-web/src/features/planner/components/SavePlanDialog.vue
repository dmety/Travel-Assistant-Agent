<script setup>
import { nextTick, watch, ref } from 'vue';
import { plannerUi } from '../../../stores/planner.js';
import { closeSave, confirmSave } from '../actions.js';
const titleInput = ref(null);
watch(() => plannerUi.saveOpen, open => { if (open) nextTick(() => titleInput.value?.focus()); });
function close() { if (!plannerUi.saving) closeSave(); }
function save() { confirmSave(); }
</script>
<template>
<template v-if="plannerUi.saveOpen">
  <div class="mask open" @click="close"></div>
  <div class="dialog open" role="dialog" aria-modal="true" aria-labelledby="saveTitle" @keydown.esc.stop="close">
    <form @submit.prevent="save"><h2 id="saveTitle">确认保存行程</h2>
      <p class="sub">确认出发和返回日期，保存后可在「我的行程」中查看。</p>
      <label>行程标题<input ref="titleInput" v-model="plannerUi.saveForm.title" autocomplete="off" required></label>
      <div class="row"><div><label>出发日期<input v-model="plannerUi.saveForm.depart" type="date" required></label></div>
        <div><label>返回日期<input v-model="plannerUi.saveForm.returnDate" type="date" :min="plannerUi.saveForm.depart" required></label></div></div>
      <p v-if="plannerUi.saveError" class="err" role="alert">{{ plannerUi.saveError }}</p>
      <div class="foot"><button class="btn btn-outline" type="button" @click="close">取消</button>
        <button class="btn btn-primary" :disabled="plannerUi.saving">{{ plannerUi.saving ? '正在保存…' : '确认保存' }}</button></div>
    </form>
  </div>
</template>
</template>
