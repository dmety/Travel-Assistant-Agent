<script setup>
import PlannerDrawer from "../../features/planner/components/PlannerDrawer.vue";
import { plannerUi } from "../../stores/planner.js";
import FloatingMascot from "../../components/FloatingMascot.vue";
import SavePlanDialog from "../../features/planner/components/SavePlanDialog.vue";
import PlannerHeader from "../../features/planner/components/PlannerHeader.vue";
import FoodView from '../../features/planner/components/FoodView.vue';
import KnowledgeView from '../../features/planner/components/KnowledgeView.vue';
import CollaborationView from '../../features/planner/components/CollaborationView.vue';
import TripsView from '../../features/planner/components/TripsView.vue';
import TicketView from '../../features/planner/components/TicketView.vue';
import PlanningView from '../../features/planner/components/PlanningView.vue';
</script>
<template>
<div style="display: contents">

<svg id="glyphDefs" xmlns="http://www.w3.org/2000/svg" width="0" height="0" style="position:absolute;overflow:hidden" aria-hidden="true">
  <!-- 由 design/icons.svg 与 design/brand-mark.svg 派生，勿在此手改 -->
<defs>
    <!-- 纸色宽线：在等高线上刻出山径的槽，让两条线不相撞 -->
    <path id="ridge" d="M14 16 L22 24 L18 33 L30 38 L40 48"/>
  </defs>
<symbol id="mark-full" viewBox="0 0 64 64">
<!-- 印框：圆角方印，右下 45 度斜切 -->
  <path d="M15 3.5 H49 A11.5 11.5 0 0 1 60.5 15 V40 L40 60.5 H15 A11.5 11.5 0 0 1 3.5 49 V15 A11.5 11.5 0 0 1 15 3.5 Z"
        fill="var(--paper)" stroke="var(--pine)" stroke-width="3.2" stroke-linejoin="round"/>

  <!-- 三道等高线：由外向内收拢，线宽与透明度递减 -->
  <g fill="none" stroke="var(--pine)" stroke-linecap="round">
    <path d="M11 48 C14 32 22 21 31 21 C40 21 48 32 51 48" stroke-width="2.7"/>
    <path d="M18 48 C20 37 25 30 31 30 C37 30 42 37 44 48" stroke-width="2.2" opacity=".82"/>
    <path d="M25 48 C26 42 28 38 31 38 C34 38 36 42 37 48" stroke-width="1.8" opacity=".62"/>
  </g>

  <!-- 切口处的第二道刻线，强调「被切开」而非圆角矩形 -->
  <path d="M44.5 55.5 L55.5 44.5" fill="none" stroke="var(--pine)" stroke-width="1.3" opacity=".45" stroke-linecap="round"/>

  <!-- 山径：先纸色刻槽，再赤陶细线 -->
  <use href="#ridge" fill="none" stroke="var(--paper)" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/>
  <use href="#ridge" fill="none" stroke="var(--clay)" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>

  <!-- 起点：空心小环；终点：实心落点 + 纸色内点，与印框呼应 -->
  <circle cx="14" cy="16" r="2.5" fill="var(--paper)" stroke="var(--clay)" stroke-width="1.8"/>
  <circle cx="40" cy="48" r="4.6" fill="var(--clay)"/>
  <circle cx="40" cy="48" r="1.6" fill="var(--paper)"/>
  </symbol>
<symbol id="i-ai" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M3.5 17.5 L8 10 L6.5 6.5 L12 8.5 L17 4.5"/>
    <path d="M3.5 20.5 H20.5"/>
    <circle cx="17" cy="4.5" r="2.2" fill="currentColor" stroke="none"/>
    <path d="M17 12.5 L20.5 9" opacity=".55"/>
  </symbol>
<symbol id="i-map" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4.5 3.5 H18 A2 2 0 0 1 20 5.5 V14 L14 20.5 H5.5 A2 2 0 0 1 3.5 18.5 V5.5 A2 2 0 0 1 4.5 3.5 Z"/>
    <path d="M6.5 15 L10 9 L9 12 L14 13 L17 8"/>
    <circle cx="17" cy="8" r="1.7" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-route" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4 5 L9 5 L7 11 L14 12 L18 19"/>
    <circle cx="4" cy="5" r="2.1"/>
    <circle cx="18" cy="19" r="2.4" fill="currentColor" stroke="none"/>
    <path d="M18 5 L20.5 5 L20.5 7.5" opacity=".5"/>
  </symbol>
