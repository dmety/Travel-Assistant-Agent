<script setup>
import { ref, computed, onMounted } from 'vue';
import { plannerUi as ui } from '../../../stores/planner.js';
import PaperLines from '../../../components/PaperLines.vue';
import { usePlannerMap } from '../usePlannerMap.js';
import AmapLayer from './AmapLayer.vue';
const stage=ref(null);
const layer=ref(null);
const city=computed(()=>ui.draftCity || ui.browseCity || ui.city || new URLSearchParams(location.search).get('city') || '武汉');
const routePoints=ref([]);
const routeLink=computed(()=>{
  if (!['WALKING','DRIVING'].includes(ui.mapFocus.mode)) return '';
  if (amap.value) {
    const first=routePoints.value[0], last=routePoints.value.at(-1);
    if (!first || !last || first===last) return '';
    const endpoint=p=>[p.lon,p.lat,p.name].join(',');
    return 'https://uri.amap.com/navigation?' + new URLSearchParams({
      from:endpoint(first), to:endpoint(last), mode:ui.mapFocus.mode==='WALKING'?'walk':'car', coordinate:'gaode', callnative:'0'
    });
  }
  const items=(ui.draft?.dailySchedules || []).filter(d=>!ui.mapFocus.day || d.dayIndex===ui.mapFocus.day).flatMap(d=>d.items || []);
  if (items.length<2) return '';
  return 'https://api.map.baidu.com/direction?'+new URLSearchParams({origin:items[0].name,destination:items.at(-1).name,mode:ui.mapFocus.mode.toLowerCase(),region:city.value,output:'html',src:'travel-assistant'});
});
const poolCount=computed(()=>{ const used=new Set((ui.draft?.dailySchedules || []).flatMap(d=>(d.items || []).map(i=>i.name))); return (ui.draft?.candidates || []).filter(c=>!used.has(c.name)).length; });
const {live,amap,points,note,scenicOn,scenic,pins,transform,dragging,zoom,wheel,down,move,up,reset,select,toggleScenic,mount}=usePlannerMap();
function changeZoom(factor) {
  if (layer.value) layer.value.zoom(factor);
  else zoom(factor);
}
onMounted(()=>mount(stage.value));
function drawer(kind) { ui.drawer=kind; }
</script>
<template>
<div ref="stage" :class="['map-stage',{ 'has-bmap':live,dragging }]" id="mapStage">
  <PaperLines class="map-paper" aria-hidden="true" />
  <AmapLayer v-if="amap" ref="layer" :city="city" :points="points" :scenic-on="scenicOn"
             @scenic="scenic=$event" @note="note=$event" @route="routePoints=$event" />
  <div v-else-if="amap === false" class="map-viewport" :style="transform" @wheel.prevent="wheel" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up">
