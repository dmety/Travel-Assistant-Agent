<script setup>
import GlassLettering from './GlassLettering.vue'
</script>

<template>
  <GlassLettering class="escape-title" :width="464" :height="142" role="img" aria-label="出逃计划">
    <!-- Each hand-lettered glyph has its own baseline and landing point. -->
    <g class="glyphs" transform="rotate(-5 220 66) skewX(-8) translate(10 0)" fill="none"
       stroke="currentColor" stroke-width="12" stroke-linecap="round" stroke-linejoin="round">
      <g transform="translate(43 18) rotate(-5 40 45)">
        <path class="letter" d="M12 19 11 43Q40 42 69 38L71 14 M41 6 39 80 M6 63 5 86Q39 82 75 80L77 55"/>
      </g>
      <g transform="translate(140 22) rotate(4 40 45)">
        <path class="letter" d="M6 8 13 14 M4 39 18 37 13 67 4 80 M13 68C28 66 40 88 86 77
          M43 5C44 34 47 48 30 60 M26 17 31 23 M26 45 41 37
          M61 4 59 51Q58 65 80 57 M78 14 72 22 M72 37 80 43"/>
      </g>
      <g transform="translate(239 16) rotate(-3 40 45)">
        <path class="letter" d="M11 9 21 18 M3 38 20 36 18 74 34 61 M36 37Q57 34 81 34 M60 6Q57 42 58 85"/>
      </g>
      <g transform="translate(337 23) rotate(5 40 45)">
        <path class="letter" d="M3 33 50 21 M16 6Q21 56 43 74L49 64 M38 6 43 9 M40 39Q29 58 4 72
          M61 22 59 53 M81 5 79 74Q79 86 62 79"/>
      </g>
    </g>
    <g>
      <path class="spark" fill="currentColor" d="M15 47Q19 29 24 47Q40 51 24 55Q19 75 15 55Q-3 51 15 47M30 25l3 7 7 2-7 3-3 7-3-7-7-3 7-2Z"/>
      <path class="trail" fill="none" stroke="currentColor" stroke-width="4" stroke-linecap="round" pathLength="100"
          d="M124 132C187 117 245 120 313 111S413 134 387 134C363 134 398 109 448 85"/>
      <g transform="translate(35 4)">
        <g class="plane" fill="currentColor">
          <path d="M393 71 438 44 427 87 414 77 429 54 408 74Z"/>
          <path d="M412 79 411 88 418 82Z"/>
        </g>
      </g>
    </g>
  </GlassLettering>
</template>

<style scoped>
.escape-title {
  width: clamp(216px, 24vw, 408px);
  margin: 0 auto clamp(14px, 2.1svh, 26px);
  --start: .08s;
  --shine: 1s;
}
@media (max-height: 500px) {
  .escape-title { width: min(45svh, 210px); margin-bottom: 8px; }
}
@media (prefers-reduced-motion: no-preference) {
  .spark, .plane { transform-box: fill-box; }
  .spark { animation: pop .42s .61s both; transform-origin: center; }
  @keyframes pop {
    from { transform: scale(0) rotate(-30deg); }
    60% { transform: scale(1.23) rotate(8deg); }
  }
  .trail { stroke-dasharray: 100; animation: draw .91s .8s linear both; }
  @keyframes draw { from { stroke-dashoffset: 100; } to { stroke-dashoffset: 0; } }
  .plane { animation: takeoff .96s .8s linear both; transform-origin: center; }
  @keyframes takeoff {
    0% { opacity: 0; transform: translate(-325px,60px) rotate(35deg) scale(.2); }
    13% { opacity: 1; }
    55% { transform: translate(-110px,38px) rotate(43deg) scale(.64); }
    67% { transform: translate(-52px,54px) rotate(95deg) scale(.68); }
    73% { transform: translate(-61px,64px) rotate(215deg) scale(.6); }
    80% { transform: translate(-73px,52px) rotate(340deg) scale(.68); }
    94% { transform: translate(5px,-4px) rotate(358deg) scale(1.15); }
    100% { transform: rotate(360deg); }
  }
}
</style>