<symbol id="i-list" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M8.5 5.5 H20.5 M8.5 12 H17.5 M8.5 18.5 H20.5"/>
    <circle cx="4" cy="5.5" r="1.6" fill="currentColor" stroke="none"/>
    <circle cx="4" cy="12" r="1.6" fill="currentColor" stroke="none"/>
    <circle cx="4" cy="18.5" r="1.6" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-calendar" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4.5 4.5 H18 A2 2 0 0 1 20 6.5 V14 L14 20.5 H5.5 A2 2 0 0 1 3.5 18.5 V6.5 A2 2 0 0 1 4.5 4.5 Z"/>
    <path d="M3.5 9 H20 M7.5 2.5 V6 M15.5 2.5 V6"/>
    <circle cx="15" cy="15.5" r="1.9" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-pin" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M5 3.5 H17 A2 2 0 0 1 19 5.5 V13.5 L13.5 19 H6 A2 2 0 0 1 4 17 V5.5 A2 2 0 0 1 5 3.5 Z"/>
    <circle cx="11.5" cy="10.5" r="2.6" fill="currentColor" stroke="none"/>
    <circle cx="11.5" cy="10.5" r=".9" fill="#F7F4EE" stroke="none"/>
  </symbol>
<symbol id="i-candidate" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M7.5 3.5 H18 A2 2 0 0 1 20 5.5 V12 L15 17 H7.5 A2 2 0 0 1 5.5 15 V5.5 A2 2 0 0 1 7.5 3.5 Z"/>
    <path d="M3.5 8 V17 A2 2 0 0 0 5.5 19 H13" opacity=".65"/>
    <path d="M10.5 10 H16 M10.5 13 H14"/>
  </symbol>
<symbol id="i-collab" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <circle cx="8" cy="8" r="3.2"/>
    <circle cx="17" cy="8.5" r="2.6"/>
    <path d="M2.5 19.5 C2.5 16 5 14 8 14 C11 14 13.5 16 13.5 19.5"/>
    <path d="M15.5 13 L18.5 14.5 L21.5 12" opacity=".7"/>
  </symbol>
<symbol id="i-vote" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4 20 V11 M10 20 V6 M16 20 V13"/>
    <path d="M4 20 H20.5"/>
    <circle cx="10" cy="4" r="1.8" fill="currentColor" stroke="none"/>
    <path d="M15.5 3.5 L18 6 L20.5 3" opacity=".6"/>
  </symbol>
<symbol id="i-budget" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4 18.5 L9 13 L12.5 15.5 L20 7"/>
    <path d="M3.5 20.5 H20.5"/>
    <circle cx="20" cy="7" r="2.1" fill="currentColor" stroke="none"/>
    <path d="M4 6 H10" opacity=".55"/>
  </symbol>
<symbol id="i-source" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M5 3.5 H14 L19 8.5 V15 L14 20.5 H6 A2 2 0 0 1 4 18.5 V5.5 A2 2 0 0 1 5 3.5 Z"/>
    <path d="M14 3.5 V8.5 H19 M7.5 12 H15 M7.5 15.5 H12.5"/>
  </symbol>
<symbol id="i-think" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M3.5 18 C3.5 9 8 4.5 14 4.5 C18 4.5 20.5 7 20.5 10"/>
    <path d="M7 18 C7 12 10 8.5 14 8.5 C16.2 8.5 17.5 9.6 17.5 11.5"/>
    <path d="M3.5 20.5 H20.5"/>
    <circle cx="14" cy="14" r="1.8" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-remind" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M12 3.5 L21 13 L16 20.5 H5.5 A2 2 0 0 1 3.5 18.5 Z"/>
    <path d="M12 9 V14"/>
    <circle cx="12" cy="17.5" r="1.3" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-mic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <rect x="9" y="2.5" width="6" height="11" rx="3"/>
    <path d="M5.5 11.5 C5.5 15.5 8.5 18 12 18 C15.5 18 18.5 15.5 18.5 11.5"/>
    <path d="M12 18 V21.5 M8.5 21.5 H15.5"/>
    <path d="M6.5 6.5 H4.5" opacity=".55"/>
  </symbol>
<symbol id="i-send" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M12 20.5 V4.5 M6.5 10 L12 4.5 L17.5 10"/>
    <path d="M5 20.5 H19"/>
    <circle cx="12" cy="4.5" r="1.6" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-close" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M6.5 6.5 L17 17 M17 6.5 L6.5 17"/>
    <circle cx="12" cy="12" r="1.4" fill="#F7F4EE" stroke="none"/>
  </symbol>
<symbol id="i-chevron" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M5 9 L12 16 L19 9"/>
    <path d="M9 4.5 H15" opacity=".5"/>
  </symbol>
