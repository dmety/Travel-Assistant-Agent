<script setup>
const strokes = Array.from({length:15}, (_,i) => {
  const x = -260 + i * 118
  return { d: `M${x} 1010 C ${x+160} 760, ${x+40} 520, ${x+330} 300 S ${x+520} 40, ${x+700} -60`, width:1.2+i%4*.9, opacity:.55+i%3*.15 }
})
</script>

<template>
  <svg viewBox="0 0 1440 960" preserveAspectRatio="none">
    <path v-for="s in strokes" :key="s.d" :d="s.d" :stroke-width="s.width" :opacity="s.opacity"/>
  </svg>
</template>
