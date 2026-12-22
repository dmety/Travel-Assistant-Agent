<script setup>
import { ref, watch, nextTick } from 'vue'
import { cities, forecast } from './cities.js'
import { findSpots, shortCity } from '../../features/planner/discovery.js'

const dialog = ref(null)
const city = ref(null)
const weather = ref(null)
const failed = ref(false)
const retry = ref(0)
const query = ref('')
const searching = ref(false)
const error = ref('')
const cover = ref(null)
let revision = 0
function select(item) {
  revision++
  searching.value=false
  error.value=''
  cover.value=null
  city.value=item
  nextTick(()=>dialog.value?.scrollTo(0,0))
}
async function search() {
  if (searching.value) return
  const name=shortCity(query.value)
  if (!name) { error.value='请输入城市名'; return }
  const preset=cities.find(c=>c.name===name)
  if (preset) return select(preset)
  const id=++revision
  searching.value=true
  error.value=''
  try {
    const spots=(await findSpots(name)).filter(p=>p.city===name)
    if (id!==revision) return
    if (!spots.length) { error.value='暂未找到这座城市，请试试完整的中文城市名。'; return }
    const location=spots.find(p=>Number.isFinite(p.lat) && Number.isFinite(p.lon) && p.lat>0 && p.lon>0)
    const route=spots.slice(0,3).map(p=>p.name)
    const featured=spots[0]
    const intro=featured.intro || (featured.file && featured.description) ||
      '初到'+name+'，可以从'+route[0]+'开始。'+(route.length>1?'如果时间充裕，也值得去'+route.slice(1).join('和')+'走走。':'')
    select({name,region:location?.province || spots.find(p=>p.province)?.province || '旅行目的地',
      lat:location?.lat,lon:location?.lon,route,intro:intro.length>92?intro.slice(0,92)+'…':intro,
      photos:spots.filter(p=>p.image)})
  } catch {
    if (id===revision) error.value='暂时无法查询景点，请稍后再试。'
  } finally { if (id===revision) searching.value=false }
}
watch(city, (selected,_,cleanup)=>{
  if (!selected?.photos) return
  const img=new Image()
  img.referrerPolicy='no-referrer'
  let i=0
  img.onload=()=>{cover.value=selected.photos[i]}
  img.onerror=()=>{if (++i<selected.photos.length) img.src=selected.photos[i].image}
  cleanup(()=>{img.onload=img.onerror=null})
  if (selected.photos.length) img.src=selected.photos[0].image
})
defineExpose({ open: () => dialog.value.showModal() })

watch([city, retry], async ([selected], _, onCleanup) => {
  weather.value = null
  failed.value = false
  if (!selected || !selected.lat || !selected.lon) return
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 10000)
  let stale = false
  onCleanup(() => {
    stale = true
    controller.abort()
    clearTimeout(timer)
  })
  try {
    const result = await forecast(selected, controller.signal)
    if (!stale) weather.value = result
  } catch {
    if (!stale) failed.value = true
  } finally {
    clearTimeout(timer)
  }
})
</script>

