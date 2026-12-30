<script setup>
import { computed, nextTick, onBeforeUnmount, reactive, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import { deviceQuality, dropMonitor, sourceFor } from './playback.js'
import {fallback, filmFromFile, rememberFilm} from './films.js'
import { http } from '../../services/http.js'
import FilmWheel from './FilmWheel.vue'
import HomeNavigation from './HomeNavigation.vue'
import { useTheme } from '../../composables/useTheme.js'
import EscapeTitle from './EscapeTitle.vue'
import NextStop from './NextStop.vue'

const { dark } = useTheme()
const signedIn = ref(false)
const scenes = shallowRef([])
const index = ref(0)
const scene = computed(() => scenes.value[index.value])

// Pick a new opening shot on entry, without changing the order of the film wheel.
function openingIndex(list) {
  if (list.length < 2) return 0
  const key = 'travel.home.lastOpening'
  try {
    const previous = sessionStorage.getItem(key)
    const choices = list.filter(film => film.video !== previous)
    const next = choices[Math.floor(Math.random() * choices.length)]
    sessionStorage.setItem(key, next.video)
    return list.indexOf(next)
  } catch {
    // Storage can be disabled in private browsing.
    return Math.floor(Math.random() * list.length)
  }
}

let timer, openingTimer
let lastList
let refreshing = false
const libraryRequest = new AbortController()
async function refreshLibrary() {
  if (document.hidden || refreshing || libraryRequest.signal.aborted) return
  refreshing = true
  try {
    const {status, data} = await http.get('/api/attractions/home-films', {
      signal:libraryRequest.signal, timeout:4000
    })
    if (status !== 200 || !Array.isArray(data)) throw new Error('素材库暂不可用')
    const signature = JSON.stringify(data)
    if (signature === lastList) return
    const list = data.filter(item => typeof item?.file === 'string' && /\.mp4$/i.test(item.file)).map(filmFromFile)
    if (!list.length) list.push(fallback)
    const keep = list.findIndex(item => item.video === scene.value?.video)
    index.value = keep >= 0 ? keep : openingIndex(list)
    unavailable.clear()
    localRetries.clear()
    scenes.value = list
    lastList = signature
  } catch {
    if (!scenes.value.length) scenes.value = [fallback]
  } finally {
    refreshing = false
  }
}
onMounted(() => {
  // 慢网络下先播放内置短片，避免等素材列表时首屏一直空白。
  openingTimer = setTimeout(() => {
    if (!scenes.value.length) scenes.value = [fallback]
  }, 700)
  refreshLibrary()
  timer = setInterval(refreshLibrary, 5000)
  document.addEventListener('visibilitychange', refreshLibrary)
})
onUnmounted(() => {
  libraryRequest.abort()
  clearInterval(timer)
  clearTimeout(openingTimer)
  document.removeEventListener('visibilitychange', refreshLibrary)
})

const panorama = ref(null)
const playing = ref(false)
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)')
const autoplay = ref(!reducedMotion.matches && !navigator.connection?.saveData)
const progress = ref(0)
const clean = ref(false)
const visible = ref(!document.hidden)
const ceiling = ref(2160)
const quality = ref(deviceQuality())
const unavailable = reactive(new Set())
const localRetries = reactive(new Set())
const previous = shallowRef(null)
const ready = ref(false)
const warm = ref(false)
let monitor = dropMonitor()
let fadeTimer, resumeAt = 0

