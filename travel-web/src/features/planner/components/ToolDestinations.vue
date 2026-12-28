<script setup>
import {computed} from 'vue'
import {highlights,shortCity} from '../discovery.js'
const props=defineProps({cities:{type:Array,required:true},food:Boolean,disabled:Boolean})
defineEmits(['choose'])
const flavors={武汉:'热干面',杭州:'片儿川',成都:'担担面',丽江:'腊排骨',北京:'烤鸭',桂林:'桂林米粉',黄山:'毛豆腐',上海:'生煎'}
const destinations=computed(()=>[...new Set(props.cities.map(shortCity))].slice(0,4).map(city=>({
  city,photo:highlights.find(p=>p.city===city)
})))
const photos=computed(()=>destinations.value.map(d=>d.photo).filter(Boolean))
</script>

<template>
<section class="destinations" :aria-label="food?'按城市找美食':'按城市查景点'">
  <div class="shots">
    <button v-for="({city,photo},i) in destinations" :key="city" type="button" :disabled="disabled"
      :style="{'--delay':i*55+'ms'}" @click="$emit('choose',city)">
      <img v-if="photo" :src="photo.image" :style="{objectPosition:photo.position}" alt="" loading="lazy">
      <span>{{city}}</span>
      <small>{{food ? flavors[city] || '当地风味' : photo?.name || '探索景点'}}</small>
      <svg class="ico" aria-hidden="true"><use href="#desk-arrow"/></svg>
    </button>
  </div>
  <details v-if="photos.length">
    <summary>封面摄影与许可</summary>
    <p v-for="p in photos" :key="p.file"><a :href="'https://commons.wikimedia.org/wiki/File:'+p.file" target="_blank" rel="noopener">{{p.city}} · {{p.name}} © {{p.author}}</a> ·
      <a :href="'https://creativecommons.org/licenses/'+p.license+'/'" target="_blank" rel="noopener">CC {{p.license}} · 裁切</a></p>
  </details>
</section>
</template>

<style scoped>
.destinations{grid-column:1/-1;container-type:inline-size}
.shots{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:clamp(10px,2cqw,18px)}
.shots button{position:relative;display:flex;align-items:flex-start;flex-direction:column;justify-content:flex-end;gap:4px;text-align:left;isolation:isolate;overflow:hidden;border-radius:11px;min-height:clamp(142px,27cqw,232px);padding:clamp(13px,3cqw,26px);background:linear-gradient(120deg,#20455e,#89acc2);color:white}
.shots img,.shots button:before{position:absolute;inset:0;object-fit:cover;width:100%;height:100%;z-index:-2}
.shots button:before{content:"";background:linear-gradient(0deg,#061829df,transparent 82%);z-index:-1}
.shots span{font:600 clamp(21px,4.5cqw,34px)/1.3 var(--serif);letter-spacing:.08em}
.shots small{font-size:12px;letter-spacing:.06em}
.shots .ico{position:absolute;right:9%;bottom:15%;font-size:18px;transform:rotate(-45deg)}
details{color:var(--sub);font-size:12px;line-height:2;margin-top:12px}
summary{cursor:pointer;width:fit-content}
@container(max-width:345px){.shots .ico{display:none}}
@media(prefers-reduced-motion:no-preference){
  .shots button{animation:reveal-city .45s var(--ease) var(--delay) backwards}
  .shots img{transition:transform .65s var(--ease)}
  .shots button:hover img{transform:scale(1.05)}
  @keyframes reveal-city{from{opacity:0;transform:translateY(10px)}}
}
</style>
