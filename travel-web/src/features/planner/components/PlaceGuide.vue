<script setup>
import { computed, ref, shallowRef, watch } from 'vue'
import ScenicViewer from './ScenicViewer.vue'
import { albumCover, guideKey } from '../discovery.js'

const emit = defineEmits(['back', 'star', 'retry', 'login'])
const props = defineProps({
  guide: { type:Object, required:true },
  owner: String,
  reader: String,
  loginHref: String,
  saved: Boolean
})
const guide = computed(() => props.guide)
const place = computed(() => guide.value.place)
const points = computed(() => {
  const items = guide.value.items.filter(p => p.name)
  // 从图鉴搜索内部看点进入时，让匹配项出现在首屏。
  const match = guide.value.match
  if (match) items.sort((a,b) => Number(b.name === match) - Number(a.name === match))
  return items
})
const cover = computed(() => guide.value.items.find(p => !p.name))
const featured = computed(() => albumCover(guide.value.items))
const banner = computed(() => place.value.file ? place.value.image : featured.value?.image)
const compact = computed(() => !place.value.file && featured.value?.width < 960)
const intro = computed(() => (place.value.intro || place.value.description || '').split('。')[0].slice(0,95))
const mapUrl = computed(() => 'https://uri.amap.com/search?keyword='+encodeURIComponent(place.value.name)+'&city='+encodeURIComponent(place.value.city)+'&src=travelassistant&callnative=0')
const picked = ref(new Set())
const selectedOnly = ref(false)
const selectionKey = computed(() => 'travel.stops.' + JSON.stringify([props.owner || props.reader || null,guideKey(place.value)]))
watch([selectionKey, points], ([key, items]) => {
  if (props.loginHref) {
    picked.value.clear()
    selectedOnly.value = false
    return
  }
  if (guide.value.loading) return
  let saved
  try { saved = JSON.parse(sessionStorage.getItem(key)) } catch { /* 无痕窗口可只使用内存 */ }
  picked.value = new Set(items.map(p=>p.name).filter(name => Array.isArray(saved) && saved.includes(name)))
  selectedOnly.value = false
}, { immediate:true })
const visible = computed(() => selectedOnly.value ? points.value.filter(p => picked.value.has(p.name)) : points.value)
function toggle(name) {
  if (props.loginHref) return emit('login')
  if (!name) picked.value.clear()
  else if (picked.value.has(name)) picked.value.delete(name)
  else picked.value.add(name)
  if (!picked.value.size) selectedOnly.value = false
  try {
    if (picked.value.size) sessionStorage.setItem(selectionKey.value, JSON.stringify([...picked.value]))
    else sessionStorage.removeItem(selectionKey.value)
  } catch { /* 禁止存储时仍可在当前页面选择 */ }
}

