<script setup>
defineProps({ photo: { type: Object, required: true } })
</script>

<template>
  <div class="photo-caption">
    <span>
      <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7">
        <path d="M20 10c0 5-8 12-8 12S4 15 4 10a8 8 0 1 1 16 0Z"/><circle cx="12" cy="10" r="2.7"/>
      </svg>
      {{ photo.city === photo.name ? photo.city : photo.city + ' · ' + photo.name }}
    </span>
    <small>
      <a :href="'https://commons.wikimedia.org/wiki/File:' + photo.file" target="_blank" rel="noopener">© {{ photo.author }}</a>
      · <a :href="'https://creativecommons.org/licenses/' + photo.license + '/'" target="_blank" rel="noopener">CC {{ photo.license.toUpperCase().replace('/', ' ') }}</a>
      · 裁切
    </small>
  </div>
</template>

<style scoped>
.photo-caption { color: #fffef7; text-shadow: 0 1px 4px #0005; }
span { display: flex; align-items: center; gap: 7px; font-size: 15px; letter-spacing: .04em; font-weight: 550; }
svg { width: 16px; height: 16px; }
small { display: block; margin-top: 6px; font: 12px/1.5 system-ui, sans-serif; color: #ffffffed; }
a { text-decoration: none; color: inherit; }
a:hover { text-decoration: underline; }
@media (max-width: 540px) {
  span { font-size: 14px; }
  small { font-size: 11px; }
}
</style>
