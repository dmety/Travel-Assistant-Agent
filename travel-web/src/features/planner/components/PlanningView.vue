<script setup>
import { ref, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { plannerUi as ui, navigate, notify } from '../../../stores/planner.js'
import { request } from '../../../services/http.js'
import { useTheme } from '../../../composables/useTheme.js'
import { send, openSave, regenerate, exportText, exportPdf } from '../actions.js'
import { highlights, ideas, findSpots, scenicImage, shortCity } from '../discovery.js'
import AccountMenu from '../../../components/AccountMenu.vue'
import ConversationPanel from './ConversationPanel.vue'
import MapStage from './MapStage.vue'
import DayStrip from './DayStrip.vue'
import AgentCard from './AgentCard.vue'

const { dark, cycle, mode } = useTheme()
const planning=computed(()=>ui.activeView==='plan')
const toolName=computed(()=>ui.activeView==='trips'?'我的行程':tools.find(([id])=>id===ui.activeView)?.[1])
const tools = [['ticket','票务查询','ticket'],['food','当地美食','bowl'],['collab','同行协作','collab'],['kb','景点知识库','search']]
const tags = [...new Set(highlights.map(s => s.tag))]
const toolMenu = ref()
function closeTools(){ if(toolMenu.value) toolMenu.value.open=false }
const date = new Date().toLocaleDateString('zh-CN',{month:'long',day:'numeric',weekday:'short'})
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
const detail = ref(null), dialog = ref(), wishes = ref([]), broken = ref(new Set())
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
const saved = p => wishes.value.some(s=>key(s)===key(p))
async function star(p) {
  if (syncing.value) return
  if (!synced.value) { await loadWishes(); if (!synced.value) return }
  syncing.value=true
  try {
    if (saved(p)) {
      await request('/api/wishes?'+new URLSearchParams({city:p.city,name:p.name}),{method:'DELETE'})
      wishes.value=wishes.value.filter(s=>key(s)!==key(p))
    } else {
      await saveWish(p)
      wishes.value.unshift(p)
    }
  } catch { synced.value=false; notify('收藏更新失败，请重试') }
  finally { syncing.value=false }
}
const title = computed(()=>({
  popular:'全国热门景点', wish:'想去的地方', city:ui.browseCity+' · 景点精选',
  search:'搜索「'+ui.browseCity+'」', ideas:'周末去哪儿', draft:(ui.draftCity || '')+'旅行计划', map:'行程地图'
})[ui.board])
const spots = computed(()=>{
  const all = ui.board==='popular' ? highlights : ui.board==='wish' ? wishes.value : found.value
  if(tag.value) return all.filter(p=>p.tag===tag.value)
  return ui.board==='popular' ? [...all.slice(1),all[0]] : all
})
const isGallery = computed(()=>['popular','city','search','wish'].includes(ui.board))
const cityView = computed(()=>ui.board==='city' ||
  (ui.board==='search' && found.value.length && found.value.every(p=>p.city===ui.browseCity)))
const frame = ref(0)
watch(()=>[ui.board,ui.browseCity,tag.value,ui.draftCity],()=>{ frame.value=0 })
const scenes = computed(()=>{
  if(!planning.value || tag.value) return []
  const pool = ui.board==='popular' ? highlights.filter(p=>['黄山','杭州','丽江','桂林'].includes(p.city))
    : ui.board==='draft' ? highlights.filter(p=>p.city===shortCity(ui.draftCity || ''))
    : cityView.value ? spots.value : []
  return pool.filter(p=>p.image && !broken.value.has(p.image)).slice(0,5)
})
const scene = computed(()=>scenes.value[frame.value] || scenes.value[0])
function turn(step) {
  frame.value=(scenes.value.indexOf(scene.value)+step+scenes.value.length)%scenes.value.length
}
function show(board, category='') {
  navigate('plan')
  ui.board=board; ui.chatOpen=false; rail.value=false; tag.value=category
  scroll.value?.scrollTo(0,0)
}
function browse(q, byName=false) {
  if (!shortCity(q)) return
  ui.browseCity=shortCity(q)
  show(byName?'search':'city')
}
watch(()=>[ui.board,ui.browseCity,retry.value], async ([board,city],_,cleanup)=>{
  let stale=false
  cleanup(()=>{ stale=true })
  scroll.value?.scrollTo(0,0)
  if(board!=='popular') tag.value=''
  error.value=''; pending.value=false
  if (!['city','search'].includes(board) || !city) return
  found.value=highlights.filter(p=>p.city===city || (board==='search' && p.name.includes(city)))
  pending.value=true
  try {
    const results=await findSpots(city, board==='search')
    if (!stale) found.value=results
  } catch { if (!stale) error.value='景点库暂时无法连接' }
  finally { if (!stale) pending.value=false }
},{immediate:true})
function inspect(p) { detail.value=p; dialog.value.showModal() }
function ask(text) {
  dialog.value?.close()
  ui.chatOpen=true
  send(text)
}
function planWishes() {
  const selected=[]
  for (const place of wishes.value) {
    if (selected.join('、').length + key(place).length > 260) break
    selected.push(key(place))
  }
  if (selected.length < wishes.value.length) notify('消息长度有限，本次选取最近收藏的 '+selected.length+' 处景点')
  ask('请根据这些想去的地方推荐合适的行程：'+selected.join('、'))
}
function shortcut(e) {
  if (dialog.value?.open || ui.saveOpen || ui.drawer) return
  if (e.key==='Escape') { if(wide.value) toggleWide(); rail.value=false; ui.chatOpen=false }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase()==='k') {
    e.preventDefault(); rail.value=window.innerWidth<=1040; ui.chatOpen=false
    nextTick(()=>field.value?.focus())
  }
}
onMounted(()=>window.addEventListener('keydown',shortcut))
onUnmounted(()=>window.removeEventListener('keydown',shortcut))
</script>