function layer(film) {
  if (!film) return
  const source = sourceFor(film, Math.min(quality.value, ceiling.value), unavailable)
  if (source) {
    const src = localRetries.has(source.src) ? source.src + '&local=true' : source.src
    return {...source, src, film}
  }
}
const current = computed(() => layer(scene.value))
const failed = computed(() => !!scene.value && !current.value)
function nextIndex(direction = 1) {
  for (let step = 1; step < scenes.value.length; step++) {
    const next = (index.value + direction * step + scenes.value.length) % scenes.value.length
    if (layer(scenes.value[next])) return next
  }
  return index.value
}
// A queued element becomes the active element in place. Reuse its buffer even
// in browsers that don't share cached range requests between video elements.
const layers = computed(() => {
  if (!current.value) return []
  if (previous.value) return [previous.value,current.value]
  if (warm.value && autoplay.value && visible.value && !navigator.connection?.saveData) {
    const next = nextIndex()
    if (next !== index.value) return [current.value,layer(scenes.value[next])]
  }
  return [current.value]
})
function player() {
  return panorama.value?.querySelector('video.active')
}
// A stalled CDN request may never emit error. Only monitor visible autoplay.
watch([current, visible, autoplay], ([item, shown, enabled], _, onCleanup) => {
  if (!shown || !enabled || !scene.value) return
  if (!item) {
    const retry = setTimeout(retryLibrary, 30000)
    onCleanup(() => clearTimeout(retry))
    return
  }
  const el = player()
  if (!el) return
  let timeout
  function arm() {
    clearTimeout(timeout)
    timeout = setTimeout(() => {
      if (el === player() && !el.ended && !document.hidden) onError(el, item.src)
    }, 5000)
  }
  arm()
  el.addEventListener('timeupdate', arm)
  onCleanup(() => {
    clearTimeout(timeout)
    el.removeEventListener('timeupdate', arm)
  })
}, {flush:'post'})
function play(el) {
  if (!el || !visible.value || !autoplay.value) return
  el.play().catch(error => {
    if (el === player() && error.name === 'NotAllowedError') {
      autoplay.value = false
      reveal()
    }
  })
}
function reveal() {
  ready.value = true
  if (!previous.value) return
  clearTimeout(fadeTimer)
  fadeTimer = setTimeout(() => { previous.value = null }, reducedMotion.matches ? 0 : 1080)
}
watch(current, async (item, old) => {
  const src = item?.src
  if (old?.src === src) return
  const outgoing = player()
  const sameFilm = old && old.film.video === scene.value?.video
  resumeAt = sameFilm && outgoing && !outgoing.ended ? outgoing.currentTime : 0
  outgoing?.pause()
  if (outgoing && outgoing.readyState < 2 && old && localRetries.has(old.src)) {
    outgoing.removeAttribute('src')
    outgoing.load()
  }
  clearTimeout(fadeTimer)
  previous.value = old && src && outgoing?.readyState >= 2 && !reducedMotion.matches
    ? old
    : null
  monitor = dropMonitor()
  warm.value = playing.value = false
  ready.value = !previous.value
  if (!sameFilm) progress.value = 0
  if (!src) return
  rememberFilm(scene.value)
  await nextTick()
  if (current.value?.src !== src) return
  const el = player()
  if (!el) return
  if (resumeAt > 0) el.currentTime = resumeAt
  if (!autoplay.value || !visible.value) reveal()
  else play(el)
})
function onPlaying(el) {
  if (el !== player() || !visible.value || !autoplay.value) return el.pause()
  playing.value = true
  if (!ready.value) reveal()
}
function updateTime(el) {
  if (el !== player() || !Number.isFinite(el.duration) || !el.duration) return
  progress.value = el.currentTime / el.duration
  if (el.paused || el.seeking || !visible.value) return
  if (el.duration - el.currentTime <= 2.5) warm.value = true
  const {height,film} = current.value
  if (height <= 720 || el.currentTime - resumeAt < .65 || el.duration - el.currentTime < .25) return
  if (monitor(el.getVideoPlaybackQuality?.())) {
    const lower = sourceFor(film,height-1,unavailable)
    if (lower && lower.height < height) ceiling.value = lower.height
  }
}
function layerClass(item) {
  if (item.src === previous.value?.src) return 'frozen'
  if (item.src !== current.value?.src) return 'queued'
  return ['active','scene-enter-active',{'scene-enter-from':!ready.value}]
}
function onError(el, src) {
  // A failed preload must not become a stalled player on the next switch.
  if (el !== player() && !el.classList.contains('queued')) return
  if (src.startsWith('/api/attractions/home-film?') && !src.endsWith('&local=true')) {
    localRetries.add(src)
    return
  }
  unavailable.add(src.replace(/&local=true$/, ''))
  if (failed.value && autoplay.value) advance()
}
function retryLibrary() {
  unavailable.clear()
  localRetries.clear()
  refreshLibrary()
}
function advance() {
  const next = nextIndex()
  if (next !== index.value) selectFilm(next)
  else if (!failed.value) play(player())
}
function selectFilm(next) {
  index.value = next
}
function step(direction) {
  selectFilm(nextIndex(direction))
}
function shortcut(event) {
  if (event.defaultPrevented || event.metaKey || event.ctrlKey || event.altKey || event.isComposing) return
  if (event.key === 'Escape') clean.value = false
  if (!(event.target instanceof Element) || event.target.closest('input,textarea,select,[contenteditable],.account-menu')) return
  if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
    event.preventDefault()
    step(event.key === 'ArrowLeft' ? -1 : 1)
  } else if (event.code === 'Space' && !event.target.closest('button,a')) {
    event.preventDefault()
    if (!event.repeat) toggleVideo()
  }
}
let touchStart
function startSwipe(event) {
  const point = event.touches[0]
  // Leave edge swipes to browser history, and the thumbnail rail to FilmWheel.
  touchStart = event.touches.length === 1 && point.clientX > 24 && point.clientX < innerWidth - 24 &&
    !event.target.closest('button,a,.filmstrip,.nav') ? point : null
}
function endSwipe(event) {
  if (!touchStart) return
  const point = event.changedTouches[0]
  const dx = point.clientX - touchStart.clientX
  const dy = point.clientY - touchStart.clientY
  touchStart = null
  if (Math.abs(dx) > Math.max(48, Math.abs(dy) * 1.6)) step(dx < 0 ? 1 : -1)
}
function toggleVideo() {
  const el = player()
  if (!el) return
  autoplay.value = el.paused
  if (el.paused) play(el)
  else el.pause()
}
function visibilityChanged() {
  visible.value = !document.hidden
  monitor = dropMonitor()
  if (!visible.value) player()?.pause()
  else play(player())
}
function resize() { quality.value = deviceQuality() }
onMounted(() => {
  window.addEventListener('keydown', shortcut)
  window.addEventListener('online', retryLibrary)
  document.addEventListener('visibilitychange', visibilityChanged)
  window.addEventListener('resize', resize)
})
onBeforeUnmount(() => {
  clearTimeout(fadeTimer)
  window.removeEventListener('keydown', shortcut)
  window.removeEventListener('online', retryLibrary)
  document.removeEventListener('visibilitychange', visibilityChanged)
  window.removeEventListener('resize', resize)
  player()?.pause()
})
</script>
<template>
<div class="page cinema" :class="{ dark, clean }" @touchstart.passive="startSwipe" @touchend.passive="endSwipe" @touchcancel="touchStart=null">
  <div v-if="scene" ref="panorama" class="panorama" aria-hidden="true">
    <video v-for="item in layers" :key="item.src" :src="item.src"
           :poster="item.src.endsWith('&local=true') ? undefined : item.film.image"
           :class="[item.film.motion, layerClass(item)]"
           :preload="autoplay ? 'auto' : 'none'" :loop="scenes.length < 2" playsinline muted
           @ended="$event.target === player() && scenes.length > 1 && advance()"
           @playing="onPlaying($event.target)" @pause="$event.target === player() && (playing=false)"
           @timeupdate="updateTime($event.target)" @error="onError($event.target,item.src)"/>
    <img v-if="failed && scene.image" :src="scene.image" alt="" fetchpriority="high">
  </div>
  <HomeNavigation @session="signedIn=$event"/>
  <main class="hero">
    <EscapeTitle/>
    <NextStop/>
    <RouterLink class="explore" :to="signedIn ? '/planner' : '/explore'" :view-transition="!reducedMotion.matches">
      探索目的地
      <svg viewBox="0 0 36 16" aria-hidden="true">
        <path class="shaft" d="M1 8h33"/>
        <path class="tip" d="m28 2 6 6-6 6"/>
      </svg>
    </RouterLink>
  </main>
  <footer class="scene-controls">
    <template v-if="scene">
    <div class="film-bar">
      <button v-if="!failed" type="button" class="player" :title="playing ? '暂停短片（空格）' : '播放短片（空格）'" :aria-label="playing ? '暂停短片' : '播放短片'" @click="toggleVideo">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path :d="playing ? 'M6 4h4v16H6z M14 4h4v16h-4z' : 'M6 4 20 12 6 20z'"/></svg>
      </button>
      <div class="film-info">
        <span :key="scene.name" class="film-name">{{ scene.name }}</span>
        <a v-if="scene.credit" :href="scene.url" target="_blank" rel="noopener">
          <img v-if="scene.logo" :src="scene.logo" alt="影视飓风" width="64" height="19">
          <template v-else>© {{ scene.credit }}</template>
        </a>
        <button v-if="failed" class="retry" @click="retryLibrary">视频暂不可用 · 重试</button>
      </div>
    </div>
    <div v-if="scenes.length > 1" class="reel">
      <button type="button" class="step" aria-label="上一段风景" @click="step(-1)">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="m15 5-7 7 7 7"/></svg>
      </button>
      <FilmWheel :films="scenes" :index="index" :progress="progress" @select="selectFilm"/>
      <button type="button" class="step" aria-label="下一段风景" @click="step(1)">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="m9 5 7 7-7 7"/></svg>
      </button>
    </div>
    <button class="immersive" type="button" :title="clean ? '退出纯享（Esc）' : '纯享画面'" :aria-label="clean ? '退出纯享' : '纯享画面'" :aria-pressed="clean" @click="clean=!clean">
      <svg viewBox="0 0 24 24" aria-hidden="true"><path :d="clean ? 'M9 3v6H3m12-6v6h6M3 15h6v6m6 0v-6h6' : 'M3 9V3h6m6 0h6v6M3 15v6h6m6 0h6v-6'"/></svg>
    </button>
    </template>
  </footer>
</div>
</template>
