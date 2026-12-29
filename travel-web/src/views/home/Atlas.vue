<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { http } from '../../services/http.js'
import { useTheme } from '../../composables/useTheme.js'
import { localAlbums, recommendations } from '../../features/planner/discovery.js'
import PlaceGuide from '../../features/planner/components/PlaceGuide.vue'
import GuideIcons from '../../features/planner/components/GuideIcons.vue'
import AtlasCover from './AtlasCover.vue'
import HomeBrand from './HomeBrand.vue'

const { dark, mode } = useTheme()
const route = useRoute()
const router = useRouter()
const albums = shallowRef([])
const loading = ref(true)
const failed = ref(false)
const city = computed(() => typeof route.query.city === 'string' ? route.query.city : '')
const keyword = ref(typeof route.query.q === 'string' ? route.query.q : '')
const lookup = ref(null)
const pageSize = 15
const limit = ref(pageSize)
const retry = ref(0)
const guide = ref(null)
const shelf = ref(null)
const tabs = ref(null)
const selected = computed(() => albums.value.find(row => row.id === route.query.spot))
const favorites = ['丽江古城','黄鹤楼','西湖','天坛公园','黄山风景区','外滩','漓江','故宫博物院','大熊猫繁育研究基地']
const priority = row => {
  const i = favorites.indexOf(row.place.name)
  return i < 0 ? row.points.length : 100 - i
}
async function load() {
  loading.value = true
  failed.value = false
  try {
    albums.value = (await localAlbums()).sort((a,b) => priority(b) - priority(a))
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}
onMounted(load)
const cities = computed(() => [...new Set(albums.value.map(a => a.place.city))].sort((a,b)=>a.localeCompare(b,'zh-CN')))
const shortcuts = computed(() => ['丽江','武汉','黄山','北京','杭州','上海','深圳','成都','桂林'].filter(c=>cities.value.includes(c)))
const covers = computed(() => [
  ['黄山风景区', '安徽', '55% 48%'],
  ['丽江古城', '云南', '50% 55%'],
  ['漓江', '广西', '52% 60%'],
  ['西湖', '浙江', '55% 57%']
].flatMap(([name, region, position]) => {
  // 精选图的展示名与知识库中的景区全称可能不同。跳转仍用实际相册 ID。
  const album = albums.value.find(row => row.place.name === name && row.place.file)
  return album ? [{ ...album, region, position }] : []
}))
const hasCover = computed(() => !city.value && covers.value.length > 0)
const search = computed(() => keyword.value.trim().toLowerCase())
function matchingPoint(a) {
  return search.value && a.points.find(name => name.toLowerCase().includes(search.value))
}
const matches = computed(() => albums.value.filter(a => {
  const q = search.value
  return !q || a.place.city === q.replace(/市$/,'') || a.id.toLowerCase().includes(q) ||
    (a.place.city+a.place.name).toLowerCase().includes(q) || matchingPoint(a)
}))
const filtered = computed(() => city.value ? matches.value.filter(a => a.place.city === city.value) : matches.value)
const switchingCity = ref(false)
async function choose(value, keepQuery = false) {
  switchingCity.value = true
  if (!keepQuery) keyword.value = ''
  try {
    await router.replace({ path:'/explore', query:{ city:value || undefined, q:keyword.value.trim() || undefined } })
    await nextTick()
    if (keepQuery) collection.value?.querySelector('.masthead')?.scrollIntoView()
    else window.scrollTo(0,0)
  } finally { switchingCity.value = false }
}
watch([city,search], () => { limit.value = pageSize })
// 保留检索条件，刷新后仍能定位到本次查询。城市切换由 choose 统一改写路由。
watch([keyword, switchingCity], ([value, switching]) => {
  const q = value.trim() || undefined
  if (switching || route.path !== '/explore' || route.query.spot || route.query.q === q) return
  router.replace({ path:'/explore', query:{ ...route.query, q } })
})
watch([city,loading], async () => {
  await nextTick()
  const active = tabs.value?.querySelector('[aria-pressed=true]')
  if (active) tabs.value.scrollLeft = active.offsetLeft - (tabs.value.clientWidth-active.offsetWidth)/2
}, {flush:'post'})

// 详情已由路由校验身份，列表页单独检查规划入口的登录状态。
const reader = ref('')
const loginHref = computed(() => router.resolve({path:'/login', query:{next:route.fullPath}}).href)
let sessionCheck
async function refreshReader() {
  sessionCheck?.abort()
  sessionCheck = new AbortController()
  const { signal } = sessionCheck
  try {
    const {status, data} = await http.get('/api/account/me', {signal})
    if (!signal.aborted) reader.value = status === 200 ? data?.username || '' : ''
  } catch {
    if (!signal.aborted) reader.value = ''
  }
}
const planLink = computed(() => {
  const destination = selected.value?.place.city || city.value
  const path = router.resolve({path:'/planner', query:destination ? {city:destination} : {}}).href
  return reader.value ? path : {path:'/login', query:{next:path}}
})
watch(() => route.meta.reader, username => {
  if (!username) return
  sessionCheck?.abort()
  reader.value = username
}, {immediate:true})
onMounted(() => { if (!reader.value) refreshReader() })
onMounted(() => window.addEventListener('focus', refreshReader))
onUnmounted(() => {
  sessionCheck?.abort()
  window.removeEventListener('focus', refreshReader)
})

const collection = ref(null)
function showResults() {
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  collection.value?.querySelector('.masthead')?.scrollIntoView({behavior:reduced?'instant':'smooth'})
}
function focusSearch() {
  lookup.value?.focus({preventScroll:true})
  showResults()
}
function shortcut(e) {
  if (guide.value || e.isComposing || e.defaultPrevented || e.altKey || e.metaKey || e.ctrlKey) return
  if (e.key !== '/' || e.target.closest('input,textarea,select,[contenteditable]')) return
  e.preventDefault()
  focusSearch()
}
onMounted(() => window.addEventListener('keydown', shortcut))
onUnmounted(() => window.removeEventListener('keydown', shortcut))
async function more() {
  const first = limit.value
  limit.value += pageSize
  await nextTick()
  shelf.value?.children[first]?.focus({preventScroll:true})
}
const shuffle = ref(null)
let origin = 'shelf'
let lastDraw = ''
function detailRoute(album) {
  return { path:'/explore', query:{ city:city.value || undefined, spot:album.id, q:search.value || undefined }, state:{ fromAtlas:true } }
}
function surprise() {
  const rows = filtered.value
  if (!rows.length || switchingCity.value) return
  const pool = rows.length > 1 ? rows.filter(row => row.id !== lastDraw) : rows
  const album = pool[Math.floor(Math.random() * pool.length)]
  origin = 'shuffle'
  lastDraw = album.id
  router.push(detailRoute(album))
}
let scrollTop = 0
function back() {
  if (window.history.state?.fromAtlas) router.back()
  else router.replace({path:'/explore', query:{city:city.value || undefined, q:keyword.value || undefined}})
}
watch([selected, retry], async ([album], [previous], cleanup) => {
  if (!album) {
    guide.value = null
    if (previous && route.path === '/explore') {
      await nextTick()
      window.scrollTo(0,scrollTop)
      const card = [...(shelf.value?.children || [])].find(el => el.dataset.id === previous.id)
      const trigger = origin === 'shuffle' ? shuffle.value
        : origin === 'cover' ? collection.value?.querySelector('.open-cover') : card
      trigger?.focus({preventScroll:true})
      origin = 'shelf'
    }
    return
  }
  if (!previous) scrollTop = window.scrollY
  let stale = false
  cleanup(() => { stale = true })
  guide.value = {place:album.place, items:[], loading:true}
  await nextTick()
  if (stale) return
  window.scrollTo(0,0)
  try {
    const items = await recommendations(album.place)
    if (!stale) guide.value = {place:album.place, items, match:matchingPoint(album)}
  } catch {
    if (!stale) guide.value = {place:album.place, items:[], error:true}
  }
})
</script>

<template>
  <div class="page atlas" :class="{dark}">
    <GuideIcons/>
    <header class="atlas-header" :class="{overlay:!guide && (hasCover || (loading && !city))}">
      <RouterLink to="/" aria-label="出逃计划首页"><HomeBrand/></RouterLink>
      <button class="theme" :aria-label="dark?'切换浅色':'切换深色'" @click="mode=dark?'light':'dark'">
        <svg class="ico" viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M12 3a9 9 0 1 1 0 18Z" fill="currentColor"/></svg>
      </button>
      <RouterLink :to="planLink" class="plan-link">规划行程<svg class="ico" aria-hidden="true"><use href="#desk-arrow"/></svg></RouterLink>
      <RouterLink to="/" class="home-link"><svg class="ico"><use href="#desk-arrow"/></svg>首页</RouterLink>
    </header>
    <main>
      <PlaceGuide v-if="guide" :key="selected.id" :guide="guide" :reader="reader"
                  :login-href="reader ? '' : loginHref" @login="router.push(loginHref)" @retry="retry++" @back="back"/>
      <div v-show="!guide" ref="collection" class="collection">
        <div v-if="loading && !city" class="cover-loading" aria-hidden="true"/>
        <AtlasCover v-if="hasCover" :slides="covers" @enter="origin='cover'"/>
        <div class="masthead">
          <div class="heading">
            <h1>实景图鉴</h1>
            <div v-if="filtered.length" class="summary" role="status">
              <i/>{{filtered.length}} 处景区 <span>·</span> {{filtered.reduce((sum,a)=>sum+a.points.length,0).toLocaleString()}} 个看点
            </div>
          </div>
          <button v-if="filtered.length>1" class="shuffle" ref="shuffle" :disabled="switchingCity" @click="surprise">
            <svg class="ico" viewBox="0 0 24 24" aria-hidden="true">
              <rect x="4" y="4" width="16" height="16" rx="4" transform="rotate(-14 12 12)"/>
              <path d="M7.8 9.5h.1m4 2.5h.2m4 2.5h.1" stroke-width="2.7"/>
            </svg>随心逛
          </button>
          <label class="lookup">
            <svg class="ico" viewBox="0 0 24 24"><circle cx="10.5" cy="10.5" r="7.5"/><path d="m16 16 5 5"/></svg>
            <input ref="lookup" v-model="keyword" type="search" enterkeyhint="search" autocomplete="off" aria-keyshortcuts="/" @keydown.enter="$event.target.blur();showResults()" maxlength="50" placeholder="搜索城市、景区或看点" aria-label="搜索城市、景区或看点">
            <kbd v-if="!keyword" aria-hidden="true">/</kbd>
          </label>
        </div>
        <div v-if="loading" class="atlas-loading" role="status"><span>正在打开图鉴…</span><i v-for="n in 6" :key="n"/></div>
        <p v-else-if="failed" class="status" role="alert">未能载入图鉴 <button @click="load">重试</button></p>
        <template v-else>
          <div class="filters">
            <nav ref="tabs" aria-label="按城市筛选">
              <button v-for="c in ['',...shortcuts]" :key="c" :aria-pressed="city===c" @click="choose(c)">{{c || '全部'}}</button>
            </nav>
            <label class="selector" :class="{active:city && !shortcuts.includes(city)}">
              {{city && !shortcuts.includes(city) ? city : '更多城市'}}
              <svg class="ico" viewBox="0 0 24 24"><path d="m6 9 6 6 6-6"/></svg>
              <select aria-label="选择城市" :value="city" @change="choose($event.target.value)">
                <option value="">全部城市</option>
                <option v-for="c in cities" :key="c" :value="c">{{c}}</option>
              </select>
            </label>
          </div>
          <div v-if="route.query.spot && !selected" class="status">这本相册暂未收录 <button @click="choose('')">浏览全部</button></div>
          <div v-if="!filtered.length" class="status empty" role="status">
            <h2>{{ city ? city+'暂无匹配景区' : '暂未找到匹配的实景' }}</h2>
            <p v-if="matches.length">其他城市有 {{ matches.length }} 处相关景区</p>
            <p v-else>试试城市、景区名，或景区里的看点。</p>
            <button v-if="matches.length" @click="choose('',true)">查看全国结果</button>
            <button v-else-if="keyword" @click="keyword='';focusSearch()">清空搜索</button>
            <button v-else @click="choose('')">查看全部</button>
          </div>
          <div ref="shelf" class="shelf" :inert="switchingCity" :class="{searching:!!search}">
            <TransitionGroup name="reveal" appear @leave="(_,done)=>done()">
            <RouterLink v-for="(a,i) in filtered.slice(0,limit)" :key="a.id" class="tile" @click="origin='shelf'" :data-id="a.id" :style="{'--delay': Math.min(i,5)*32+'ms'}"
              :to="detailRoute(a)">
              <img @load="$event.target.classList.add('ready')" :src="a.image" :style="{objectPosition:a.place.position}" :loading="i<3?'eager':'lazy'" alt="">
              <div class="caption">
                <span><svg class="ico"><use href="#desk-pin"/></svg>{{a.place.city}}<i/>{{a.points.length}} 处看点</span>
                <h2 :class="{long:a.place.name.length>10}">{{a.place.name}}</h2>
                <small v-if="matchingPoint(a)">{{matchingPoint(a)}}</small>
                <span v-else-if="a.points.length" class="peek" aria-hidden="true"><small>{{a.points.slice(0,3).join(' · ')}}</small></span>
              </div>
              <span class="arrow" aria-hidden="true"><svg class="ico"><use href="#desk-arrow"/></svg></span>
            </RouterLink>
            </TransitionGroup>
          </div>
          <button v-if="filtered.length>limit" class="more" @click="more">再看 {{ Math.min(pageSize,filtered.length-limit) }} 处 <svg class="ico"><use href="#desk-arrow"/></svg></button>
        </template>
      </div>
    </main>
  </div>
</template>
<style scoped>
.atlas{display:block;background:var(--paper);color:var(--ink);padding:0 var(--margin) 60px;--margin:max(5.5vw,(100vw - 1320px)/2);--forest:var(--accent);--sheet:var(--surface);--line:var(--stroke);--sub:var(--muted);--tint:var(--sage);--rail:var(--sage);--rust:var(--clay);--ease:cubic-bezier(.22,.72,.24,1)}
.atlas :deep(.ico){width:1em;height:1em;fill:none;stroke:currentColor;stroke-width:1.6;stroke-linecap:round;stroke-linejoin:round;flex:none}
.atlas-header,.home-link,.masthead,.masthead h1,.filters,.filters nav,.lookup,.selector,.summary,.tile,.tile span,.more{display:flex;align-items:center}
.atlas-header.overlay{position:absolute;z-index:2;inset:0 var(--margin) auto;color:white;border:none;text-shadow:0 1px 5px #06132366}
.atlas-header.overlay .theme:hover{background:#fff2}
.atlas-header.overlay :deep(.home-brand){filter:drop-shadow(0 1px 4px #10203038)}
.atlas-cover{margin-inline:calc(-1 * var(--margin))}
.atlas-header{height:78px;border-bottom:1px solid var(--line);gap:20px}
.atlas-header :deep(.home-brand){font-size:20px}
.plan-link,.home-link{display:flex;align-items:center;gap:6px;min-height:44px;font-size:14px}
.plan-link svg{transform:rotate(-45deg)}
.plan-link:hover,.home-link:hover{text-decoration:underline;text-underline-offset:6px}
.theme{margin-left:auto;font-size:20px;display:grid;place-items:center;width:36px;height:36px;border-radius:50%}
.theme:hover{background:var(--tint)}

.home-link svg{transform:rotate(180deg)}
main{container-type:inline-size}
main :deep(.guide){margin-top:24px}
.cover-loading{margin-inline:calc(-1 * var(--margin));height:clamp(366px,32vw,555px);background:linear-gradient(135deg,#617a87,#233c51)}
.shuffle{display:inline-flex;align-items:center;justify-content:center;gap:7px;color:var(--forest);min-height:42px;font-size:14px;white-space:nowrap}
.shuffle .ico{font-size:21px}
@media(prefers-reduced-motion:no-preference){
  .shuffle .ico{transition:transform .5s var(--ease)}
  .shuffle:hover .ico{transform:rotate(104deg)}
  .shuffle:active .ico{transform:scale(.8)}
  main :deep(.guide .cover){animation:develop .42s var(--ease)}
}
@media(max-width:830px){.cover-loading{height:386px}}
.masthead{justify-content:flex-end;gap:24px;padding-top:clamp(26px,2.4vw,40px)}
.heading{display:flex;align-items:center;gap:20px;margin-right:auto}
.masthead h1{font:700 clamp(30px,2.5vw,44px)/1.25 var(--serif);letter-spacing:.06em;gap:12px}
.lookup{gap:10px;color:var(--sub);width:min(100%,342px);border:1px solid var(--line);border-radius:25px;padding:0 17px;height:43px;background:var(--sheet)}
.lookup:focus-within,.selector:focus-within{outline:2px solid var(--forest)}
.lookup .ico{font-size:20px}
input{font:inherit;font-size:14px;background:none;color:var(--ink);border:none;outline:none;min-width:0;flex:1}
input::placeholder{color:var(--sub)}
.lookup kbd{font:14px system-ui;display:grid;place-items:center;width:23px;height:23px;border-radius:5px;border:1px solid var(--line)}
.lookup:focus-within kbd{display:none}
@media(hover:none){.lookup kbd{display:none}}
.filters{position:sticky;top:0;z-index:1;background:var(--paper);padding-block:8px;gap:10px;margin:12px 0 15px;justify-content:space-between;font-size:15px}
.filters nav{position:relative;overflow:auto;scrollbar-width:none;gap:5px;padding:3px}
.filters button,.selector{flex:none;padding:8px clamp(12px,1.25vw,21px);border-radius:50px}
.filters button:hover,.selector:hover{background:var(--tint)}
.filters button[aria-pressed=true],.selector.active{color:var(--paper);background:var(--ink)}
.selector{position:relative;gap:8px;border:1px solid var(--line)}
select{position:absolute;inset:0;width:100%;height:100%;opacity:0;cursor:pointer}
.summary{gap:9px;font-size:13px;letter-spacing:.04em;color:var(--sub);margin:3px 0 0}
.summary i,.tile i{height:1px;width:20px;background:currentColor;opacity:.55}
.shelf{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:clamp(14px,1.6vw,24px)}
.tile{scroll-margin-top:80px;align-items:flex-end;justify-content:space-between;gap:10px;position:relative;isolation:isolate;padding:clamp(16px,2vw,30px);border-radius:12px;overflow:hidden;min-height:clamp(225px,22cqw,302px);color:white;background:#293e4b}
.tile img,.tile:before{position:absolute;inset:0;width:100%;height:100%;z-index:-2;object-fit:cover;transition:transform .6s var(--ease)}
.tile:before{content:"";z-index:-1;background:linear-gradient(180deg,transparent 26%,#00132114 48%,#041420cf 100%)}
.tile .caption span{font-size:13px;letter-spacing:.05em;gap:7px}
.tile .caption span svg{font-size:15px}
.tile .caption{min-width:0}
.tile .caption .peek{display:none}
@media (hover:hover) and (min-width:741px){
  .tile .caption .peek{display:grid;grid-template-rows:0fr;opacity:0}
  .tile .peek small{min-height:0;overflow:hidden;white-space:nowrap;text-overflow:ellipsis;letter-spacing:.02em;margin:0}
  .tile:is(:hover,:focus-visible) .peek{grid-template-rows:1fr;opacity:1;margin-top:8px}
  .tile:is(:hover,:focus-visible):before{background:linear-gradient(transparent,#051729e6)}
}
.tile small{display:block;font-size:14px;margin-top:6px}
.tile h2{font:650 clamp(22px,2.35cqw,36px)/1.3 var(--serif);letter-spacing:.035em;margin-top:5px;overflow-wrap:anywhere;text-wrap:balance}
.tile h2.long{font-size:clamp(18px,1.75cqw,26px)}
.tile .arrow{overflow:hidden;flex:none;font-size:20px;padding:5px;filter:drop-shadow(0 1px 3px #0005)}
.tile .arrow svg{transform:rotate(-45deg)}
.tile:focus-visible{outline-color:var(--forest)}
/* Effect Atlas — smear-in-grid and rotating-arrow, adapted for sharp photos. */
@media (prefers-reduced-motion:no-preference){
  .shelf:not(.searching) .reveal-enter-active{animation:unfold .44s var(--ease) var(--delay) backwards}
  .filters button,.selector{transition:background-color .18s,color .18s}
  .tile .caption{transition:transform .4s var(--ease)}
  .tile .peek{transition:grid-template-rows .35s var(--ease),opacity .36s,margin-top .35s var(--ease)}
  .home-link svg{transition:translate .3s var(--ease)}
  .home-link:is(:hover,:focus-visible) svg{translate:-4px 0}
}
@keyframes unfold{
  from{clip-path:inset(32% 0 round 12px);opacity:.25}
  to{clip-path:inset(0 round 12px);opacity:1}
}
@keyframes turn-in{
  0%{transform:rotate(-45deg)}
  36%{transform:translate(145%,-145%) rotate(-45deg);opacity:0}
  37%{transform:translate(-120%,120%) rotate(-110deg);opacity:0}
  100%{transform:rotate(-45deg);opacity:1}
}
@media (hover:hover) and (prefers-reduced-motion:no-preference){
  .tile:is(:hover,:focus-visible) img{transform:scale(1.04)}
  .tile:is(:hover,:focus-visible) .caption{transform:translateY(-4px)}
  .tile:is(:hover,:focus-visible) .arrow svg{animation:turn-in .52s var(--ease)}
}

.more{gap:10px;padding:11px 25px;margin:32px auto 0;border:1px solid var(--line);border-radius:30px;font-size:14px}
.more svg{transform:rotate(90deg)}
.more:hover{background:var(--sage)}
.status{margin:70px auto;text-align:center;color:var(--sub)}
.empty h2{font:600 22px var(--serif);color:var(--ink)}
.empty p{font-size:14px;margin:12px 0}
.status.empty button{margin:0;padding:10px 18px;background:var(--tint);border-radius:24px;text-decoration:none}
.status button{margin-left:10px;color:var(--forest);text-decoration:underline}
@container(max-width:899px){
  .shelf{grid-template-columns:repeat(2,minmax(0,1fr))}
}
@media(max-width:920px){
  .lookup{width:min(32%,285px)}
  .heading{gap:10px}
  .masthead{gap:14px}
}
@media(max-width:740px){
  .atlas{--margin:18px}
  .atlas-header{height:62px;gap:10px}
  .plan-link,.home-link{font-size:13px;gap:4px}
  .atlas-header :deep(.home-brand){font-size:17px}
  main :deep(.guide){margin-top:14px}
  .masthead{flex-wrap:wrap;justify-content:space-between;gap:9px}
  .heading{gap:10px}
  .shuffle{font-size:13px;gap:4px}
  .heading h1{font-size:clamp(21px,6.5vw,26px);flex:none}
  .summary{white-space:nowrap}
  .shuffle .ico{font-size:19px}
  .lookup{width:100%;height:43px}
  input{font-size:16px}
  .filters{font-size:14px;gap:5px;margin:4px 0 7px}
  .filters nav{gap:0}
  .selector{gap:4px;padding-inline:10px;max-width:42%;overflow-wrap:anywhere}
  .summary{gap:6px;font-size:12px}
  .summary i{width:10px}
  .shelf{gap:12px}
  .tile{min-height:55cqw;padding:14px;border-radius:13px}
  .tile .caption span{gap:4px;font-size:11px;letter-spacing:0}
  .tile .caption span svg{display:none}
  .tile h2,.tile h2.long{font-size:clamp(17px,4.5cqw,22px)}
  .tile .arrow{display:none}
  .tile:only-child{grid-column:1/-1;min-height:clamp(195px,65cqw,300px);padding:20px}
  .tile:only-child h2{font-size:clamp(22px,6cqw,28px)}
  .tile:only-child .arrow{display:block}
  .tile:only-child:before{background:linear-gradient(transparent 15%,#041420df)}
}
@media(max-width:405px){
  .heading{flex-direction:column;align-items:flex-start;gap:0}
  .heading .summary i{display:none}
  .masthead{gap:13px}
}
.page.atlas{--forest:light-dark(#28536a,#aad8ee);--tint:light-dark(#eaf0f3,#293f4e);--ink:light-dark(#18222b,#f5f5f2);--paper:light-dark(#fafaf8,#11171d);--sheet:light-dark(#fff,#182029);--line:light-dark(#e4e5e3,#303b45);--sub:light-dark(#606b74,#a9b6bf)}
.atlas-loading{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,300px),1fr));gap:18px;margin-top:26px}
.atlas-loading span{grid-column:1/-1;font-size:13px;color:var(--sub)}
.atlas-loading i{background:var(--tint);aspect-ratio:1.55;border-radius:12px}
@media(prefers-reduced-motion:no-preference){
 .atlas-loading i{animation:develop .85s infinite alternate}
 .tile img.ready{animation:develop .38s ease-out}
 @keyframes develop{from{opacity:.28}}
}
</style>
