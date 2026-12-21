<script setup>
import { ref, onMounted } from 'vue';
import { consoleApi } from '../../features/console/api.js';
import ConsoleTrips from '../../features/console/ConsoleTrips.vue';
import ConsoleTools from '../../features/console/ConsoleTools.vue';
const user = ref(''), tab = ref('login'), credentials = ref({username:'',password:''}), error = ref(''), busy = ref(false);
async function authenticate() {
  busy.value = true; error.value = '';
  try {
    if (tab.value === 'register') await consoleApi('/api/account/register','POST',credentials.value);
    await consoleApi('/api/login','POST',credentials.value,true);
    user.value = (await consoleApi('/api/account/me')).username; credentials.value.password = '';
  } catch(e) { error.value = e.message; } finally { busy.value = false; }
}
async function logout() {
  try { await consoleApi('/api/logout','POST'); } catch {}
  user.value = ''; credentials.value = {username:'',password:''};
}
onMounted(async () => { try { user.value = (await consoleApi('/api/account/me')).username; } catch {} });
</script>
<template>
<header class="topbar"><div class="brand">旅行助手 <span class="dot">·</span> <span class="lite">接口测试台</span></div>
  <div class="who"><RouterLink to="/planner">← 行程工作台</RouterLink><span v-if="user">已登录：{{ user }}</span><button v-if="user" class="secondary sm" @click="logout">退出</button></div></header>
<main class="wrap"><p v-if="error" class="status err" role="alert">{{ error }}</p>
  <section v-if="!user" class="card auth"><h1>旅行助手</h1><div class="authtabs">
    <button v-for="[k,l] in [['login','登录'],['register','注册']]" :key="k" :class="['authtab',{active:tab === k}]" @click="tab = k; error = ''">{{ l }}</button></div>
    <form class="authform active" @submit.prevent="authenticate"><label>用户名<input v-model="credentials.username" autocomplete="username" required></label>
      <label>密码<input v-model="credentials.password" type="password" :autocomplete="tab === 'login' ? 'current-password' : 'new-password'" required></label>
      <button :disabled="busy">{{ tab === 'login' ? '登录' : '注册' }}</button></form></section>
  <template v-else><ConsoleTrips/><ConsoleTools/></template>
</main>
</template>

