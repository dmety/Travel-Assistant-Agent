<script setup>
import { ref, shallowRef, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { plannerUi as ui, navigate, notify } from '../../../stores/planner.js'
import { request } from '../../../services/http.js'
import { useTheme } from '../../../composables/useTheme.js'
import { recommendPlace, send } from '../actions.js'
import { highlights, ideas, findSpots, guideKey, localAlbums, scenicImage, shortCity } from '../discovery.js'
import { suggestAlbums } from '../albumSearch.js'
import { useLocalAlbums } from '../useLocalAlbums.js'
import HomeBrand from '../../../views/home/HomeBrand.vue'
import AccountMenu from '../../../components/AccountMenu.vue'
import QuickTripDays from './QuickTripDays.vue'
import ConversationPanel from './ConversationPanel.vue'
import MapStage from './MapStage.vue'
import DayStrip from './DayStrip.vue'
import PlaceGuide from './PlaceGuide.vue'
import GuideIcons from './GuideIcons.vue'
import TripOverview from './TripOverview.vue'

const { dark, cycle, mode } = useTheme()
const planning=computed(()=>ui.activeView==='plan')
const toolName=computed(()=>ui.activeView==='trips'?'我的行程':tools.find(([id])=>id===ui.activeView)?.[1])
const tools = [['ticket','票务查询','ticket'],['food','当地美食','bowl'],['collab','同行协作','collab'],['kb','景点知识库','search']]
const tags = [...new Set(highlights.map(s => s.tag))]
const toolMenu = ref()
function closeTools(){ if(toolMenu.value) toolMenu.value.open=false }
const shortcutKey = /Mac|iPhone|iPad/.test(navigator.platform) ? '⌘ K' : 'Ctrl K'
const wide=ref(false)
watch(()=>[ui.board,ui.activeView],()=>{wide.value=false;ui.collapsed=false})
function toggleWide() {
  wide.value=!wide.value
  ui.collapsed=wide.value
  rail.value=false
  ui.chatOpen=false
}
const rail = ref(false), list = ref(false), search = ref(''), field = ref(), scroll = ref()
const tag = ref(''), found = ref([]), pending = ref(false), error = ref(''), retry = ref(0)
const wishes = ref([]), broken = ref(new Set())
const key = p => p.city + '·' + p.name
const storageKey = computed(() => 'travel.wishes.' + ui.user)
const syncing = ref(false), synced = ref(false)
const restore = p => highlights.find(h=>key(h)===key(p)) || {...p,file:null,image:scenicImage(p.image)}
function saveWish({city,name,tag,description,image}) {
  return request('/api/wishes',{method:'PUT',body:{city,name,tag,description,image:scenicImage(image)}})
}
async function loadWishes() {
  const k=storageKey.value
  if (ui.user==='加载中' || syncing.value) return
  syncing.value=true
  try {
    const old=JSON.parse(localStorage.getItem(k) || '[]')
    if (Array.isArray(old) && old.length) {
      wishes.value=old.filter(p=>p?.city && p.name).map(restore)
      for (const p of [...wishes.value].reverse()) await saveWish(p)
    }
    const rows=await request('/api/wishes')
    if (k!==storageKey.value || !Array.isArray(rows)) return
    wishes.value=rows.map(restore)
    synced.value=true
    if (old?.length) localStorage.removeItem(k)
  } catch { notify('收藏同步失败，可在「想去的地方」重试') }
  finally { syncing.value=false }
}
watch(storageKey,()=>{ wishes.value=[]; synced.value=false; loadWishes() },{immediate:true})
const updating = ref('')
const saved = p => wishes.value.some(s=>key(s)===key(p))
async function star(p) {
  if (syncing.value) return
  if (!synced.value) { await loadWishes(); if (!synced.value) return }
  syncing.value=true
  updating.value=key(p)
  try {
    if (saved(p)) {
      await request('/api/wishes?'+new URLSearchParams({city:p.city,name:p.name}),{method:'DELETE'})
      wishes.value=wishes.value.filter(s=>key(s)!==key(p))
      notify('已取消收藏 · '+p.name)
    } else {
      await saveWish(p)
      wishes.value.unshift(p)
      notify('已加入想去的地方 · '+p.name)
    }
  } catch { synced.value=false; notify('收藏更新失败，请重试') }
  finally { syncing.value=false; updating.value='' }
}
const title = computed(()=>({
  popular:'景点精选', wish:'想去的地方', city:ui.browseCity+'精选',
  search:'搜索「'+ui.browseCity+'」', ideas:'周末去哪儿', draft:(ui.draftCity || '')+'旅行计划', map:'行程地图'
})[ui.board])
const batchSize = 12
const shown = ref(batchSize)
const wishCity = ref('')
const wishCities = computed(()=>[...new Set(wishes.value.map(p=>p.city))])
watch(wishCities, cities=>{ if (!cities.includes(wishCity.value)) wishCity.value='' })
const wishList = computed(()=>wishCity.value ? wishes.value.filter(p=>p.city===wishCity.value) : wishes.value)
const gallery = computed(()=>{
  const all = ui.board==='popular' ? highlights : ui.board==='wish' ? wishList.value : found.value.slice(0,shown.value)
  if(tag.value) return all.filter(p=>p.tag===tag.value)
  return ui.board==='popular' ? [...all.slice(1),all[0]] : all
})
const isGallery = computed(()=>['popular','city','search','wish'].includes(ui.board))
const {album, picture, widePicture, count} = useLocalAlbums(() => planning.value && isGallery.value ? gallery.value : [])
// 同名景点沿用原来的结果位置，只在同名组内优先展示有实景看点的条目。
const spots = computed(() => {
  const places = gallery.value
  if (ui.board !== 'search' || !places.every(p => album(p))) return places
  const result = [...places]
  const groups = new Map()
  places.forEach((place, index) => {
    if (!groups.has(place.name)) groups.set(place.name, [])
    groups.get(place.name).push(index)
  })
  for (const indices of groups.values()) {
    if (indices.length < 2) continue
    const ranked = indices.map(i => places[i]).sort((a, b) => count(b) - count(a))
    indices.forEach((index, i) => { result[index] = ranked[i] })
  }
  return result
})
const cityView = computed(()=>ui.board==='city' ||
  (ui.board==='search' && found.value.length && found.value.every(p=>p.city===ui.browseCity)))
const daysOpen = ref(false)
const daysToggle = ref()
watch(() => [ui.board,ui.activeView,ui.browseCity], () => { daysOpen.value=false })
function closeDays() {
  daysOpen.value=false
  daysToggle.value?.focus()
}
const frame = ref(0)
const sceneLabels = {黄山:'HUANGSHAN',杭州:'HANGZHOU',丽江:'LIJIANG',桂林:'GUILIN',
  武汉:'WUHAN',北京:'BEIJING',上海:'SHANGHAI',成都:'CHENGDU',深圳:'SHENZHEN'}
watch(()=>[ui.board,ui.browseCity,tag.value,ui.draftCity],()=>{ frame.value=0 })
const scenes = computed(()=>{
  if (!planning.value) return []
  const featured = ui.board==='popular' && !tag.value
  const pool = featured ? highlights.filter(p=>['黄山','杭州','丽江','桂林'].includes(p.city))
    : ui.board==='popular' || cityView.value ? spots.value : []
  return pool.filter(p=>widePicture(p) && !broken.value.has(picture(p))).slice(0,5)
})
const scene = computed(()=>scenes.value[frame.value] || scenes.value[0])
// 封面正展示同一景点时，卡片换用里面的一个横向实景。
const alternate = computed(() => {
  const p = scene.value
  if (!p || list.value) return
  return album(p)?.find(x => x.name && x.image !== picture(p) &&
    x.width >= 960 && x.width >= x.height * 1.2 && !broken.value.has(x.image))
})
function cardPicture(p) {
  return p === scene.value && alternate.value ? alternate.value.image : picture(p)
}
function pointNames(p) {
  return album(p)?.filter(x=>x.name).slice(0,3).map(x=>x.name).join(' · ')
}
function turn(step) {
  frame.value=(scenes.value.indexOf(scene.value)+step+scenes.value.length)%scenes.value.length
}
let touchStart
function beginSwipe(event) {
  touchStart = event.touches.length === 1 ? event.touches[0] : null
}
function endSwipe(event) {
  const start = touchStart
  touchStart = null
  if (!start || scenes.value.length < 2 || event.touches.length) return
  const end = event.changedTouches[0]
  const dx = end.clientX - start.clientX
  if (Math.abs(dx) < Math.max(48, Math.abs(end.clientY - start.clientY) * 1.5)) return
  if (event.cancelable) event.preventDefault()
  turn(dx < 0 ? 1 : -1)
}
const guidePanel = ref()
function visitRecommendation(place) {
  if (ui.board==='guide' || !planning.value) return recommendPlace(place)
  explore(place)
}
function previewPoint(point) {
  ui.chatOpen=false
  guidePanel.value?.enlarge(point)
}
const suggestions = ref(false)
const catalog = shallowRef([])
let catalogRequest
async function loadCatalog() {
  if (!catalogRequest) catalogRequest = localAlbums().catch(() => {
    catalogRequest = null
    return []
  })
  catalog.value = await catalogRequest
  return catalog.value
}
watch(suggestions, open => { if (open && !catalog.value.length) loadCatalog() })
const results = computed(() => suggestions.value ? suggestAlbums(catalog.value, search.value) : [])
const showOptions = computed(() => suggestions.value && (!search.value.trim() || results.value.length > 0))
function openResult({album,point}) {
  suggestions.value = false
  rail.value = false
  field.value?.blur()
  search.value = ''
  if (ui.board === 'guide' || !planning.value) return recommendPlace(album.place,point)
  explore(album.place,false,point)
}
function submitSearch() {
  const first = results.value[0]
  if (first?.point?.toLowerCase() === search.value.trim().toLowerCase()) return openResult(first)
  browse(search.value,true)
}
function dismissSearch(event) {
  if (!suggestions.value) return
  event.stopPropagation()
  field.value.focus()
  suggestions.value = false
}
function moveFocus(event) {
  if (event.isComposing || !['ArrowDown','ArrowUp'].includes(event.key)) return
  const options = [...event.currentTarget.querySelectorAll('.quick-cities button')]
  if (!options.length) return
  event.preventDefault()
  const items = [field.value,...options]
  const step = event.key === 'ArrowDown' ? 1 : -1
  items[(items.indexOf(event.target)+step+items.length)%items.length].focus()
}
const cities = [...new Set(highlights.map(p => p.city))]
function suggest(city) {
  search.value = ''
  browse(city)
}
function show(board, category='') {
  navigate('plan')
  ui.board=board; ui.chatOpen=false; rail.value=false; tag.value=category
  scroll.value?.scrollTo(0,0)
}
function browse(q, byName=false) {
  if (!shortCity(q)) return
  suggestions.value=false
  field.value?.blur()
  ui.browseCity=shortCity(q)
  show(byName?'search':'city')
}
let lastGallery, restoring=false
// 城市页把有内部实景的景区排在前面，同时保留原检索结果和收藏所需的字段。
async function cityPlaces(city, results) {
  if (results.some(p=>p.city!==city)) return results
  const albums = await loadCatalog()
  const originals = new Map(results.map(p=>[guideKey(p),p]))
  const verified = albums.filter(a=>a.place.city===city)
    .sort((a,b)=>Number(!!b.place.file)-Number(!!a.place.file) || b.points.length-a.points.length)
  if (!verified.length) return results
  const places = verified.map(({id,place})=>{
    const original = originals.get(id)
    originals.delete(id)
    return original || {...place,tag:'景区',description:''}
  })
  return places.concat([...originals.values()])
}
watch(()=>[ui.board,ui.browseCity,retry.value], async ([board,city],_,cleanup)=>{
  let stale=false
  cleanup(()=>{ stale=true })
  scroll.value?.scrollTo(0,0)
  if(board!=='popular') tag.value=''
  error.value=''; pending.value=false
  if (!['city','search'].includes(board) || !city) return
  // 返回卡片时沿用原列表及位置。
  if (restoring && found.value.length && !lastGallery.pending) return
  shown.value=batchSize
  found.value=highlights.filter(p=>p.city===city || (board==='search' && p.name.includes(city)))
  pending.value=true
  try {
    const results=await findSpots(city, board==='search')
    if (stale) return
    const places=await cityPlaces(city,results)
    if (!stale) found.value=places
  } catch { if (!stale) error.value='景点库暂时无法连接' }
  finally { if (!stale) pending.value=false }
},{immediate:true})
// 仅在切换期间给当前照片命名，避免其他卡片或地图参与快照。
let moving
function changeDesk(update, photo) {
  if (!document.startViewTransition || matchMedia('(prefers-reduced-motion: reduce)').matches) return update()
  const pane = scroll.value
  const mark = () => {
    const target = photo && pane.querySelector('.guide .cover > img, ' + photo + ' > img')
    if (target?.complete && target.naturalWidth) target.classList.add('trip-moving')
    return target
  }
  moving?.skipTransition()
  pane.querySelectorAll('.trip-moving').forEach(node => node.classList.remove('trip-moving'))
  pane.style.viewTransitionName = 'trip-pane'
  const before = mark()
  let after
  const transition = document.startViewTransition(async () => {
    await update()
    await nextTick()
    after = mark()
  })
  moving = transition
  transition.finished.finally(() => {
    if (moving !== transition) return
    moving = null
    pane.style.viewTransitionName = ''
    before?.classList.remove('trip-moving')
    after?.classList.remove('trip-moving')
  })
}
function explore(p, hero=false, point) {
  lastGallery = {board:ui.board, city:ui.browseCity, tag:tag.value, top:scroll.value.scrollTop, frame:frame.value, pending:pending.value || !!error.value, key:key(p)}
  rail.value=false
  lastGallery.photo = hero ? '.journey' : `[data-place="${CSS.escape(key(p))}"] .place-frame`
  changeDesk(() => { recommendPlace(p, point) }, lastGallery.photo)
}
async function backToGallery() {
  if (ui.guide.fromKb) {
    ui.board = ui.guide.back
    navigate('kb')
    return
  }
  const previous = lastGallery
  const back = ui.guide.back
  if (!previous || previous.key !== key(ui.guide.place) || previous.board !== back) {
    lastGallery = null
    show(back)
    return
  }
  restoring = previous.city === ui.browseCity
  show(back, previous.tag)
  await nextTick()
  restoring = false
  frame.value = previous.frame
  scroll.value.scrollTo(0,previous.top)
  lastGallery = null
}
function ask(text) {
  ui.chatOpen=true
  send(text)
}
function planWishes() {
  const selected=[]
  for (const place of wishList.value) {
    if (selected.join('、').length + key(place).length > 260) break
    selected.push(key(place))
  }
  if (selected.length < wishList.value.length) notify('消息长度有限，本次选取最近收藏的 '+selected.length+' 处景点')
  ask('请根据这些想去的地方推荐合适的行程：'+selected.join('、'))
}
function shortcut(e) {
  if (ui.saveOpen || ui.drawer) return
  if (document.querySelector('.guide dialog[open]')) return
  if (e.key==='Escape' && daysOpen.value && !ui.chatOpen && !rail.value) return closeDays()
  if (e.key==='Escape') { suggestions.value=false; if(wide.value) toggleWide(); rail.value=false; ui.chatOpen=false }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase()==='k') {
    e.preventDefault(); rail.value=window.innerWidth<=1040; ui.chatOpen=false
    nextTick(()=>{field.value?.focus(); suggestions.value=true})
  }
}
onMounted(()=>window.addEventListener('keydown',shortcut))
onUnmounted(()=>window.removeEventListener('keydown',shortcut))
</script>

