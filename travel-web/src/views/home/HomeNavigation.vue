<script setup>
import AccountMenu from '../../components/AccountMenu.vue'

const emit = defineEmits(['session'])
const profile = 'M16.25 7.6a4.25 4.25 0 1 1-8.5 0 4.25 4.25 0 1 1 8.5 0ZM4.2 20.5c.65-3.65 3.45-5.75 7.8-5.75s7.15 2.1 7.8 5.75'
</script>

<template>
  <header class="nav">
    <AccountMenu @session="emit('session', $event)">
      <template #avatar>
        <svg class="profile-mark" viewBox="0 0 24 24" aria-hidden="true"><path :d="profile"/></svg>
      </template>
      <RouterLink to="/login" class="login" aria-label="登录" title="登录">
        <svg class="profile-mark" viewBox="0 0 24 24" aria-hidden="true"><path :d="profile"/></svg>
      </RouterLink>
    </AccountMenu>
  </header>
</template>
