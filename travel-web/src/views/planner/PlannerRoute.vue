<script setup>
import { onMounted, onUnmounted } from 'vue';
import { plannerUi, initNavigation } from '../../stores/planner.js';
import { initPlanner } from '../../features/planner/actions.js';
import Page from './Page.vue';

const stopNavigation = initNavigation();
onMounted(() => {
  const city = new URLSearchParams(location.search).get('city');
  if (city && city.length <= 20 && !plannerUi.query) {
    plannerUi.browseCity = city;
    plannerUi.board = 'city';
    plannerUi.prompt = '我想去' + city + '，请帮我规划行程';
  }
  return initPlanner();
});
onUnmounted(stopNavigation);
</script>

<template>
  <Page />
</template>