<svg class="map-svg" viewBox="0 0 1440 840" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
        <!-- 水域：放大后不再是光秃秃的地名，用令牌色的湖面 + 岸线 + 支流补齐地貌 -->
        <g fill="var(--water-fill)" stroke="var(--water-stroke)" stroke-width="1.4" opacity=".72">
          <path d="M170 316 C196 288 248 278 292 292 C332 305 350 336 332 362 C312 390 258 398 216 382 C180 369 156 344 170 316 Z"/>
          <path d="M936 636 C972 610 1032 606 1076 626 C1118 645 1132 680 1106 700 C1074 724 1006 722 970 700 C938 681 918 656 936 636 Z"/>
          <path d="M548 132 C570 116 606 114 626 128 C646 142 642 166 620 176 C594 188 558 178 548 158 C543 148 543 139 548 132 Z"/>
        </g>
        <g fill="none" stroke="var(--water-stroke)" stroke-width="1.1" opacity=".5">
          <path d="M332 344 C386 352 418 388 468 404 S548 420 580 396"/>
          <path d="M1106 668 C1150 660 1192 628 1230 600"/>
          <path d="M626 148 C668 140 706 118 748 96"/>
        </g>
        <g class="route" fill="none" stroke="var(--route-color)" stroke-width="2.4" stroke-dasharray="7 8" opacity=".85">
          <path id="routeA" d="M470 620 C560 540 620 520 700 450 S840 380 920 320 S1050 300 1120 240"/>
          <path id="routeB" d="M700 450 C760 500 820 560 880 600"/>
        </g>
        <text x="24" y="816" font-size="12" fill="var(--muted-2)" font-family="sans-serif">示意底图 · 非导航用 · 点位按草案生成</text>
      </svg>
    <div class="pin-layer"><button v-for="(p,i) in pins" :key="i" :class="['pin',{'is-active':ui.selectedPoint?.number === p.number}]" :style="{left:p.x+'%',top:p.y+'%'}" :title="p.name" @click.stop="select(p)"><span>{{ p.number }}</span></button></div>
  </div>
  <div id="bmap"></div>
  <div class="map-pill"><b>{{ city }}{{ ui.draft ? ' · 逐日路线' : '' }}</b><span>{{ ui.mapFocus.day ? '· 第 ' + ui.mapFocus.day + ' 天' : ui.draft ? '· ' + (ui.draft.dailySchedules || []).length + ' 天' : '· 景点地图' }}</span>
    <a v-if="routeLink" :href="routeLink" target="_blank" rel="noopener noreferrer">{{ ui.mapFocus.mode === 'WALKING' ? '步行导航' : '驾车导航' }}</a>
    <button v-if="ui.mapFocus.day || ui.mapFocus.mode !== 'OVERVIEW'" @click="ui.mapFocus={day:0,mode:'OVERVIEW'}">全部日期</button></div>
  <div class="map-note">{{ note }}</div>
  <div v-if="amap === false" class="map-legend"><div class="lg-t">图例</div><div class="lg-r"><i class="pin-pending"></i>待核验点位</div><div class="lg-r"><i class="pin-verified"></i>已核验点位</div><div class="lg-r"><i class="route"></i>规划路线</div><div class="lg-r"><i class="water"></i>湖泊 / 水域</div></div>
  <div class="map-controls"><button class="map-ctrl" aria-label="放大" @click="changeZoom(1.3)">＋</button>
    <button class="map-ctrl" aria-label="缩小" @click="changeZoom(1/1.3)">−</button><button class="map-ctrl" aria-label="归位" @click="layer ? layer.reset() : reset()">↺</button></div>
  <div class="fabs"><button class="fab" :class="{on:scenicOn}" :aria-pressed="scenicOn" @click="toggleScenic">景点 <b>{{ scenic.length }}</b></button>
    <button class="fab" @click="drawer('pool')">待规划 <b>{{ poolCount }}</b></button>
    <button class="fab clay" @click="drawer('pending')">待你定 <b>{{ (ui.draft?.questions || []).length + (ui.voteBoard?.tie ? 1 : 0) }}</b></button></div>
  <div :class="['spot-card',{open:!!ui.selectedPoint}]"><template v-if="ui.selectedPoint">
    <button class="x" aria-label="关闭" @click="ui.selectedPoint=null">×</button><h3>{{ ui.selectedPoint.number ? ui.selectedPoint.number + " · " : "" }}{{ ui.selectedPoint.name }}</h3>
    <p>{{ [ui.selectedPoint.city,ui.selectedPoint.address,ui.selectedPoint.ticket ? '票价 ' + ui.selectedPoint.ticket : '票价未核验',ui.selectedPoint.openTime || '开放时间未知'].filter(Boolean).join(' · ') }}</p>
    <a v-if="amap" :href="'https://uri.amap.com/search?keyword=' + encodeURIComponent(ui.selectedPoint.name) + '&amp;city=' + encodeURIComponent(city) + '&amp;callnative=0'" target="_blank" rel="noopener noreferrer">在高德地图查看地点和导航</a>
    <a v-else :href="'https://map.baidu.com/search/' + encodeURIComponent(ui.selectedPoint.name)" target="_blank" rel="noopener noreferrer">在百度地图查看地点和导航</a></template>
  </div>
</div>
</template>