<template>
  <dialog ref="dialog" :class="{ detail: city }" aria-labelledby="city-title"
          @close="select(null);query=''" @click.self="dialog.close()">
    <div v-if="!city" class="picker">
      <header><h2 id="city-title">选择目的地</h2><button class="close" aria-label="关闭" @click="dialog.close()">×</button></header>
      <div class="choices">
        <button v-for="item in cities" :key="item.en" @click="select(item)">
          <img :data-city="item.en" :src="item.image" alt="" loading="lazy">
          <span>{{ item.name }} <small>{{ item.en }}</small></span>
        </button>
      </div>
      <form class="other" @submit.prevent="search">
        <label for="other-city">其他城市</label>
        <input id="other-city" v-model="query" :disabled="searching" type="search" maxlength="20" autocomplete="off"
          placeholder="输入城市名，比如大同、西安" @input="error=''">
        <button :disabled="searching">{{searching?'查找中…':'去看看 →'}}</button>
      </form>
      <p v-if="error" role="alert">{{error}}</p>
    </div>
    <article :data-city="city.en" v-else :key="city.name" :style="{backgroundImage: (city.image || cover) ? 'url(' + (city.image || cover.image) + ')' : 'linear-gradient(145deg,#334f42,#829585)'}">
      <header>
        <button @click="select(null)">← 换个城市</button>
        <button class="close" aria-label="关闭" @click="dialog.close()">×</button>
      </header>
      <div class="layout">
        <section class="title">
          <small>中国　/　{{ city.region }}</small>
          <h2 id="city-title">{{ city.name }} <span>{{ city.en }}</span></h2>
          <RouterLink :to="{path:'/login', query:{next:'/planner?city=' + city.name}}">规划行程 ↗</RouterLink>
        </section>
        <section class="card intro">
          <h3>城市印象</h3>
          <p>{{ city.intro }}</p>
          <p v-if="city.food" class="food">{{ city.food }}</p>
        </section>
        <aside>
          <section class="card" aria-live="polite">
            <h3>天气预报</h3>
            <template v-if="weather">
              <div class="gauge"><strong>{{ weather.now }}</strong>{{ weather.label }}</div>
              <div class="sun"><span>日出　{{ weather.sunrise }}</span><span>日落　{{ weather.sunset }}</span></div>
              <div v-for="day in weather.days" :key="day.date" class="day">
                <span>{{ day.date }}</span><span>{{ day.label }}</span><span>{{ day.low }} / {{ day.high }}</span>
              </div>
            </template>
            <p v-else-if="!city.lat || !city.lon">暂无可用的预报位置</p>
            <p v-else-if="failed">天气暂不可用　<button @click="retry++">重试</button></p>
            <p v-else>正在获取{{ city.name }}天气…</p>
            <a class="source" href="https://open-meteo.com/" target="_blank" rel="noopener">Open-Meteo ↗</a>
          </section>
          <section class="card">
            <h3>{{city.photos?'值得一去':'推荐漫步路线'}}</h3>
            <ol><li v-for="spot in city.route" :key="spot">{{ spot }}</li></ol>
          </section>
        </aside>
      </div>
      <footer v-if="city.file || cover?.file">
        <a :href="'https://commons.wikimedia.org/wiki/File:' + (city.file || cover.file)" target="_blank" rel="noopener">摄影 © {{ city.author || cover.author }}</a> ·
        <a :href="'https://creativecommons.org/licenses/' + (city.license || cover.license) + '/'" target="_blank" rel="noopener">CC {{ (city.license || cover.license).toUpperCase().replace('/', ' ') }}</a> · 已缩放
      </footer>
      <footer v-else-if="cover">{{cover.name}} · 图片来自高德地图</footer>
    </article>
  </dialog>
</template>