const failed = ref(new Set())
function retryFullSize(p) {
  if (p.thumbnail && p.thumbnail !== p.image) p.thumbnail = p.image
  else failed.value.add(p.image)
}
const photos = computed(() => cover.value && !selectedOnly.value ? [cover.value, ...visible.value] : visible.value)
defineExpose({ enlarge })
const preview = shallowRef(null)
watch(() => props.reader, () => { preview.value = null })
function enlarge(p, selection=false) {
  if (props.loginHref) return emit('login')
  const album = selection ? points.value.filter(item=>picked.value.has(item.name)) : photos.value
  const i = album.indexOf(p)
  // 在“只看已选”里取消选择时，当前相册不跳图。
  if (i >= 0) preview.value = { index:i, photos:album.slice() }
  else if (points.value.includes(p)) preview.value = { index:points.value.indexOf(p), photos:points.value.slice() }
}
// 保留看点顺序，按原图的横竖比例分配首行宽度。
const firstLayout = computed(() => {
  if (visible.value.length < 3) return null
  const ratios = visible.value.slice(0,3).map(p => Math.max(.8, Math.min(1.65, p.width / p.height || 1.4)))
  if (ratios.every(r => r >= 1.2)) return null
  const total = ratios.reduce((s,r) => s + r, 0)
  return {
    '--first-row': ratios.map(r => r + 'fr').join(' '),
    '--first-height': Math.min(31, 95/total) + 'cqw'
  }
})
const groups = computed(() => {
  const all = visible.value
  return firstLayout.value && all.length > 3 ? [all.slice(0,3), all.slice(3)] : [all]
})
</script>
<template>
  <section class="guide">
    <header class="cover" :class="{ compact }">
      <img v-if="banner && !failed.has(banner)" :src="banner" :alt="place.name" :style="{objectPosition:place.position}" @error="failed.add(banner)">
      <svg v-else class="mountains" viewBox="0 0 800 280" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
        <circle cx="590" cy="102" r="44" fill="#f6ba7d"/>
        <path fill="#769e93" d="M0 130 80 75 180 145 330 46 510 178 705 83 800 146V280H0Z"/>
        <path fill="#3b7368" d="M0 100 160 200 320 120 470 210 800 94V280H0Z"/>
        <path fill="#23574f" d="M0 140 220 245 380 200 540 227 800 162V280H0Z"/>
      </svg>
      <nav>
        <button @click="$emit('back')"><svg class="ico prev"><use href="#desk-arrow"/></svg>返回</button>
        <button v-if="owner" :aria-pressed="saved" @click="$emit('star',place)"><svg class="ico"><use href="#desk-star"/></svg>{{saved?'已收藏':'收藏'}}</button>
      </nav>
      <div class="cover-baseline">
        <div class="caption">
          <a :href="loginHref || mapUrl" :target="loginHref ? '_self' : '_blank'" rel="noopener noreferrer" :aria-label="place.name+'地图定位'"><svg class="ico"><use href="#desk-pin"/></svg>{{place.city}}<i/>查看地图 ↗</a>
          <h1 :class="{long:place.name.length>11}">{{ place.name }}</h1>
        </div>
        <button v-if="photos.length" class="album-link" @click="enlarge(photos[0])">
          <svg class="ico"><use href="#desk-album"/></svg>实景相册
        </button>
      </div>
    </header>
    <div v-if="guide.loading" role="status" class="loading"><span>正在打开相册…</span><i v-for="n in 3" :key="n"/></div>
    <div v-else-if="guide.error" class="intro" role="alert">本地资料暂不可用 <button @click="$emit('retry',place)">重试</button></div>
    <div v-else-if="!points.length" class="intro">
      <p v-if="intro">{{intro}}</p>
      <span>暂无已核实的内部看点</span>
    </div>
    <template v-else>
      <div class="stops-head">
        <h2>值得一看</h2><span>{{visible.length}} 处</span>
        <button v-if="picked.size" :aria-pressed="selectedOnly" @click="selectedOnly=!selectedOnly">{{selectedOnly?'查看全部':'只看已选 · '+picked.size}}</button>
        <button v-if="picked.size" @click="toggle()">清空</button>
      </div>
      <div v-if="picked.size" class="selection">
        <span>已选 {{picked.size}} 处</span>
        <div><button v-for="name in picked" :key="name" :aria-label="'移除'+name" @click="toggle(name)">{{name}} ×</button></div>
        <button @click="enlarge(points.find(p=>picked.has(p.name)),true)">连看已选 ↗</button>
      </div>
      <div :key="String(selectedOnly)" class="stop-groups" :style="firstLayout">
        <div v-for="(group,i) in groups" :key="i" class="stops" :class="{opening:firstLayout && !i}">
          <article v-for="(p,j) in group" :key="p.poi || p.name" class="stop" :class="{portrait:p.height>p.width}">
            <button class="thumb" :aria-label="'放大查看'+p.name" @click="enlarge(p)">
              <img v-if="!failed.has(p.image)" loading="lazy" :src="p.thumbnail || p.image" alt="" @error="retryFullSize(p)">
              <span v-else>图片暂不可用</span>
              <small class="frame-index">{{String(i*3+j+1).padStart(2,'0')}}</small>
              <svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 9V4h5m6 0h5v5m0 6v5h-5m-6 0H4v-5"/></svg>
            </button>
            <button class="choose" :aria-label="(picked.has(p.name)?'取消选择':'选择')+p.name" :aria-pressed="picked.has(p.name)" @click="toggle(p.name)">
              <strong>{{p.name}}</strong>
              <svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path :d="picked.has(p.name)?'M5 12l5 5L20 7':'M5 12h14M12 5v14'"/></svg>
            </button>
            <p v-if="p.description">{{p.description}}</p>
          </article>
        </div>
      </div>
    </template>
    <details v-if="place.file || guide.items.length" class="credits">
      <summary>图片署名</summary>
      <p v-if="place.file"><a :href="'https://commons.wikimedia.org/wiki/File:'+encodeURIComponent(place.file)" target="_blank" rel="noopener">{{place.author}}</a> · <a :href="'https://creativecommons.org/licenses/'+place.license+'/'" target="_blank" rel="noopener">CC {{place.license}}</a> · 裁切</p>
      <p v-if="guide.items.some(p=>!p.credit)">景区实景 · 高德地图</p>
      <p v-for="p in guide.items.filter(p=>p.credit)" :key="p.name"><a :href="p.sourceUrl" target="_blank" rel="noopener">{{p.name || place.name}} · {{p.credit}}</a>
        <a v-if="p.licenseUrl" :href="p.licenseUrl" target="_blank" rel="noopener"> 许可</a> · 裁切</p>
    </details>
    <ScenicViewer v-if="preview" :place="place.name" :photos="preview.photos" :picked="picked"
      :initial="preview.index" @toggle="toggle" @close="preview=null"/>

  </section>
