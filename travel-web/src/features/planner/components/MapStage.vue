<script setup>
import { ref, computed, onMounted } from 'vue';
import { plannerUi as ui } from '../../../stores/planner.js';
import { usePlannerMap } from '../usePlannerMap.js';
const stage=ref(null);
const routeLink=computed(()=>{
  if (!['WALKING','DRIVING'].includes(ui.mapFocus.mode)) return '';
  const items=(ui.draft?.dailySchedules || []).filter(d=>!ui.mapFocus.day || d.dayIndex===ui.mapFocus.day).flatMap(d=>d.items || []);
  if (items.length<2) return '';
  return 'https://api.map.baidu.com/direction?'+new URLSearchParams({origin:items[0].name,destination:items.at(-1).name,mode:ui.mapFocus.mode.toLowerCase(),region:ui.city || '中国',output:'html',src:'travel-assistant'});
});
const poolCount=computed(()=>{ const used=new Set((ui.draft?.dailySchedules || []).flatMap(d=>(d.items || []).map(i=>i.name))); return (ui.draft?.candidates || []).filter(c=>!used.has(c.name)).length; });
const {live,note,scenicOn,scenic,pins,transform,dragging,zoom,wheel,down,move,up,reset,select,toggleScenic,mount}=usePlannerMap();
onMounted(()=>mount(stage.value));
function drawer(kind) { ui.drawer=kind; }
</script>
<template>
<div ref="stage" :class="['map-stage',{ 'has-bmap':live,dragging }]" id="mapStage">
  <div class="map-viewport" :style="transform" @wheel.prevent="wheel" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up">
