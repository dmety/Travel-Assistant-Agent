<script setup>
import { computed, reactive, ref, onMounted, onUnmounted } from 'vue';
import AccountMenu from '../../components/AccountMenu.vue';
import { useRoute, useRouter } from 'vue-router';
import EscapeTitle from '../home/EscapeTitle.vue';
import { deviceQuality, sourceFor } from '../home/playback.js';
import { currentFilm, fallback, filmFromFile } from '../home/films.js';
import { useTheme } from '../../composables/useTheme.js';
import { http } from '../../services/http.js';

const { mode, cycle, dark } = useTheme();
const film = ref(currentFilm())
const video = ref()
const quality = deviceQuality()
const videoUrl = computed(() => film.value && sourceFor(film.value,quality).src)
const playing = ref(false)
const autoplay = !matchMedia('(prefers-reduced-motion: reduce)').matches && !navigator.connection?.saveData
const controller = new AbortController()
onMounted(async () => {
  if (film.value) return
  try {
    const { data } = await http.get('/api/attractions/home-films', { signal:controller.signal, timeout:3500 })
    if (Array.isArray(data) && data.length) film.value = filmFromFile(data[Math.floor(Math.random()*data.length)])
  } catch { /* 素材库离线时使用内置风景 */ }
  film.value ??= fallback
})
onUnmounted(() => controller.abort())
function toggleFilm() {
  if (playing.value) video.value.pause()
  else video.value.play().catch(() => { playing.value=false })
}
const themes = { auto: '跟随系统', light: '浅色', dark: '深色' };
const route = useRoute();
const router = useRouter();
// 从图鉴发起操作时，取消登录也能回到原来的城市和景区。
const previous = window.history.state?.back
const fromAtlas = typeof previous === 'string' && /^\/explore(?:\?|$)/.test(previous)
const intent = computed(() => {
  if (typeof route.query.next !== 'string') return ''
  const target = new URL(nextPath(),location.origin)
  if (target.pathname === '/explore') return '登录后查看景区详情'
  if (target.pathname !== '/planner') return ''
  const city = target.searchParams.get('city')
  return city && city.length <= 12 ? '登录后继续规划'+city+'行程' : '登录后进入行程工作台'
})
const tab = computed(() => route.query.mode === 'register' ? 'register' : 'login');
const tabs = [
  { key: 'login', id: 'tabLogin', prefix: 'l', label: '登录', heading: '欢迎回来' },
  { key: 'register', id: 'tabRegister', prefix: 'r', label: '注册', heading: '初次见面' }
];
const fields = reactive({
  login: { username: '', password: '' },
  register: { username: '', password: '' }
});
const visible = ref({ login: false, register: false });
const message = ref('');
const kind = ref('');
const busy = ref(false);

async function switchTab(value, keyboard = false) {
  if (value === tab.value) return;
  message.value = '';
  visible.value[tab.value] = false;
  await router.replace({
    path: route.path, hash: route.hash,
    query: { ...route.query, mode: value === 'register' ? 'register' : undefined }
  });
  if (keyboard) document.getElementById(tabs.find(item => item.key === value).id)?.focus();
}

function nextPath() {
  const value = new URLSearchParams(location.search).get('next');
  try {
    if (value?.startsWith('/')) {
      const url = new URL(value, location.origin);
      if (url.origin === location.origin) return url.pathname + url.search + url.hash;
    }
  } catch {}
  return '/planner';
}
function show(text, type) { message.value = text; kind.value = type; }
async function signIn(credentials) {
  const r = await http.post('/api/login', new URLSearchParams(credentials));
  if (r.status >= 300) throw new Error(r.data?.error || r.data?.message || '用户名或密码错误');
}
async function submit(which) {
  if (busy.value) return;
  const form = fields[which];
  const credentials = { username: form.username.trim(), password: form.password };
  if (!credentials.username || !credentials.password) return show('请填写用户名和密码', 'err');
  if (which === 'register' && !/^[A-Za-z0-9_]{3,32}$/.test(credentials.username))
    return show('用户名请用 3–32 位字母、数字或下划线', 'err');
  if (which === 'register' && (credentials.password.length < 8 || !/[A-Za-z]/.test(credentials.password) || !/[0-9]/.test(credentials.password)))
    return show('密码至少 8 位，且同时包含字母和数字', 'err');
  busy.value = true; message.value = '';
  try {
    if (which === 'register') {
      const r = await http.post('/api/account/register', credentials);
      if (r.status >= 300) throw new Error(r.data?.error || r.data?.message || '注册失败');
    }
    try { await signIn(credentials); }
    catch (e) {
      if (which === 'register') {
        await switchTab('login'); fields.login.username = credentials.username;
        show('账号已创建，请直接登录', 'ok'); return;
      }
      throw e;
    }
    try { sessionStorage.clear(); } catch {}
    show('登录成功，正在进入…', 'ok'); location.replace(nextPath());
  } catch (e) { show(e.isAxiosError ? '暂时无法连接，请稍后再试' : e.message, 'err'); }
  finally { busy.value = false; }
}
function continueTrip() {
  if (route.query.next && !('stay' in route.query) && !busy.value) location.replace(nextPath());
}
</script>