</template>
<style scoped>
.guide{max-width:1320px;margin:auto;overflow-wrap:anywhere}
.cover{display:flex;flex-direction:column;justify-content:space-between;position:relative;isolation:isolate;overflow:hidden;border-radius:12px;background:#172f40;color:white;min-height:clamp(224px,32cqw,392px)}
.cover>:is(img,svg),.cover:after{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;z-index:-2}
.cover:after{content:'';background:linear-gradient(15deg,#071524ed,transparent 62%),linear-gradient(180deg,#08152782,transparent 40%,#07132164);z-index:-1}
@container(min-width:620px){
  .cover.compact{background:#173c34}
  .cover.compact img{left:auto;width:min(56%,500px);mask-image:linear-gradient(90deg,transparent,#000 38%)}
}
.guide nav,.stops-head,.guide button,.caption a{display:flex;align-items:center;gap:8px}
.guide nav{justify-content:space-between;padding:16px 20px;font-size:13px}
.guide nav button,.cover .album-link{padding:6px 13px;border-radius:7px;background:transparent;color:white;text-shadow:0 1px 6px #061120}
.guide nav button:hover,.cover .album-link:hover{background:#101c3080}
.guide nav button[aria-pressed=true] svg{color:#ffd486;fill:currentColor}
.guide .ico{font-size:16px}
.prev{transform:rotate(180deg)}
.cover-baseline{display:flex;align-items:flex-end;justify-content:space-between;gap:16px;padding:18px clamp(18px,3.6cqw,48px) clamp(20px,3cqw,40px)}
.cover .album-link{flex:none;gap:8px;font-size:13px;padding:9px 0;border-radius:0;border-bottom:1px solid #fffb}
.caption i{height:1px;width:20px;background:#fff9}
.caption{min-width:0}
.caption a{width:fit-content;font-size:13px;color:white;letter-spacing:.05em}
.caption a:hover{text-decoration:underline}
.guide h1{font:650 clamp(28px,4.8cqw,60px)/1.2 var(--serif);margin-top:7px;letter-spacing:.05em;text-wrap:balance}
.guide h1.long{font-size:clamp(21px,3.4cqw,37px)}
.guide h2{font:700 clamp(21px,2.45cqw,30px)/1.5 var(--serif);letter-spacing:.02em;color:var(--ink)}
.stops-head{gap:12px;margin:clamp(18px,2.3cqw,32px) 0 15px;font-size:13px;color:var(--sub)}
.stops-head span{display:flex;align-items:center;gap:12px;margin-right:auto}
.stops-head span:before{content:"";height:1px;width:24px;background:var(--line)}
.stops-head button:first-of-type{border-radius:20px;background:var(--tint);color:var(--forest);padding:6px 12px}
.stops-head button:hover,.guide .credits a:hover{color:var(--rust)}
.stops{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:26px clamp(14px,1.9cqw,26px)}
.stop-groups{display:grid;gap:26px;grid-template-columns:minmax(0,1fr)}
.stop{min-width:0}
.stop .thumb{display:grid;place-content:center;position:relative;isolation:isolate;width:100%;aspect-ratio:1.48;overflow:hidden;background:var(--rail);border-radius:9px}
.thumb img{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;transition:transform .45s var(--ease)}

.thumb .ico{position:absolute;right:9px;bottom:9px;background:#0b242179;color:white;border-radius:8px;padding:6px;width:29px;height:29px}
@media(hover:hover) {
  .thumb .ico{opacity:0;transform:translateY(4px);transition:.2s var(--ease)}
  .thumb:is(:hover,:focus-visible) .ico{opacity:1;transform:none}
  .thumb:hover img{transform:scale(1.03)}
}
.stop .choose{width:100%;justify-content:space-between;text-align:left;line-height:1.45;margin:10px 0 2px}
.stop strong{font:700 clamp(17px,1.92cqw,24px)/1.4 var(--serif);letter-spacing:.01em}
.stop .choose .ico{border:1px solid var(--line);border-radius:50%;width:31px;height:31px;padding:6px;color:var(--forest);background:var(--sheet)}
.stop .choose:hover .ico{border-color:var(--forest)}
.stop .choose[aria-pressed=true] .ico{border-color:var(--forest);background:var(--forest);color:var(--sheet)}
.stop p,.intro,.loading{color:var(--sub);font-size:13px;line-height:1.65}
.intro,.loading{margin-top:18px}
.intro p{font-size:15px;color:var(--ink);max-width:54em}
.intro button{margin:12px 0;color:var(--forest);font-weight:600}
.intro span{display:block;margin-top:10px}
.credits{font-size:12px;color:var(--sub);margin-top:24px}
.credits summary{cursor:pointer;width:fit-content}
.credits a{color:var(--forest)}
@container(min-width:701px){
  .stops.opening{grid-template-columns:var(--first-row)}
  .opening .stop .thumb{height:var(--first-height);aspect-ratio:auto}
  .stops:has(.stop:nth-child(2):last-child){grid-template-columns:repeat(2,minmax(0,1fr))}
  .stops:has(.stop:only-child){grid-template-columns:minmax(0,1fr);max-width:520px}
}
@container(max-width:700px){
  .stop-groups{grid-template-columns:repeat(2,minmax(0,1fr));gap:18px 14px}
  .stops{display:contents}
  .stop .thumb{aspect-ratio:1.12}
  .stop.portrait .thumb img{object-position:50% 25%}
  .opening:has(>.portrait:nth-child(2)+.portrait)>.stop:first-child:not(.portrait){grid-column:1/-1}
  .opening:has(>.portrait:nth-child(2)+.portrait)>.stop:first-child:not(.portrait) .thumb{aspect-ratio:1.92}
  .opening:has(>.portrait:nth-child(2)+.portrait)>.portrait:not(:first-child) .thumb{aspect-ratio:.82}
  .guide nav{padding:12px}
  .guide nav button{font-size:12px}
  .stops-head{gap:8px;font-size:12px}
  .stop p{font-size:12px}
  .stop strong{font-size:16px}
  .cover .album-link{padding:7px 11px;font-size:12px}
  .cover-baseline{gap:7px}
  .stops-head span:before{display:none}
  .stop-groups:has(.stops:only-child>.stop:only-child){grid-template-columns:1fr}
  .stop .choose{margin-top:8px}
}
@container(max-width:500px){
  .stops-head:has(button) span{display:none}
  .stops-head:has(button) h2{margin-right:auto}
  .cover-baseline{padding-inline:14px;flex-wrap:wrap}
  .guide nav button,.cover .album-link{min-height:34px;padding:5px 9px}
  .stop .choose{gap:4px}
}
@media(prefers-reduced-motion:reduce){.thumb:hover img{transform:none}}
@container(max-width:315px){.stop-groups{grid-template-columns:1fr}.stops-head span{font-size:0}.stop .thumb{aspect-ratio:1.55}}
.frame-index{position:absolute;top:12px;left:13px;letter-spacing:.13em;color:white;font:500 12px system-ui;text-shadow:0 1px 4px #000}
.thumb:after{content:"";position:absolute;inset:0;background:linear-gradient(145deg,#05112177,transparent 30%);pointer-events:none}
.frame-index{z-index:1}
.selection{position:sticky;top:6px;z-index:2;margin:0 auto 16px;display:flex;align-items:center;gap:12px;width:fit-content;max-width:100%;padding:9px 16px;color:white;background:#102234eb;backdrop-filter:blur(18px);border-radius:14px;box-shadow:0 8px 24px #081e3026;white-space:nowrap;font-size:13px}
.selection div{display:flex;overflow:auto;gap:6px;scrollbar-width:thin}
.selection button{flex:none;padding:7px 0}
.selection div button{background:#fff2;border-radius:6px;padding:7px 10px}
.loading{display:grid;grid-template-columns:repeat(3,1fr);gap:12px}
.loading span{grid-column:1/-1}
.loading i{aspect-ratio:1.45;border-radius:10px;background:var(--tint)}
@media(prefers-reduced-motion:no-preference){
  .loading i{animation:breathe 1s ease-in-out infinite alternate}
  @keyframes breathe{to{opacity:.45}}
  .selection,.stops:first-child .stop,.choose[aria-pressed=true] svg{animation:unfold .4s cubic-bezier(.2,.7,.2,1) backwards}
  .stops:first-child .stop:nth-child(2){animation-delay:60ms}
  .stops:first-child .stop:nth-child(3){animation-delay:120ms}
  @keyframes unfold{from{opacity:0;transform:translateY(10px)}}
}
</style>