<template>
<section id="viewPlan" class="view desk" :class="{'wide-map':wide}" aria-label="行程工作台">
  <GuideIcons/>
  <button v-if="rail" class="desk-shade" tabindex="-1" aria-label="关闭导航" @click="rail=false"></button>
  <aside class="desk-rail" :class="{opened:rail, suggesting:showOptions}">
    <button v-if="rail" class="rail-close" aria-label="收起导航" @click="rail=false">
      <svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M6 18 18 6"/></svg>
    </button>
    <RouterLink class="desk-logo" to="/" aria-label="返回出逃计划首页"><HomeBrand/></RouterLink>
    <form class="desk-search" @submit.prevent="submitSearch" @keydown="moveFocus" @keydown.esc="dismissSearch" @focusout="!$event.currentTarget.contains($event.relatedTarget) && (suggestions=false)">
      <svg class="ico"><use href="#i-search"/></svg>
      <input ref="field" v-model="search" type="search" enterkeyhint="search" maxlength="64" @input="suggestions=true" @focus="suggestions=true" @click="suggestions=true" :aria-controls="showOptions ? 'quick-cities' : undefined" autocomplete="off" placeholder="搜索城市或景点" aria-label="搜索城市或景点">
      <button v-if="search.trim()" class="search-go" aria-label="提交搜索"><svg class="ico"><use href="#desk-arrow"/></svg></button><kbd v-else>{{shortcutKey}}</kbd>
      <div v-if="suggestions && !search.trim()" id="quick-cities" class="quick-cities">
        <button v-for="city in cities" :key="city" type="button" @mousedown.prevent @click="suggest(city)">{{city}}</button>
      </div>
      <div v-else-if="results.length" id="quick-cities" class="quick-cities place-results" role="group" aria-label="匹配的景区和看点">
        <button v-for="item in results" :key="item.album.id" type="button"
          @mousedown.prevent @click="openResult(item)">
          <img v-if="item.album.image" :src="item.album.image" alt="">
          <span><strong>{{ item.point || item.album.place.name }}</strong>
            <small>{{ item.album.place.city }} · {{ item.point ? item.album.place.name : item.album.points.length+' 处看点' }}</small>
          </span>
          <svg class="ico" aria-hidden="true"><use href="#desk-arrow"/></svg>
        </button>
      </div>
    </form>
    <nav aria-label="旅行索引" @keydown.esc="closeTools">
      <div class="rail-route">
      <button :class="{active:planning && ui.board==='popular' && !tag}" @click="show('popular')"><svg class="ico"><use href="#desk-grid"/></svg>发现灵感</button>
      <button :class="{active:planning && ui.board==='wish'}" @click="show('wish')"><svg class="ico"><use href="#desk-star"/></svg>想去的地方<small v-if="wishes.length">{{ wishes.length }}</small></button>
      <button v-if="ui.draft" :class="{active:planning && ui.board==='draft'}" @click="show('draft')"><svg class="ico"><use href="#i-route"/></svg>当前计划</button>
      <button :class="{active:ui.activeView==='trips'}" @click="rail=false;navigate('trips')"><svg class="ico"><use href="#i-calendar"/></svg>我的行程</button>
      <button :class="{active:planning && ui.board==='map'}" @click="show('map')"><svg class="ico"><use href="#i-map"/></svg>行程地图</button>
      </div>
      <h3>旅行主题</h3>
      <div class="rail-scenes">
      <button v-for="t in tags" :key="t" :aria-pressed="planning && tag===t" :class="{active:planning && tag===t}" @click="show('popular',t===tag?'':t)">
        <svg viewBox="0 0 88 44" aria-hidden="true" fill="none" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round" stroke-width="1.35">
          <g v-if="t==='山水自然'">
            <circle cx="61" cy="13" r="8" fill="#ce6547" stroke="none"/>
            <path fill="currentColor" opacity=".18" stroke="none" d="M2 36 23 13 31 22 43 5 73 36Z"/>
            <path d="m3 35 12-6 9-9 5 3L43 5l8 13 4-2 12 13 17 6M43 6l-4 14-7 5-6 7M13 36h43m-15 4h26m-5-4h14M9 10q4 0 6 4 1-4 6-5"/>
          </g>
          <g v-else-if="t==='历史人文'">
            <path fill="currentColor" opacity=".16" d="M15 37V24h58v13Z"/>
            <path d="M5 39h78M13 36h62M20 35V24m48 11V24M44 3v5M27 15v4m34-4v4M31 25v10m26-10v10M40 35v-8h8v8"/>
            <path fill="#bd734d" d="M44 7q-13 9-24 5l6 4h36l6-4Q57 16 44 7ZM28 18q-10 5-19 2l8 5h54l8-5q-9 3-19-2Z"/>
            <path d="M34 36h20l4 3H30Z"/>
          </g>
          <g v-else-if="t==='古城街巷'">
            <path fill="currentColor" opacity=".14" d="M6 34V15L22 7l15 12v15Zm46 0V19l16-9 13 6v18Z"/>
            <path d="M4 36h80M3 16l17-9 15 10 5-1M7 15v20m23-20v20M14 35V22h9v13m13-14 8-6 7 5m-3 1 18-12 18 9M55 18v17m22-20v20M63 35V23h8v12M39 28h7m-4 0L31 41m15-13 12 13m-22-5h14"/>
            <path stroke="#bd5438" stroke-width="4" d="M34 21v4m17-1v4"/>
          </g>
          <g v-else>
            <circle fill="#d99054" stroke="none" cx="27" cy="19" r="10"/>
            <path fill="currentColor" opacity=".17" d="M5 35V23h10v6h18V18h7v17Zm52 0V12h8v12h9v-5h6v16Z"/>
            <path d="M3 35h82M9 35V24h8v11m7 0v-6h10V18h5v17m4 0 5-14-1-6 3-12 3 12-1 6 4 14m5 0V11l6-3v27m5 0V22h7v13M18 39h32m8 0h12"/>
          </g>
        </svg>{{ t }}
      </button>
      </div>
      <details ref="toolMenu" class="tool-menu" @focusout="!$event.currentTarget.contains($event.relatedTarget) && closeTools()">
        <summary>{{ tools.find(([id])=>id===ui.activeView)?.[1] || '出行工具' }}</summary>
        <div><RouterLink class="atlas-shortcut" to="/explore"><svg class="ico"><use href="#desk-album"/></svg>实景图鉴 ↗</RouterLink>
          <button v-for="[id,label,icon] in tools" :key="id" :class="{active:ui.activeView===id}" @click="closeTools();rail=false;navigate(id)"><svg class="ico"><use :href="'#i-'+icon"/></svg>{{ label }}</button></div>
      </details>
    </nav>
    <footer><AccountMenu :username="ui.user==='加载中'?'':ui.user">
      <template #avatar><svg class="ico profile" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="8" r="4"/><path d="M4 21C5 13 19 13 20 21"/></svg></template>
    </AccountMenu><span>{{ ui.user }}</span>
      <button title="切换外观" :aria-label="'切换外观，当前'+mode" @click="cycle"><svg class="ico"><use :href="dark?'#i-sun':'#i-moon'"/></svg></button>
      <RouterLink to="/settings" aria-label="设置" title="设置"><svg class="ico" viewBox="0 0 24 24"><path d="M3 7h4m4 0h10M3 17h10m4 0h4"/><circle cx="9" cy="7" r="2.4"/><circle cx="15" cy="17" r="2.4"/></svg></RouterLink>
    </footer>
  </aside>

  <section class="desk-main">
    <header class="desk-bar">
      <button class="desk-menu" @click="rail=true" aria-label="打开导航"><svg class="ico"><use href="#i-list"/></svg></button>
      <button @click="show('popular')"><svg class="ico"><use href="#i-map"/></svg>行程工作台</button><span>/</span>
      <b>{{ toolName || ({guide:ui.guide?.place.name,popular:'发现灵感',search:'搜索结果',city:ui.browseCity,wish:'我的收藏',draft:'当前计划',map:'行程地图',ideas:'旅行提案'})[ui.board] }}</b>
      <button class="mobile-search" aria-label="搜索目的地" @click="rail=true;nextTick(()=>field.focus())"><svg class="ico"><use href="#i-search"/></svg></button>
      <button class="chat-switch" @click="ui.chatOpen=true"><svg class="ico"><use href="#i-ai"/></svg>问 AI</button>
    </header>
    <nav v-if="tools.some(([id])=>id===ui.activeView)" class="tool-tabs" aria-label="切换出行工具">
      <button v-for="[id,label,icon] in tools" :key="id" :aria-current="ui.activeView===id?'page':undefined"
        @click="ui.activeView!==id && navigate(id)">
        <svg class="ico" aria-hidden="true"><use :href="'#i-'+icon"/></svg>{{label}}
      </button>
    </nav>
    <div v-show="!planning" class="desk-tools"><slot/></div>
    <div v-show="planning" ref="scroll" class="desk-content" :class="{mapping:ui.board==='map'}">
      <section v-if="scene" class="journey" aria-label="目的地风景" @keydown.left.prevent="turn(-1)" @keydown.right.prevent="turn(1)">
        <Transition name="landscape">
        <img :key="picture(scene)" :src="picture(scene)" alt="" :style="{objectPosition:scene.position}"
          @error="broken.add($event.target.getAttribute('src'))">
        </Transition>
        <button class="scene-link" @touchstart.passive="beginSwipe" @touchend="endSwipe"
          @click="ui.board==='popular'?changeDesk(()=>browse(scene.city)):explore(scene,true)">
          <span :key="key(scene)" class="scene-copy" aria-live="polite">
          <span class="scene-kicker">{{ ui.board==='popular' ? tag || '目的地精选' : scene.city }} <i/> {{ ui.board==='popular' ? sceneLabels[scene.city] : scene.tag }}</span>
          <span class="scene-title"><strong>{{ ui.board==='popular'?scene.city:scene.name }}</strong></span>
          <span v-if="scene.file" class="scene-caption">{{ scene.description }}</span>
          <span class="scene-go">{{ ui.board==='popular'?'探索'+scene.city:'查看景点' }}<svg class="ico"><use href="#desk-arrow"/></svg></span>
          </span>
        </button>
        <div v-if="scenes.length>1" class="scene-nav">
          <span class="frame-no" aria-hidden="true">{{ String(scenes.indexOf(scene)+1).padStart(2,'0') }}</span>
          <button class="scene-step" aria-label="上一张风景" @click="turn(-1)"><svg class="ico"><use href="#desk-arrow"/></svg></button>
          <button v-for="(p,index) in scenes" :key="key(p)" :aria-label="'切换到'+(ui.board==='popular'?p.city:p.name)" :aria-pressed="scene===p" @click="frame=index">
            <span aria-hidden="true"/>
          </button>
          <span class="frame-total" aria-hidden="true">{{ String(scenes.length).padStart(2,'0') }}</span>
          <button class="scene-step" aria-label="下一张风景" @click="turn(1)"><svg class="ico"><use href="#desk-arrow"/></svg></button>
        </div>
      </section>
      <div v-if="!['draft','guide'].includes(ui.board)" class="desk-heading">
        <div><h1>{{ cityView ? ui.browseCity+' · 景点精选' : title }}</h1>
          <p v-if="ui.board==='wish' && synced && wishes.length">{{wishCities.length}} 座城市 · {{wishes.length}} 处收藏</p>
          <p v-if="ui.board==='wish' && !synced">{{syncing?'同步中':'未同步'}}</p>
          <button v-if="ui.board==='wish' && !syncing && !synced" @click="loadWishes">重试同步</button>

        </div>
        <nav v-if="ui.board==='popular'" class="theme-line" aria-label="按主题筛选">
          <button v-for="t in ['',...tags]" :key="t" :aria-pressed="tag===t" @click="tag=t">{{ t || '全部' }}</button>
        </nav>
        <div v-if="ui.board==='map'" class="map-options">
          <button v-if="ui.draft" class="desk-flat" @click="ui.collapsed=!ui.collapsed">{{ui.collapsed?'展开行程':'收起行程'}}</button>
          <button class="desk-flat" @click="toggleWide">{{wide?'退出大图':'放大地图'}}</button>
          <button class="desk-flat" @click="show(ui.draft?'draft':'popular')">返回{{ ui.draft?'计划':'发现' }}</button>
        </div>
        <button v-else-if="cityView" ref="daysToggle" class="desk-red" :aria-expanded="daysOpen"
          aria-controls="city-days" @click="daysOpen=!daysOpen">
          {{daysOpen?'收起':'规划行程'}}
          <svg class="days-chevron" width="14" height="14" viewBox="0 0 16 16" aria-hidden="true"><path d="m3 6 5 5 5-5" fill="none" stroke="currentColor" stroke-width="1.5"/></svg>
        </button>
        <button v-else-if="ui.board==='ideas'" class="desk-flat" @click="show('popular')">全国精选</button>
        <button v-else-if="ui.board==='wish' && !wishes.length" class="pick-idea" @click="show('popular')">发现灵感 ↗</button>
        <button v-else-if="ui.board==='wish' && wishes.length" class="desk-red" :disabled="ui.busy" @click="planWishes">规划{{wishCity || '收藏'}}行程 ↗</button>
        <button v-else class="pick-idea" @click="show('ideas')"><svg class="ico"><use href="#i-ai"/></svg>周末去哪儿</button>
        <div v-if="isGallery" class="desk-options">
          <button v-if="ui.board!=='popular'" class="all-places" @click="show('popular')">全部景点</button>
          <button title="卡片" aria-label="卡片" :aria-pressed="!list" @click="list && changeDesk(()=>list=false)"><svg class="ico"><use href="#desk-grid"/></svg></button>
          <button title="列表" aria-label="列表" :aria-pressed="list" @click="!list && changeDesk(()=>list=true)"><svg class="ico"><use href="#i-list"/></svg></button>
          <button title="地图视图" aria-label="地图视图" @click="show('map')"><svg class="ico"><use href="#i-map"/></svg></button>
        </div>
      </div>
      <div v-if="cityView" v-show="daysOpen" id="city-days" class="city-days">
        <span>选天数，生成{{ui.browseCity}}行程</span>
        <QuickTripDays :city="ui.browseCity"/>
      </div>
      <template v-if="isGallery">
        <nav v-if="ui.board==='wish' && wishCities.length>1" class="wish-filter" aria-label="按收藏城市筛选">
          <button v-for="city in ['',...wishCities]" :key="city" :aria-pressed="wishCity===city" @click="wishCity=city">{{city || '全部'}}</button>
        </nav>
        <div v-if="spots.length" :key="ui.board+tag+ui.browseCity+wishCity" class="spot-grid" :class="{'spot-list':list}">
          <article v-for="p in spots" :key="key(p)" class="place-card" :data-place="key(p)">
            <button class="place-content" :title="'探索'+p.name" @click="explore(p)">
              <span class="place-frame">
                <img @load="$event.target.classList.add('revealed')" v-if="cardPicture(p) && !broken.has(cardPicture(p))" @error="broken.add($event.target.getAttribute('src'))" :src="cardPicture(p)" alt="" :style="{objectPosition:cardPicture(p)===p.image?p.position:undefined}" loading="lazy">
                <svg v-else class="place-sketch" viewBox="0 0 300 160" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
                  <circle cx="202" cy="54" r="23" fill="var(--sun)" opacity=".72"/>
                  <path fill="currentColor" opacity=".16" d="M0 110 53 66 78 83 140 31 205 99 264 55 300 79V160H0Z"/>
                  <path fill="currentColor" opacity=".26" d="M0 79 74 116 145 78 191 104 258 92 300 113V160H0Z"/>
                  <path fill="currentColor" opacity=".42" d="M0 103Q85 146 157 121T300 127V160H0Z"/>
                </svg>
                <span v-if="!list" class="place-location">
                  <span v-if="!cityView"><svg class="ico"><use href="#desk-pin"/></svg>{{p.city}}</span>
                  <span v-else-if="p===scene && alternate">{{alternate.name}}</span>
                  <span v-if="count(p)" class="small-count">{{count(p)}} 处看点</span>
                </span>
              </span>
              <span class="place-body">
                <span v-if="list" class="place-meta"><svg class="ico"><use href="#desk-pin"/></svg>{{ p.city }}<template v-if="p.tag && p.tag!=='景区'"><i/>{{p.tag}}</template></span>
                <span class="place-title">
                  <strong>{{ p.name }}</strong>
                  <span v-if="count(p)" class="place-count"><svg class="ico"><use href="#desk-album"/></svg>{{ count(p) }} 处看点</span>
                </span>
                <span v-if="pointNames(p) || (list && p.description) || p.tag" class="place-desc">{{(list && p.description) || pointNames(p) || p.tag}}</span>
              </span>
            </button>
            <button class="place-save" :aria-busy="updating===key(p)" :disabled="syncing" :aria-label="(saved(p)?'取消收藏':'收藏')+p.name" :aria-pressed="saved(p)" @click="star(p)"><svg class="ico"><use href="#desk-star"/></svg></button>
          </article>
        </div>
        <div v-if="pending || (ui.board==='wish' && syncing && !synced)" role="status" class="scenery-loading">
          <span>{{ui.board==='wish'?'正在读取收藏…':'正在查找更多景点…'}}</span><i v-for="n in 3" :key="n"/>
        </div>
        <p v-else-if="error" class="desk-note" role="alert">{{ error }} <button @click="retry++">重试</button></p>
        <button v-else-if="cityView && found.length>shown" class="desk-flat desk-note" @click="shown+=batchSize">查看更多景点</button>
        <section v-else-if="!spots.length && (ui.board!=='wish'||synced)" class="gallery-empty">
          <svg class="ico" aria-hidden="true"><use :href="ui.board==='wish'?'#desk-star':'#i-search'"/></svg>
          <h2>{{ui.board==='wish'?'收藏喜欢的风景':'暂未收录这个目的地'}}</h2>
          <p>{{ui.board==='wish'?'点亮卡片上的星标，就能在这里找到它。':'试试完整的城市或景点名，或看看这些地方。'}}</p>
          <div><button v-for="c in cities.slice(0,4)" :key="c" @click="suggest(c)">{{c}}</button></div>
        </section>
      </template>
      <div v-else-if="ui.board==='ideas'" class="trip-ideas">
        <article v-for="([city,name,route],i) in ideas" :key="city">
          <img :src="highlights.find(p=>p.city===city).image" :alt="city">
          <div><small>0{{i+1}} / 两日游</small><h2>{{ city }} · {{ name }}</h2><p>{{ route }}</p>
            <button @click="browse(city)">看景点</button><button :disabled="ui.busy" @click="ask('帮我规划'+city+'两日游，想这样玩：'+route)">按这条路线规划 →</button></div>
        </article>
      </div>
      <PlaceGuide ref="guidePanel" v-else-if="ui.board==='guide' && ui.guide" :key="key(ui.guide.place)" :guide="ui.guide" :owner="ui.user" :saved="saved(ui.guide.place)" @retry="recommendPlace" @star="star" @back="changeDesk(backToGallery,lastGallery?.photo)"/>
      <TripOverview v-else-if="ui.board==='draft' && ui.draft" @show="show"/>
      <div v-else-if="ui.board==='map' && ui.activeView==='plan'" class="desk-map" :class="{expanded:ui.draft && !ui.collapsed}">
        <MapStage/>
        <DayStrip v-if="ui.draft && !ui.collapsed"/>
      </div>
    </div>
  </section>
  <ConversationPanel :choosing-days="planning && cityView && daysOpen" @visit="visitRecommendation" @preview="previewPoint" :destination="scene?.city || (cityView ? ui.browseCity : ui.board==='guide' ? ui.guide?.place.city : ui.board==='wish' ? wishCity : '')"/>
</section>
</template>
