<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { http } from '../services/http.js'

// 工作台已有当前用户，其余入口按服务端会话显示头像。
const props = defineProps({ username: String })
const emit = defineEmits(['signed-in', 'session'])
const current = ref('')
const name = computed(() => props.username ?? current.value)
const root = ref(null)
const trigger = ref(null)
const open = ref(false)
const pending = ref(false)
const error = ref('')
let request

async function refresh() {
  if (props.username !== undefined || pending.value) return
  request?.abort()
  request = new AbortController()
  try {
    const { status, data } = await http.get('/api/account/me', { signal: request.signal })
    current.value = status === 200 ? data?.username || '' : ''
    emit('session', Boolean(current.value))
    if (current.value) emit('signed-in')
    else open.value = false
  } catch {
    // 网络中断时保留原有入口，避免误判会话已退出。
  }
}

function restore(event) {
  if (!event.persisted) return
  open.value = false
  if (props.username !== undefined) location.reload()
  else refresh()
}
function outside(event) {
  if (!root.value?.contains(event.target)) open.value = false
}
function escape() {
  open.value = false
  trigger.value?.focus()
}
async function logout() {
  if (pending.value) return
  pending.value = true
  error.value = ''
  request?.abort()
  try {
    const { status, data } = await http.post('/api/logout', null, { timeout: 10000 })
    if (status !== 401 && !(status === 200 && data?.loggedOut)) {
      throw new Error('logout failed')
    }
    try { sessionStorage.clear() } catch {}
    location.replace('/login')
  } catch {
    pending.value = false
    error.value = '未能退出，请重试'
  }
}
onMounted(() => {
  refresh()
  window.addEventListener('pageshow', restore)
  window.addEventListener('focus', refresh)
  document.addEventListener('pointerdown', outside)
  document.addEventListener('focusin', outside)
})
onUnmounted(() => {
  request?.abort()
  window.removeEventListener('pageshow', restore)
  window.removeEventListener('focus', refresh)
  document.removeEventListener('pointerdown', outside)
  document.removeEventListener('focusin', outside)
})
</script>

<template>
  <div v-if="name" ref="root" class="account-menu" @keydown.esc="escape">
    <button ref="trigger" type="button" class="avatar-trigger" :aria-expanded="open"
            :aria-label="name + ' 的账号菜单'" @click="open = !open">
      <slot name="avatar"><span>{{ name.slice(0, 1).toUpperCase() }}</span></slot>
      <svg class="account-chevron" width="14" height="14" viewBox="0 0 16 16" aria-hidden="true">
        <path d="m4 6 4 4 4-4" stroke="currentColor" fill="none" stroke-width="1.6" stroke-linecap="round"/>
      </svg>
    </button>
    <Transition name="account-pop">
      <div v-if="open" class="account-options">
        <strong>{{ name }}</strong>
        <RouterLink v-if="username === undefined" to="/planner">行程工作台</RouterLink>
        <RouterLink to="/settings">个人中心</RouterLink>
        <button type="button" :disabled="pending" @click="logout">
          {{ pending ? '正在退出…' : '退出登录' }}
        </button>
        <small v-if="error" role="alert">{{ error }}</small>
      </div>
    </Transition>
  </div>
  <slot v-else />
</template>

<style scoped>
.account-menu { position: relative; font: 14px/1.5 system-ui, sans-serif; }
.avatar-trigger {
  display: flex; align-items: center; gap: 5px; padding: 3px; cursor: pointer;
  border: none; border-radius: 22px; background: transparent; color: inherit;
}
.avatar-trigger span {
  display: grid; place-items: center; width: 34px; height: 34px;
  border-radius: 50%; font: 600 16px system-ui; background: var(--ink, #222); color: var(--paper, white);
}
.avatar-trigger .account-chevron { width: 14px; height: 14px; transition: transform .25s; }
.avatar-trigger[aria-expanded="true"] .account-chevron { transform: rotate(180deg); }
.account-options {
  position: absolute; right: 0; top: calc(100% + 8px); z-index: 5; width: 180px;
  padding: 7px; border-radius: 16px; background: var(--surface, white);
  color: var(--ink, #222); box-shadow: 0 8px 32px #0002, 0 0 0 1px #8882;
}
.account-options strong {
  display: block; padding: 9px 12px; overflow: hidden; white-space: nowrap;
  text-overflow: ellipsis; border-bottom: 1px solid #8883; margin-bottom: 4px;
}
.account-options :is(a, button) {
  display: block; width: 100%; text-align: left; padding: 10px 12px; font: inherit;
  background: none; border: 0; color: inherit; border-radius: 10px;
  cursor: pointer; transition: background .2s;
}
.account-options :is(a, button):hover { background: #8882; opacity: 1; }
.account-options small { display: block; padding: 6px 12px; color: var(--error, #a33023); }
@media (prefers-reduced-motion: no-preference) {
  .account-pop-enter-active, .account-pop-leave-active { transition: opacity .18s, transform .22s; }
  .account-pop-enter-from, .account-pop-leave-to { opacity: 0; transform: translateY(-6px); }
}
</style>