<template>
  <div class="account" :class="{ dark, registering: tab === 'register' }">
    <aside class="landscape">
      <video v-if="film" ref="video" :src="videoUrl" :poster="film.image" muted loop playsinline
        :autoplay="autoplay" :preload="autoplay?'auto':'none'" @playing="playing=true" @pause="playing=false"
        @error="film.video!==fallback.video && (film=fallback)" />
      <div v-if="film" class="shot">
        <button type="button" :aria-label="playing?'暂停背景视频':'播放背景视频'" @click="toggleFilm">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" stroke="none" :d="playing?'M6 4h4v16H6zM14 4h4v16h-4z':'M6 3v18l15-9z'"/></svg>
        </button>
        {{film.name}}
        <a v-if="film.credit" :href="film.url" target="_blank" rel="noopener noreferrer">
          <img v-if="film.logo" :src="film.logo" :alt="film.credit" width="64" height="19">
          <template v-else>{{film.credit}}</template>
        </a>
      </div>
    </aside>
    <header>
      <button v-if="fromAtlas" type="button" class="back" @click="router.back()">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20 12H4m7-7-7 7 7 7"/></svg>
        返回图鉴
      </button>
      <RouterLink v-else to="/" class="back">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20 12H4m7-7-7 7 7 7"/></svg>
        返回首页
      </RouterLink>
      <button class="theme" type="button" @click="cycle" :aria-label="'切换外观，当前' + themes[mode]">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <g v-if="mode === 'auto'"><circle cx="12" cy="12" r="9"/><path fill="currentColor" d="M12 3a9 9 0 0 1 0 18Z"/></g>
          <g v-else-if="dark"><path d="M20 14A9 9 0 0 1 10 4a9 9 0 1 0 10 10Z"/></g>
          <g v-else><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5"/></g>
        </svg>
        <span class="theme-tip">{{ themes[mode] }}</span>
      </button>
      <AccountMenu @signed-in="continueTrip" />
    </header>

    <div class="login-mark"><EscapeTitle /></div>
    <main>
      <div class="auth">
        <h1 class="words">
          <span v-for="item in tabs" :key="item.key" :aria-hidden="tab !== item.key">{{ item.heading }}</span>
        </h1>
        <div class="tabs" role="tablist" aria-label="登录或注册"
             @keydown.left.prevent="!busy && switchTab(tab === 'login' ? 'register' : 'login', true)"
             @keydown.right.prevent="!busy && switchTab(tab === 'login' ? 'register' : 'login', true)">
          <button v-for="item in tabs" :key="item.key" :id="item.id" type="button" role="tab"
                  :disabled="busy" :aria-selected="tab === item.key" :tabindex="tab === item.key ? 0 : -1"
                  :aria-controls="item.key + 'Form'" @click="switchTab(item.key)">{{ item.label }}</button>
        </div>

        <div class="panels">
          <form v-for="item in tabs" :key="item.key" :id="item.key + 'Form'" role="tabpanel"
                :aria-labelledby="item.id" :inert="tab !== item.key" :aria-hidden="tab !== item.key"
                @submit.prevent="submit(item.key)" novalidate>
            <label :for="item.prefix + 'User'">用户名</label>
            <input :id="item.prefix + 'User'" v-model="fields[item.key].username" name="username"
                   autocomplete="username" autocapitalize="none" spellcheck="false" :readonly="busy"
                   :placeholder="item.key === 'login' ? '请输入用户名' : '3–32 位字母、数字或下划线'" required>
            <label :for="item.prefix + 'Pass'">密码</label>
            <div class="pw">
              <input :id="item.prefix + 'Pass'" v-model="fields[item.key].password" name="password"
                     :type="visible[item.key] ? 'text' : 'password'" :readonly="busy"
                     :autocomplete="item.key === 'login' ? 'current-password' : 'new-password'"
                     :placeholder="item.key === 'login' ? '请输入密码' : '至少 8 位，包含字母和数字'" required>
              <button class="peek" type="button" :aria-label="visible[item.key] ? '隐藏密码' : '显示密码'"
                      @click="visible[item.key] = !visible[item.key]">
                <svg viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M2 12Q12-3 22 12Q12 27 2 12Z"/><circle cx="12" cy="12" r="3"/>
                  <path class="slash" :class="{ shown: !visible[item.key] }" d="M4 4l16 16"/>
                </svg>
              </button>
            </div>
            <button class="submit" :aria-busy="busy" type="submit" :disabled="busy">
              {{ busy ? '请稍候…' : item.key === 'login' ? '登录' : '注册并登录' }}
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 12h16m-7-7 7 7-7 7"/></svg>
            </button>
          </form>
        </div>
        <div class="message" role="status" :class="kind"><span v-if="message">{{ message }}</span><span v-else-if="intent" class="intent">{{ intent }}</span></div>
        <div class="demo">
          <button v-if="fromAtlas" type="button" @click="router.back()">继续浏览图鉴</button>
          <RouterLink v-else to="/explore">免登录体验</RouterLink>
        </div>
      </div>
    </main>
  </div>
</template>