<template>
<section id="viewPlan" class="view desk" :class="{'wide-map':wide}" aria-label="行程工作台">
  <svg width="0" height="0" style="position:absolute" aria-hidden="true">
    <symbol id="desk-star" viewBox="0 0 24 24"><path d="m12 2 3 6.5 7 1-5.1 5 1.2 7-6.1-3.4-6.1 3.4 1.2-7-5.1-5 7-1Z"/></symbol>
    <symbol id="desk-grid" viewBox="0 0 24 24"><path d="M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z"/></symbol>
  </svg>
  <button v-if="rail" class="desk-shade" aria-label="关闭导航" @click="rail=false"></button>
  <aside class="desk-rail" :class="{opened:rail}">
    <RouterLink class="desk-logo" to="/"><svg viewBox="0 0 64 64"><use href="#mark-full"/></svg>旅行助手</RouterLink>
    <form class="desk-search" @submit.prevent="browse(search,true)">
      <svg class="ico"><use href="#i-search"/></svg>
      <input ref="field" v-model="search" type="search" placeholder="搜索城市或景点" aria-label="搜索城市或景点">
      <button v-if="search.trim()" aria-label="提交搜索">↵</button><kbd v-else>Ctrl K</kbd>
    </form>
    <nav aria-label="旅行索引" @keydown.esc="closeTools">
      <div class="rail-route">
      <button :class="{active:planning && ui.board==='popular' && !tag}" @click="show('popular')"><svg class="ico"><use href="#desk-grid"/></svg>发现灵感</button>
      <button :class="{active:planning && ui.board==='wish'}" @click="show('wish')"><svg class="ico"><use href="#desk-star"/></svg>想去的地方<small>{{ wishes.length }}</small></button>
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
        <div><button v-for="[id,label,icon] in tools" :key="id" :class="{active:ui.activeView===id}" @click="closeTools();rail=false;navigate(id)"><svg class="ico"><use :href="'#i-'+icon"/></svg>{{ label }}</button></div>
      </details>
    </nav>
    <footer><AccountMenu :username="ui.user==='加载中'?'':ui.user" /><span>{{ ui.user }}</span>
      <button title="切换外观" :aria-label="'切换外观，当前'+mode" @click="cycle"><svg class="ico"><use :href="dark?'#i-sun':'#i-moon'"/></svg></button>
      <RouterLink to="/settings" aria-label="设置" title="设置"><svg class="ico" viewBox="0 0 24 24"><path d="M3 7h4m4 0h10M3 17h10m4 0h4"/><circle cx="9" cy="7" r="2.4"/><circle cx="15" cy="17" r="2.4"/></svg></RouterLink>
    </footer>
  </aside>

  <section class="desk-main">
    <header class="desk-bar">
      <button class="desk-menu" @click="rail=true" aria-label="打开导航"><svg class="ico"><use href="#i-list"/></svg></button>
      <button @click="show('popular')"><svg class="ico"><use href="#i-map"/></svg>行程工作台</button><span>/</span>
      <b>{{ toolName || ({popular:'发现灵感',search:'搜索结果',city:ui.browseCity,wish:'我的收藏',draft:'当前计划',map:'行程地图',ideas:'旅行提案'})[ui.board] }}</b>
      <time>{{ date }}</time>
      <button class="chat-switch" @click="ui.chatOpen=true"><svg class="ico"><use href="#i-ai"/></svg>问 AI</button>
    </header>
    <div v-show="!planning" class="desk-tools"><slot/></div>
    <div v-show="planning" ref="scroll" class="desk-content" :class="{mapping:ui.board==='map'}">
      <section v-if="scene" class="journey" :class="{compact:ui.board==='draft'}" aria-label="目的地风景">
        <img :key="scene.image" :src="scene.image" :alt="scene.name" referrerpolicy="no-referrer"
          :style="{objectPosition:scene.position}" @error="broken.add($event.target.getAttribute('src'))">
        <button class="scene-link" @click="ui.board==='popular'?browse(scene.city):inspect(scene)">
          <span>{{ ui.board==='popular'?'下一站':scene.city }}　/　{{ scene.tag || '城市风光' }}</span>
          <strong>{{ ui.board==='popular'?scene.city:scene.name }} <i>↗</i></strong>
          <span v-if="scene.file && ui.board!=='draft'">{{ scene.description }}</span>
        </button>
        <div v-if="scenes.length>1" class="scene-nav">
          <small>0{{ scenes.indexOf(scene)+1 }}　/　0{{ scenes.length }}</small>
          <button aria-label="上一张风景" @click="turn(-1)">←</button>
          <button aria-label="下一张风景" @click="turn(1)">→</button>
        </div>
      </section>
      <div class="desk-heading">
        <div><h1>{{ title }}</h1>
          <p v-if="isGallery">{{ spots.length }} 处景点 · {{ ui.board==='wish'?(syncing?'同步中':synced?'已同步至账号':'未同步'):tag || (ui.board==='popular'?'编辑精选':'景点知识库') }}</p>
          <button v-if="ui.board==='wish' && !syncing && !synced" @click="loadWishes">重试同步</button>
          <p v-else-if="ui.board==='draft'">{{ ui.draft?.dailySchedules?.length || 0 }} 天 · {{ ui.draftStatus }}</p>
          <p v-else-if="ui.board==='ideas'">先挑一个喜欢的节奏，再一起商量细节。</p>
        </div>
        <div v-if="ui.board==='map'" class="map-options">
          <button v-if="ui.draft" class="desk-flat" @click="ui.collapsed=!ui.collapsed">{{ui.collapsed?'展开行程':'收起行程'}}</button>
          <button class="desk-flat" @click="toggleWide">{{wide?'退出大图':'放大地图'}}</button>
          <button class="desk-flat" @click="show(ui.draft?'draft':'popular')">返回{{ ui.draft?'计划':'发现' }}</button>
        </div>
        <button v-else-if="cityView" class="desk-red" :disabled="ui.busy" @click="ask('帮我规划'+ui.browseCity+'的行程')">规划行程</button>
        <button v-else-if="ui.board==='draft'" class="desk-red" @click="show('map')"><svg class="ico"><use href="#i-map"/></svg>查看地图</button>
        <button v-else-if="ui.board==='ideas'" class="desk-flat" @click="show('popular')">全国精选</button>
        <button v-else-if="ui.board==='wish' && wishes.length" class="desk-red" :disabled="ui.busy" @click="planWishes">请 AI 安排</button>
        <button v-else class="desk-red" @click="show('ideas')"><svg class="ico"><use href="#i-ai"/></svg>帮我挑选</button>
      </div>
      <template v-if="isGallery">
        <div class="desk-options">
          <nav v-if="ui.board==='popular'" class="theme-line" aria-label="旅行主题">
            <button v-for="t in ['',...tags]" :key="t" :aria-pressed="tag===t" @click="show('popular',t)">{{ t || '全部' }}</button>
          </nav>
          <div><button :aria-pressed="!list" @click="list=false"><svg class="ico"><use href="#desk-grid"/></svg>卡片</button>
            <button :aria-pressed="list" @click="list=true"><svg class="ico"><use href="#i-list"/></svg>列表</button></div>
          <button v-if="ui.board!=='popular'||tag" class="all-places" @click="show('popular')">← 全部景点</button>
          <button v-else @click="show('map')"><svg class="ico"><use href="#i-map"/></svg>地图视图</button>
        </div>
        <div v-if="spots.length" :key="ui.board+tag+ui.browseCity" class="spot-grid" :class="{'spot-list':list}">
          <article v-for="p in spots" :key="key(p)" class="place-card">
            <button class="place-content" :title="p.name" @click="inspect(p)">
              <img v-if="p.image && !broken.has(p.image)" referrerpolicy="no-referrer" @error="broken.add(p.image)" :src="p.image" :alt="p.name" :style="{objectPosition:p.position}" loading="lazy">
              <svg v-else class="place-sketch" viewBox="0 0 300 160" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
                <circle cx="202" cy="54" r="23" fill="var(--sun)" opacity=".72"/>
                <path fill="currentColor" opacity=".16" d="M0 110 53 66 78 83 140 31 205 99 264 55 300 79V160H0Z"/>
                <path fill="currentColor" opacity=".26" d="M0 79 74 116 145 78 191 104 258 92 300 113V160H0Z"/>
                <path fill="currentColor" opacity=".42" d="M0 103Q85 146 157 121T300 127V160H0Z"/>
              </svg>
              <span class="place-body"><span class="place-meta"><svg class="ico"><use href="#i-pin"/></svg>{{ p.city }}<i/>{{ p.tag }}</span>
              <strong>{{ p.name }}</strong><span v-if="p.description" class="place-desc">{{ p.description }}</span></span>
            </button>
            <button class="place-save" :aria-label="(saved(p)?'取消收藏':'收藏')+p.name" :aria-pressed="saved(p)" @click="star(p)"><svg class="ico"><use href="#desk-star"/></svg></button>
          </article>
        </div>
        <p v-if="pending" class="desk-note" role="status">正在查找更多景点…</p>
        <p v-else-if="error" class="desk-note" role="alert">{{ error }} <button @click="retry++">重试</button></p>
        <p v-else-if="!spots.length" class="desk-note">{{ ui.board==='wish'?'点亮景点卡片上的星标，就能在这里找到它。':'暂未找到相关景点，试试其他城市或景点名。' }}</p>
      </template>
      <div v-else-if="ui.board==='ideas'" class="trip-ideas">
        <article v-for="([city,name,route],i) in ideas" :key="city">
          <img :src="highlights.find(p=>p.city===city).image" :alt="city">
          <div><small>0{{i+1}} / 两日游</small><h2>{{ city }} · {{ name }}</h2><p>{{ route }}</p>
            <button @click="browse(city)">看景点</button><button :disabled="ui.busy" @click="ask('帮我规划'+city+'两日游，想这样玩：'+route)">按这条路线规划 →</button></div>
        </article>
      </div>
      <div v-else-if="ui.board==='draft' && ui.draft" class="desk-draft">
        <div class="draft-tools">
          <button v-if="ui.showActions" class="desk-red" :disabled="ui.busy" @click="openSave">保存到行程</button>
          <button class="desk-flat" :disabled="ui.busy" @click="regenerate">换一版</button>
          <button v-if="ui.canExport" class="desk-flat" @click="exportText()">导出 TXT</button>
          <button v-if="ui.canPdf" class="desk-flat" @click="exportPdf()">导出 PDF</button>
        </div>
        <AgentCard :card="{type:'envelope'}" :draft="ui.draft"/>
      </div>
      <div v-else-if="ui.board==='map' && ui.activeView==='plan'" class="desk-map">
        <MapStage/><DayStrip v-if="ui.draft"/>
      </div>
    </div>
  </section>
  <ConversationPanel/>
  <dialog ref="dialog" class="place-dialog" aria-label="景点详情" @click.self="dialog.close()">
    <article v-if="detail"><button class="place-close" aria-label="关闭详情" @click="dialog.close()">×</button>
      <img v-if="detail.image && !broken.has(detail.image)" referrerpolicy="no-referrer" @error="broken.add(detail.image)" :src="detail.image" :alt="detail.name">
      <div><small>{{ detail.city }} · {{ detail.tag }}</small><h2>{{ detail.name }}</h2><p>{{ detail.description }}</p>
        <small v-if="detail.file">摄影 <a :href="'https://commons.wikimedia.org/wiki/File:'+encodeURIComponent(detail.file)" target="_blank" rel="noopener">{{ detail.author }}</a> ·
          <a :href="'https://creativecommons.org/licenses/'+detail.license+'/'" target="_blank" rel="noopener">CC {{ detail.license.replace('/',' ').toUpperCase() }}</a> · 缩放裁切</small>
        <small v-else-if="detail.image && !broken.has(detail.image)">图片来自高德地图</small>
        <footer><button class="desk-flat" @click="dialog.close();browse(detail.city)">更多{{ detail.city }}景点</button>
          <button class="desk-red" :disabled="ui.busy" @click="ask('我想去'+detail.city+'的'+detail.name+'，周边还有哪些值得一起逛的地方？')">问问游小满</button></footer>
      </div>
    </article>
  </dialog>