<svg class="map-svg" viewBox="0 0 1440 840" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
        <defs>
          <pattern id="grain" width="7" height="7" patternUnits="userSpaceOnUse">
            <circle cx="1.2" cy="1.6" r=".55" fill="var(--line-strong)" opacity=".30"/>
            <circle cx="5.1" cy="4.8" r=".4" fill="var(--pine)" opacity=".14"/>
          </pattern>
        </defs>
        <rect width="1440" height="840" fill="var(--paper-2)"/>
        <rect width="1440" height="840" fill="url(#grain)"/>
        <g fill="none" stroke="var(--line-strong)" stroke-width="1.15" opacity=".62">
          <path d="M-60 690 C180 590 260 700 470 600 S760 430 980 520 S1260 660 1510 500"/>
          <path d="M-60 640 C190 540 270 650 480 550 S770 380 990 470 S1270 610 1510 450"/>
          <path d="M-60 590 C200 490 280 600 490 500 S780 330 1000 420 S1280 560 1510 400"/>
          <path d="M-60 540 C210 440 290 550 500 450 S790 280 1010 370 S1290 510 1510 350"/>
          <path d="M-60 490 C220 390 300 500 510 400 S800 230 1020 320 S1300 460 1510 300"/>
          <path d="M-60 260 C160 180 340 300 560 200 S900 120 1120 210 S1360 300 1510 200"/>
          <path d="M-60 215 C165 135 345 255 565 155 S905 75 1125 165 S1365 255 1510 155"/>
        </g>
        <g fill="none" stroke="var(--pine)" stroke-width="1.1" opacity=".22">
          <path d="M120 60 C300 140 420 40 600 130 S900 250 1100 130 S1340 90 1440 160"/>
          <path d="M60 120 C250 200 390 100 570 190 S880 310 1080 190 S1320 150 1440 220"/>
        </g>
        <!-- 水域：放大后不再是光秃秃的地名，用令牌色的湖面 + 岸线 + 支流补齐地貌 -->
        <g fill="var(--water-fill)" stroke="var(--water-stroke)" stroke-width="1.4" opacity=".72">
          <path d="M170 316 C196 288 248 278 292 292 C332 305 350 336 332 362 C312 390 258 398 216 382 C180 369 156 344 170 316 Z"/>
          <path d="M936 636 C972 610 1032 606 1076 626 C1118 645 1132 680 1106 700 C1074 724 1006 722 970 700 C938 681 918 656 936 636 Z"/>
          <path d="M548 132 C570 116 606 114 626 128 C646 142 642 166 620 176 C594 188 558 178 548 158 C543 148 543 139 548 132 Z"/>
        </g>
        <g fill="none" stroke="var(--ok-line)" stroke-width="1.1" opacity=".5">
          <path d="M332 344 C386 352 418 388 468 404 S548 420 580 396"/>
          <path d="M1106 668 C1150 660 1192 628 1230 600"/>
          <path d="M626 148 C668 140 706 118 748 96"/>
        </g>
        <g class="route" fill="none" stroke="var(--clay)" stroke-width="3" stroke-dasharray="7 8" opacity=".85">
          <path id="routeA" d="M470 620 C560 540 620 520 700 450 S840 380 920 320 S1050 300 1120 240"/>
          <path id="routeB" d="M700 450 C760 500 820 560 880 600"/>
        </g>
        <text x="24" y="816" font-size="12" fill="var(--muted-2)" font-family="sans-serif">示意底图 · 非导航用 · 点位按草案生成</text>
      </svg>
    <div class="pin-layer"><button v-for="(p,i) in pins" :key="i" :class="['pin',{'is-active':ui.selectedPoint?.name === p.name}]" :style="{left:p.x+'%',top:p.y+'%'}" :title="p.name" @click.stop="select(p)"><span>{{ i+1 }}</span></button></div>
  </div>
  <div id="bmap"></div>
  <div class="map-pill"><b>{{ ui.city ? ui.city + ' · 逐日路线' : '行程地图' }}</b><span>{{ ui.mapFocus.day ? '· 第 ' + ui.mapFocus.day + ' 天' : ui.draft ? '· ' + (ui.draft.dailySchedules || []).length + ' 天' : '· 尚未生成草案' }}</span>
    <a v-if="routeLink" :href="routeLink" target="_blank" rel="noopener noreferrer">{{ ui.mapFocus.mode === 'WALKING' ? '步行导航' : '驾车导航' }}</a>
    <button v-if="ui.mapFocus.day || ui.mapFocus.mode !== 'OVERVIEW'" @click="ui.mapFocus={day:0,mode:'OVERVIEW'}">全部日期</button></div>
  <div class="map-note">{{ note }}</div>
  <div class="map-legend"><div class="lg-t">图例</div><div class="lg-r"><i class="pin-pending"></i>待核验点位</div><div class="lg-r"><i class="pin-verified"></i>已核验点位</div><div class="lg-r"><i class="route"></i>规划路线</div><div class="lg-r"><i class="water"></i>湖泊 / 水域</div></div>
  <div class="map-controls"><button class="map-ctrl" aria-label="放大" @click="zoom(1.3)">＋</button>
    <button class="map-ctrl" aria-label="缩小" @click="zoom(1/1.3)">−</button><button class="map-ctrl" aria-label="归位" @click="reset">↺</button></div>
  <div class="fabs"><button class="fab" :class="{on:scenicOn}" :aria-pressed="scenicOn" @click="toggleScenic">景点 <b>{{ scenic.length }}</b></button>
    <button class="fab" @click="drawer('pool')">待规划 <b>{{ poolCount }}</b></button>
    <button class="fab clay" @click="drawer('pending')">待你定 <b>{{ (ui.draft?.questions || []).length + (ui.voteBoard?.tie ? 1 : 0) }}</b></button></div>
  <div :class="['spot-card',{open:!!ui.selectedPoint}]"><template v-if="ui.selectedPoint">
    <button class="x" aria-label="关闭" @click="ui.selectedPoint=null">×</button><h3>{{ ui.selectedPoint.name }}</h3>
    <p>{{ [ui.selectedPoint.city,ui.selectedPoint.address,ui.selectedPoint.ticket ? '票价 ' + ui.selectedPoint.ticket : '票价未核验',ui.selectedPoint.openTime || '开放时间未知'].filter(Boolean).join(' · ') }}</p>
    <a :href="'https://map.baidu.com/search/' + encodeURIComponent(ui.selectedPoint.name)" target="_blank" rel="noopener noreferrer">在百度地图查看地点和导航</a></template>
  </div>
</div>
</template>