<symbol id="i-back" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M15 5 L8 12 L15 19"/>
    <path d="M8 12 H20" opacity=".5"/>
  </symbol>
<symbol id="i-plus" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M12 4.5 V19.5 M4.5 12 H19.5"/>
    <path d="M17 3.5 H20.5 V7" opacity=".5"/>
  </symbol>
<symbol id="i-check" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4 12.5 L9.5 18 L20 6"/>
    <circle cx="20" cy="6" r="1.8" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-clock" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M20.5 12 A8.5 8.5 0 1 1 12 3.5 A8.5 8.5 0 0 1 20.5 12 Z"/>
    <path d="M12 6.5 V12 L16 14.5"/>
    <circle cx="12" cy="12" r="1.4" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-export" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M5 3.5 H17 A2 2 0 0 1 19 5.5 V12 L13 18.5 H6 A2 2 0 0 1 4 16.5 V5.5 A2 2 0 0 1 5 3.5 Z"/>
    <path d="M13 18.5 V21.5 H21 V13"/>
    <path d="M21 13 L16 18" opacity=".6"/>
  </symbol>
<symbol id="i-search" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <circle cx="10.5" cy="10.5" r="6.8"/>
    <path d="M15.5 15.5 L21 21"/>
    <path d="M7.5 10.5 H13.5" opacity=".55"/>
  </symbol>
<symbol id="i-bowl" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4 11 H20 A8 8 0 0 1 4 11 Z"/>
    <path d="M8 4 C8 6 6 6 6 8 M12 3 C12 5 10 5 10 7.5 M16 4 C16 6 14 6 14 8" opacity=".6"/>
  </symbol>
<symbol id="i-edit" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4 16.5 L16 4.5 L19.5 8 L7.5 20 H4 Z"/>
    <path d="M13.5 7 L17 10.5"/>
    <path d="M4 20.5 H20.5" opacity=".45"/>
  </symbol>
<symbol id="i-warning" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M4 18.5 C4 10 8 5 13 5 C17 5 20 8 20 12"/>
    <path d="M8 18.5 C8 13 10 9.5 13 9.5"/>
    <circle cx="13" cy="14.5" r="1.8" fill="currentColor" stroke="none"/>
  </symbol>
<symbol id="i-ticket" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M5.5 4 H16.5 A2 2 0 0 1 18.5 6 V8.6 A2.8 2.8 0 0 0 18.5 14.4 V16 L13 21 H6.5 A2 2 0 0 1 4.5 19 V6 A2 2 0 0 1 5.5 4 Z"/>
    <path d="M6.5 9 H9.5 M6.5 12.5 H9"/>
    <path d="M12.5 7.5 V10 M12.5 12.5 V15 M12.5 17 V18.5" opacity=".65"/>
  </symbol>
<symbol id="i-sun" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M20.5 12 A8.5 8.5 0 1 1 12 3.5 A8.5 8.5 0 0 1 20.5 12 Z"/>
    <circle cx="12" cy="12" r="3.4"/>
    <path d="M12 2 V3.7 M12 20.3 V22 M2 12 H3.7 M20.3 12 H22"/>
    <path d="M5.4 5.4 L6.6 6.6 M17.4 17.4 L18.6 18.6 M18.6 5.4 L17.4 6.6 M6.6 17.4 L5.4 18.6" opacity=".7"/>
  </symbol>
<symbol id="i-moon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path d="M15.8 3.6 A8.7 8.7 0 1 0 20.3 15.4 A6.9 6.9 0 0 1 15.8 3.6 Z"/>
    <circle cx="16.4" cy="8.2" r="1.1" fill="currentColor" stroke="none" opacity=".7"/>
  </symbol>
</svg>


<PlannerHeader />

<main class="workspace" id="workspace">
  <PlanningView />

<!-- 票务视图：严格按 design/ticket.html 网页端落地。
     景点只来自用户真实行程（GET /api/itineraries?archived=false 的 dailySchedules），
     与后端 /api/tickets/catalog 精确匹配后才有购票信息；没有行程就不预置任何景点。
     旧的 ticket-assistant.html 问答表单与整套绿主题已删除。 -->
<TicketView />

  <TripsView />

  <CollaborationView />

  <KnowledgeView />

  <FoodView />
</main>

<PlannerDrawer />
<div v-if="plannerUi.toast" class="toast show" role="status">{{ plannerUi.toast }}</div>
<FloatingMascot :hidden="plannerUi.collapsed" />
<SavePlanDialog />
</div>
</template>
