<script setup>
import { onMounted, onUnmounted } from 'vue';
import { initNavigation } from '../../stores/planner.js';
import { initPlanner } from '../../features/planner/actions.js';
import Page from './Page.vue';

const stopNavigation = initNavigation();
onMounted(initPlanner);
onUnmounted(stopNavigation);
</script>

<template>
  <Page />
</template>