</section>
</template>

<style scoped>
.journey{position:relative;isolation:isolate;overflow:hidden;border-radius:18px;margin-bottom:24px;background:#304b40;height:clamp(216px,28vh,320px)}
.journey.compact{height:150px}
.journey img,.journey:after{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;z-index:-2}
.journey:after{content:"";z-index:-1;background:linear-gradient(95deg,#0e231ec9,transparent 85%),linear-gradient(transparent 45%,#08151066)}
#viewPlan .scene-link{display:flex;flex-direction:column;align-items:flex-start;justify-content:center;gap:12px;width:100%;height:100%;padding:0 5%;text-align:left;color:white;background:none;border:0;font-size:14px;letter-spacing:.08em}
.scene-link strong{font:500 clamp(36px,3.8vw,64px)/1.2 var(--serif);letter-spacing:.08em;max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.scene-link i{font:22px sans-serif;vertical-align:middle;display:inline-block;transition:transform .25s}
.scene-link:hover i{transform:translate(4px,-4px)}
.scene-nav{position:absolute;bottom:18px;right:20px;display:flex;align-items:center;gap:8px;color:white}
.scene-nav small{margin-right:6px;font:14px Georgia}
#viewPlan .scene-nav button{border:1px solid #ffffffa8;background:#18292146;color:white;border-radius:50%;width:36px;height:36px;font-size:18px;transition:background .2s}
#viewPlan .scene-nav button:hover{background:#334f42}
@media(prefers-reduced-motion:no-preference){
.journey img{animation:arrive .42s ease-out}
@keyframes arrive{from{opacity:.45;transform:scale(1.025)}}
}
@media(max-width:1200px){
#viewPlan .journey:not(.compact) .scene-link{padding-bottom:42px;font-size:12px}
.scene-nav{bottom:12px;right:14px}
}
</style>