<style scoped>
dialog{margin:auto;border:0;border-radius:24px;color:#2e2d2a;background:#f5f3ed;width:min(820px,94vw);max-height:94dvh;overscroll-behavior:contain}
dialog::backdrop{background:#16191366;backdrop-filter:blur(9px)}
button,.title a{font:inherit;border:none;color:inherit;cursor:pointer;border-radius:99px;background:#f5f3ed;padding:10px 18px}
button:hover,.title a:hover{filter:brightness(.93)}
header,.day,.sun{display:flex;align-items:center;justify-content:space-between}
.close{font:24px/1 Arial;padding:8px;width:40px}
.picker{padding:24px}
.other{margin-top:18px;display:flex;align-items:center;gap:14px}
.other label{font-weight:600}
.other input{flex:1;min-width:0;background:#fffefa;border:1px solid #cbd1c6;border-radius:10px;padding:12px;font:inherit;color:#242a26}
.other input:focus{outline:2px solid #537462;outline-offset:1px}
.other button{background:#a44331;color:white;border-radius:10px;padding:12px 18px}
.picker [role=alert]{margin-top:8px;color:#923825;font-size:14px}
@media(max-width:600px){.other{flex-wrap:wrap;gap:9px;font-size:14px}.other label{width:100%}.other button{padding:12px}}
.picker .close{background:#e8e4db}
.choices{margin-top:20px;display:grid;grid-template-columns:1fr 1fr;gap:12px}
.choices button{position:relative;overflow:hidden;border-radius:16px;padding:0;aspect-ratio:1.7}
.choices img{width:100%;height:100%;object-fit:cover;transition:transform .5s}
.choices button:hover img{transform:scale(1.04)}
.choices span{position:absolute;inset:auto 0 0;text-align:left;color:white;font-size:24px;padding:42px 18px 16px;background:linear-gradient(transparent,#000a)}
small{font-size:14px}
.detail{width:min(96vw,1600px);max-width:none}
article{background:#667377 center/cover;position:relative;isolation:isolate;min-height:92dvh;display:flex;flex-direction:column;padding:20px;gap:14px}
[data-city="Wuhan"],[data-city="Beijing"]{background-position:center top;object-position:center top}
article::before{content:'';position:absolute;inset:0;z-index:-1;background:linear-gradient(125deg,#10191788,transparent 52%),linear-gradient(transparent 75%,#10191770)}
.layout{flex:1;display:grid;grid-template-columns:1fr clamp(275px,23vw,360px);gap:16px;grid-template-rows:1fr auto}
.title{color:white;padding:2vw 1vw;text-shadow:0 1px 14px #0004}
.title h2{font-size:clamp(46px,6vw,108px);font-weight:400;margin:8px 0 24px}
.title span{font-weight:300;letter-spacing:-.06em}
.title a{display:inline-block;background:#a44331;color:white;border-radius:8px;text-shadow:none}
.card{background:#f5f3edef;border-radius:16px;padding:20px;backdrop-filter:blur(14px);font-size:15px}
h3{font-size:15px;font-weight:600;margin-bottom:14px}
h3::before{content:'∷';color:#a44331;margin-right:8px}
.intro{max-width:360px;align-self:end}
p{line-height:1.85}
.food{border-top:1px solid #342f2326;margin-top:14px;padding-top:12px}
aside{grid-area:1/2/3/3;display:flex;flex-direction:column;gap:12px;justify-content:space-between}
.gauge{width:180px;height:100px;margin:20px auto 14px;border-radius:100px 100px 0 0;border:15px solid #a44331;border-bottom:none;border-left-color:#cb7058;text-align:center;font-size:13px}
strong{display:block;font-size:42px;font-weight:450;margin-top:10px}
.sun{gap:6px;margin-bottom:10px}
.sun span,li{background:#e3e8df;border-radius:10px;padding:12px}
.sun span{flex:1;font-size:13px;text-align:center}
.day{padding:8px 0;font-size:14px;font-variant-numeric:tabular-nums}
.source,footer{font-size:12px}
.source{display:inline-block;color:#645e55;margin-top:8px}
footer{color:white}
a:hover{text-decoration:underline}
ol{list-style:decimal-leading-zero inside}
li+li{margin-top:6px}
li::marker{color:#a44331}
@media(max-width:740px){
  .picker{padding:14px}.choices button{aspect-ratio:.84}.choices span{padding:36px 10px 10px;font-size:21px}.choices small{display:block}
  article{padding:12px;background-size:auto 46vh;background-position:top;background-repeat:no-repeat;background-color:#dcd8ce}
  article[data-city="Wuhan"],article[data-city="Beijing"]{background-size:100% auto;background-position:center 56px}
article[data-city="Wuhan"] .title,article[data-city="Beijing"] .title{padding-top:calc(66vw - 20px);color:#292a25;text-shadow:none}
article[data-city="Wuhan"]::before,article[data-city="Beijing"]::before{background:linear-gradient(transparent 60vw,#dcd8ce 75vw)}
article::before{background:linear-gradient(#0006,transparent 28%,#dcd8ce 46vh)}
  .layout{display:flex;flex-direction:column;gap:10px}.title{min-height:27vh}.intro{max-width:none;width:100%}
  footer{color:#47433c}.title h2{font-size:clamp(32px,10vw,56px)}
}
.picker h2,.title h2{font-family:"Songti SC",STSong,SimSun,serif}
.picker h2{color:#334f42}
</style>
