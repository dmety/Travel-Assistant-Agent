<script setup>
import { ref, watch, nextTick } from 'vue'
import { cities, forecast } from './cities.js'
import { findSpots, recommendations, shortCity } from '../../features/planner/discovery.js'

const dialog = ref(null)
const returnButton = ref(null)
let lastChoice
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
  if (item) lastChoice = item.en
  revision++
  searching.value=false
  error.value=''
  cover.value=null
  city.value=item
  nextTick(() => {
    if (!dialog.value?.open) return
    const target = item ? returnButton.value :
      dialog.value.querySelector(lastChoice ? '[data-choice="' + lastChoice + '"]' : '#other-city')
    target?.focus({ preventScroll: true })
    dialog.value.scrollTo(0, 0)
  })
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
      photos:spots})
  } catch {
    if (id===revision) error.value='暂时无法查询景点，请稍后再试。'
  } finally { if (id===revision) searching.value=false }
}
watch(city, async (selected, _, cleanup) => {
  if (!selected?.photos) return
  let stale = false
  cleanup(() => { stale = true })
  for (const spot of selected.photos) {
    if (spot.file) {
      cover.value = spot
      return
    }
    try {
      const [photo] = await recommendations(spot)
      if (stale) return
      if (photo) {
        cover.value = { ...photo, name:spot.name }
        return
      }
    } catch {
      if (stale) return
    }
  }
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
        <button v-for="item in cities" :key="item.en" :data-choice="item.en" @click="select(item)">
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
    <article v-else :key="city.name">
      <header>
        <button ref="returnButton" @click="select(null)">← 换个城市</button>
        <button class="close" aria-label="关闭" @click="dialog.close()">×</button>
      </header>
      <section class="title">
        <img v-if="city.image || cover" :data-city="city.en" :src="city.image || cover.image" alt="" referrerpolicy="no-referrer">
        <small>中国　/　{{ city.region }}</small>
        <h2 id="city-title">{{ city.name }} <span>{{ city.en }}</span></h2>
        <div class="city-actions">
          <RouterLink v-if="city.en" :to="{path:'/explore', query:{city:city.name}}">实景图鉴 →</RouterLink>
          <RouterLink :to="{path:'/login', query:{next:'/planner?city=' + city.name}}">规划行程 ↗</RouterLink>
        </div>
        <footer v-if="city.file || cover?.file">
          <a :href="'https://commons.wikimedia.org/wiki/File:' + (city.file || cover.file)" target="_blank" rel="noopener">摄影 © {{ city.author || cover.author }}</a> ·
          <a :href="'https://creativecommons.org/licenses/' + (city.license || cover.license) + '/'" target="_blank" rel="noopener">CC {{ (city.license || cover.license).toUpperCase().replace('/', ' ') }}</a> · 裁切
        </footer>
        <footer v-else-if="cover?.credit">
          <a :href="cover.sourceUrl" target="_blank" rel="noopener">{{cover.credit}}</a>
          <a v-if="cover.licenseUrl" :href="cover.licenseUrl" target="_blank" rel="noopener"> 许可</a> · 裁切
        </footer>
        <footer v-else-if="cover">{{cover.name}} · 图片来自高德地图</footer>
      </section>
      <div class="details">
        <section>
          <h3>城市印象</h3>
          <p>{{ city.intro }}</p>
          <p v-if="city.food" class="food">{{ city.food }}</p>
        </section>
        <section>
          <h3>{{city.photos?'值得一去':'推荐漫步路线'}}</h3>
          <ol><li v-for="spot in city.route" :key="spot">{{ spot }}</li></ol>
        </section>
        <section aria-live="polite">
          <h3>天气预报</h3>
          <template v-if="weather">
            <div class="weather">
              <strong>{{ weather.now }}</strong>{{ weather.label }}
              <div class="sun">日出 {{ weather.sunrise }}<br>日落 {{ weather.sunset }}</div>
            </div>
            <div v-for="day in weather.days" :key="day.date" class="day">
              <span>{{ day.date }}</span><span>{{ day.label }}</span><span>{{ day.low }} / {{ day.high }}</span>
            </div>
          </template>
          <p v-else-if="!city.lat || !city.lon">暂无可用的预报位置</p>
          <p v-else-if="failed">天气暂不可用　<button @click="retry++">重试</button></p>
          <p v-else>正在获取{{ city.name }}天气…</p>
          <a class="source" href="https://open-meteo.com/" target="_blank" rel="noopener">Open-Meteo ↗</a>
        </section>
      </div>
    </article>
  </dialog>
</template>

<style scoped>
dialog {
  margin: auto;
  border: 0;
  border-radius: 24px;
  color: var(--ink);
  background: var(--paper);
  width: min(780px,94vw);
  max-height: 92dvh;
  overscroll-behavior: contain;
}
dialog::backdrop { background: #081e1a80; backdrop-filter: blur(10px); }
header, .other, .weather, .day { display: flex; align-items: center; justify-content: space-between; }
header button { border-radius: 99px; background: var(--sage); padding: 10px 18px; }
button:hover, .city-actions a:hover { filter: brightness(.92); }
.close { font: 24px/1 Arial; padding: 8px; width: 40px; }
.picker { padding: clamp(16px,3vw,28px); }
.picker h2 { font: 700 26px/1.35 var(--serif); }
.other { margin-top: 18px; gap: 14px; }
.other label { font-weight: 600; }
.other input {
  flex: 1;
  min-width: 0;
  background: var(--surface);
  border: 1px solid var(--stroke);
  border-radius: 12px;
  padding: 12px;
  font: inherit;
  color: var(--ink);
}
.other input:focus { outline: 2px solid var(--accent); outline-offset: 1px; }
.other button { background: var(--accent); color: var(--button-text); border-radius: 12px; padding: 12px 18px; }
.other button:focus-visible { outline-color: var(--accent); }
.picker [role=alert] { margin-top: 8px; color: var(--error); font-size: 14px; }
.choices { margin-top: 20px; display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.choices button { position: relative; overflow: hidden; border-radius: 16px; aspect-ratio: 1.87; background: #123c34; }
.choices img, .title img { width: 100%; height: 100%; object-fit: cover; transition: transform .5s; }
.choices button:hover img { transform: scale(1.04); }
.choices span {
  position: absolute;
  inset: auto 0 0;
  text-align: left;
  color: white;
  font: 600 24px/1.25 var(--serif);
  padding: 42px 18px 16px;
  background: linear-gradient(transparent, #041e1bbb);
}
.choices small { margin-left: 6px; font: 14px Inter, sans-serif; }
[data-city="Wuhan"], [data-city="Beijing"] { object-position: center top; }
.detail { width: min(94vw, 990px); }
article { position: relative; display: grid; grid-template-columns: 52% 48%; }
article header { position: absolute; inset: 15px 15px auto; z-index: 1; pointer-events: none; }
article header button { pointer-events: auto; background: var(--paper); font-size: 14px; }
article header .close { background: var(--sage); font-size: 24px; }
.title {
  position: relative;
  isolation: isolate;
  background: linear-gradient(145deg,#58716a,#103e36);
  color: #fffef9;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  justify-content: flex-end;
  padding: 90px clamp(20px,3vw,36px) 24px;
  overflow: hidden;
  min-height: 500px;
}
.title img, .title::after { position: absolute; inset: 0; z-index: -1; }
.title::after { content: ""; background: linear-gradient(transparent 25%, #041e1bde); }
.title h2 { font: 600 clamp(42px,5vw,65px)/1.22 var(--serif); margin: 8px 0 24px; }
.title h2 span { font: 300 .45em Inter, sans-serif; }
.city-actions { display:flex; flex-wrap:wrap; gap:10px; }
.city-actions a { background: #ffebc8; color: #103e36; padding: 11px 18px; border-radius: 99px; font-weight: 600; font-size:15px; }
.city-actions a + a { color:#fff; background:#0c231e7a; border:1px solid #fff9; }
.city-actions a:focus-visible { outline-color: #fff; }
footer { margin-top: 30px; font-size: 12px; }
footer a:hover, .source:hover { text-decoration: underline; }
.details { padding: 46px clamp(24px,3vw,38px) 30px; font-size: 15px; align-self: center; }
.details section + section { margin-top: 20px; padding-top: 20px; border-top: 1px solid var(--stroke); }
h3 { font: 700 19px/1.35 var(--serif); margin-bottom: 10px; }
p { line-height: 1.75; }
.food { margin-top: 8px; color: var(--muted); font-size: 14px; }
ol { list-style: none; }
li { display: inline; line-height: 2; }
li + li::before { content: " → "; padding: 0 5px; color: var(--accent); }
.weather { justify-content: flex-start; gap: 8px; font-size: 14px; }
strong { font-size: 36px; font-weight: 500; }
.sun { margin-left: auto; font-size: 12px; font-variant-numeric: tabular-nums; color: var(--muted); }
.day { padding: 4px 0; font-size: 14px; font-variant-numeric: tabular-nums; }
.day span { flex: 1; }
.day span:nth-child(2) { text-align: center; }
.day span:last-child { text-align: right; }
.source { display: inline-block; color: var(--muted); font-size: 12px; margin-top: 8px; }
.details button { color: var(--accent); text-decoration: underline; }
@media (max-width: 740px) {
  .choices { gap: 10px; }
  .choices button { aspect-ratio: 1.05; }
  .choices span { padding: 36px 10px 10px; font-size: 21px; }
  .choices small { display: block; margin: 4px 0 0; font-size: 13px; }
  .other { flex-wrap: wrap; gap: 9px; font-size: 14px; }
  .other label { width: 100%; }
  .other button { padding: 12px; }
  .other input { font-size: 16px; }
  article { display: block; }
  .title { min-height: clamp(290px,42svh,420px); padding-bottom: 18px; }
  .title h2 { font-size: clamp(34px,9vw,50px); margin: 5px 0 16px; }
  footer { margin-top: 16px; font-size: 11px; }
  .details { padding: 22px 20px; }
}
</style>
