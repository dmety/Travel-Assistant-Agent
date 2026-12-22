<script setup>
import { ref, onMounted } from 'vue'
import clip from '../../assets/discover/wild.mp4'
import poster from '../../assets/discover/wild.jpg'
import PaperLines from '../../components/PaperLines.vue'
import AccountMenu from '../../components/AccountMenu.vue'
import CityDialog from './CityDialog.vue'


const video = ref(null)
const muted = ref(true)
const picker = ref(null)
function toggleVideo() {
  const el = video.value
  if (el.paused) el.play().catch(() => {})
  else el.pause()
}
onMounted(() => {
  if (matchMedia('(prefers-reduced-motion: reduce)').matches) video.value.pause()
})
</script>
<template>
<div class="page">
  <div class="bg" aria-hidden="true">
    <PaperLines />
  </div>
  <header class="nav">
    <div class="home-brand"><svg viewBox="0 0 64 64" aria-hidden="true">
<defs>
    <!-- 纸色宽线：在等高线上刻出山径的槽，让两条线不相撞 -->
    <path id="home-ridge" d="M14 16 L22 24 L18 33 L30 38 L40 48"/>
  </defs>

<!-- 印框：圆角方印，右下 45 度斜切 -->
  <path d="M15 3.5 H49 A11.5 11.5 0 0 1 60.5 15 V40 L40 60.5 H15 A11.5 11.5 0 0 1 3.5 49 V15 A11.5 11.5 0 0 1 15 3.5 Z"
        fill="var(--paper)" stroke="var(--pine)" stroke-width="3.2" stroke-linejoin="round"/>

  <!-- 三道等高线：由外向内收拢，线宽与透明度递减 -->
  <g fill="none" stroke="var(--pine)" stroke-linecap="round">
    <path d="M11 48 C14 32 22 21 31 21 C40 21 48 32 51 48" stroke-width="2.7"/>
    <path d="M18 48 C20 37 25 30 31 30 C37 30 42 37 44 48" stroke-width="2.2" opacity=".82"/>
    <path d="M25 48 C26 42 28 38 31 38 C34 38 36 42 37 48" stroke-width="1.8" opacity=".62"/>
  </g>

  <!-- 切口处的第二道刻线，强调「被切开」而非圆角矩形 -->
  <path d="M44.5 55.5 L55.5 44.5" fill="none" stroke="var(--pine)" stroke-width="1.3" opacity=".45" stroke-linecap="round"/>

  <!-- 山径：先纸色刻槽，再赤陶细线 -->
  <use href="#home-ridge" fill="none" stroke="var(--paper)" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/>
  <use href="#home-ridge" fill="none" stroke="var(--clay)" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>

  <!-- 起点：空心小环；终点：实心落点 + 纸色内点，与印框呼应 -->
  <circle cx="14" cy="16" r="2.5" fill="var(--paper)" stroke="var(--clay)" stroke-width="1.8"/>
  <circle cx="40" cy="48" r="4.6" fill="var(--clay)"/>
  <circle cx="40" cy="48" r="1.6" fill="var(--paper)"/>
    </svg>旅行助手</div>
    <AccountMenu><RouterLink to="/login">登录</RouterLink></AccountMenu>
  </header>
  <main class="hero">
      <div class="pill" >
        <video ref="video" :src="clip" :poster="poster" :muted="muted" loop playsinline autoplay preload="auto"></video>

        <button type="button" class="ico l" aria-label="暂停或播放" @click="toggleVideo"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"><path d="M3 9h11a3 3 0 1 0-3-3"/><path d="M3 13h15a3 3 0 1 1-3 3"/><path d="M3 17h6"/></svg></button>
        <button type="button" class="ico r" aria-label="切换静音" @click="muted = !muted" :aria-pressed="muted"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M4 9.5h3.2L12 5.5v13l-4.8-4H4z"/><path class="w1" :opacity="muted ? .25 : 1" d="M15.5 9.2a4 4 0 0 1 0 5.6"/><path class="w2" :opacity="muted ? .25 : 1" d="M18 6.8a7.4 7.4 0 0 1 0 10.4"/></svg></button>
      </div>
    <h1>下一站，去哪儿？</h1>
    <footer class="foot">
    <i class="rule"></i>
    <button class="btn" @click="picker.open()">探索目的地　→</button>
    <i class="rule"></i>
  </footer>
  </main>
  <CityDialog ref="picker"/>
</div>
</template>
