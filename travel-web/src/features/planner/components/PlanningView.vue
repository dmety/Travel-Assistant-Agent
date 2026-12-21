<script setup>
import { plannerUi } from "../../../stores/planner.js";
import { collapse } from '../actions.js';
function expand() { collapse(false); }
import DayStrip from './DayStrip.vue';
import ConversationPanel from './ConversationPanel.vue';
import MapStage from './MapStage.vue';
</script>
<template>
<section class="view" id="viewPlan" :hidden="plannerUi.activeView !== 'plan'"aria-label="规划">
    <MapStage />

    <!-- 收起后回到地图的入口：地图本来就 inset:0 全宽，真正挡住它的是浮层，
         所以正解是给浮层一个可收起态，而不是删掉看板娘的台词气泡。 -->
    <button class="panel-open" type="button" id="panelOpen" :hidden="!plannerUi.collapsed" @click="expand"><svg class="ico"><use href="#i-ai"/></svg>展开 AI 规划</button>

    <ConversationPanel />

    <DayStrip />
  </section>
</template>


