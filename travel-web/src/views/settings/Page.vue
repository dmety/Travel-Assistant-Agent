<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useTheme } from '../../composables/useTheme.js'
import { http } from '../../services/http.js'
import { highlights } from '../../features/planner/discovery.js'
import HomeBrand from '../home/HomeBrand.vue'
import PhotoCaption from '../home/PhotoCaption.vue'

const { mode, dark, cycle } = useTheme()
const themes = { auto:'跟随系统', light:'浅色', dark:'深色' }
const view = computed(() => highlights.find(p => p.name === (dark.value ? '西湖' : '黄山风景区')))
const profile = ref(null)
const state = ref('loading')
const notify = ref(true)
const notice = ref('')
const signingOut = ref(false)
const badAvatar = ref(false)
let request
try { notify.value = localStorage.getItem('travel.notify') !== 'off' } catch {}

function toggleNotify() {
  notify.value = !notify.value
  try {
    localStorage.setItem('travel.notify', notify.value ? 'on' : 'off')
    notice.value = ''
  } catch {
    notice.value = '浏览器无法保存偏好，刷新后将恢复原设置。'
  }
}

async function refresh() {
  if (signingOut.value) return
  request?.abort()
  request = new AbortController()
  const { signal } = request
  if (!profile.value) state.value = 'loading'
  try {
    const {status,data} = await http.get('/api/account/me', {signal, timeout:8000})
    if (signal.aborted) return
    if (status === 200 && data?.username) {
      profile.value = data
      state.value = 'ready'
      badAvatar.value = false
    } else if (status === 401) {
      profile.value = null
      state.value = 'guest'
    } else throw new Error()
  } catch {
    if (!signal.aborted) state.value = 'error'
  }
}
onMounted(() => {
  refresh()
  window.addEventListener('focus', refresh)
})
onUnmounted(() => {
  request?.abort()
  window.removeEventListener('focus', refresh)
})
async function logout() {
  if (signingOut.value) return
  signingOut.value = true
  request?.abort()
  try {
    const { status, data } = await http.post('/api/logout', null, { timeout: 10000 })
    if (status !== 401 && !(status === 200 && data?.loggedOut)) throw new Error()
    try { sessionStorage.clear() } catch {}
    location.replace('/')
  } catch {
    signingOut.value = false
    notice.value = '未能退出登录，请检查网络后重试。'
  }
}
</script>

<template>
  <div class="settings" :class="{dark}">
    <aside class="postcard">
      <Transition name="scene">
        <img :key="view.image" class="landscape" :src="view.image" :alt="view.name" :style="{objectPosition:dark?'63% 50%':'58% 50%'}">
      </Transition>
      <RouterLink to="/" aria-label="出逃计划首页"><HomeBrand/></RouterLink>
      <PhotoCaption :photo="view"/>
    </aside>
    <main>
      <nav>
        <RouterLink :to="state==='guest'?'/':'/planner'">
          <svg class="ico" viewBox="0 0 24 24"><path d="M21 12H3m7-7-7 7 7 7"/></svg>
          {{ state==='guest'?'返回首页':'返回工作台' }}
        </RouterLink>
        <button id="themeBtn" type="button" @click="cycle" :aria-label="'切换外观，当前'+themes[mode]">
          <svg class="ico" viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M12 3a9 9 0 1 1 0 18Z" fill="currentColor"/></svg>
        </button>
      </nav>
      <section class="preferences">
        <h1>个人中心</h1>
        <div class="identity" role="status">
          <span id="avatar">
            <img v-if="state==='ready' && profile.avatarUrl && !badAvatar" :src="profile.avatarUrl" alt="" @error="badAvatar=true">
            <template v-else-if="state==='ready'">{{ profile.username.slice(0,1).toUpperCase() }}</template>
            <svg v-else class="ico" viewBox="0 0 24 24"><circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/></svg>
          </span>
          <template v-if="state==='ready'">
            <div class="account"><strong id="uname">{{profile.username}}</strong>
              <p id="urole">{{profile.role || '旅行者'}} · 已登录</p>
            </div>
            <button type="button" id="logoutBtn" :disabled="signingOut" @click="logout">{{signingOut?'退出中…':'退出登录'}}</button>
          </template>
          <template v-else-if="state==='guest'">
            <div class="account"><strong>访客</strong><p>登录后查看收藏和行程</p></div>
            <RouterLink to="/login?next=/settings">登录 ↗</RouterLink>
          </template>
          <template v-else-if="state==='error'">
            <div class="account">暂时无法读取账号</div><button @click="refresh">重试</button>
          </template>
          <p v-else>正在读取账号…</p>
        </div>
        <h2>外观</h2>
        <div id="themeSeg" role="group" aria-label="主题">
          <button v-for="(label,value) in themes" :key="value" :data-mode="value"
                  :aria-pressed="mode===value" @click="mode=value">
            <span class="sample" aria-hidden="true">
              <svg viewBox="0 0 180 76" preserveAspectRatio="xMidYMid slice">
                <circle v-if="value!=='dark'" cx="49" cy="29" r="10" fill="#fff6d1"/>
                <g v-if="value!=='light'" fill="#f6f3db">
                  <path d="M135 17a10 10 0 1 0 12 13 11 11 0 0 1-12-13Z"/>
                  <circle cx="115" cy="16" r="1.1"/><circle cx="159" cy="12" r=".85"/><circle cx="104" cy="27" r=".8"/>
                </g>
                <path d="M0 35 19 29 50 47 78 37 90 42 120 31 157 50 180 26V76H0" fill="currentColor" opacity=".32"/>
                <path d="M0 43 25 36 59 54 87 47 109 57 144 43 163 49 180 42V76H0" fill="currentColor" opacity=".58"/>
                <path d="M0 55 24 51 41 56 75 66 110 60 147 55 180 47V76H0" fill="currentColor"/>
              </svg>
            </span>
            <span class="option">{{label}}<svg v-if="mode===value" class="ico" viewBox="0 0 24 24"><path d="m5 12 5 5 9-10"/></svg></span>
          </button>
        </div>
        <div class="setting">
          <div><h2>协作动态通知</h2><p>成员投票、采纳和邀请</p></div>
          <button type="button" id="notifySwitch" role="switch" aria-label="协作动态通知" :aria-checked="notify" @click="toggleNotify"></button>
        </div>
        <details id="securityRow">
          <summary>账号安全</summary>
          <p>连续登录次数受限，默认每分钟最多尝试 8 次。使用公共设备后，请记得退出登录。</p>
        </details>
        <details id="aboutRow">
          <summary>关于出逃计划</summary>
          <p>出逃计划 v1.0 · 旅行助手「游小满」</p>
          <RouterLink to="/explore">浏览实景图鉴 ↗</RouterLink>
        </details>
        <p class="footnote" role="status">{{notice || '外观和通知偏好仅保存在当前浏览器。'}}</p>
      </section>
    </main>
  </div>
</template>
