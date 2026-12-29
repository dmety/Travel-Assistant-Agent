<script setup>
import { useId } from 'vue'

defineProps({
  width: {type: Number, required: true},
  height: {type: Number, required: true}
})
const id = useId()
const mask = `url(#${id}-glass)`
</script>

<template>
  <span class="glass-lettering" :style="{ aspectRatio: width + ' / ' + height }">
    <span class="glass" :style="{ maskImage: mask, WebkitMaskImage: mask }"></span>
    <svg preserveAspectRatio="xMidYMid meet" :viewBox="`0 0 ${width} ${height}`" aria-hidden="true">
      <defs>
        <!-- Map the same strokes onto the background at every responsive size. -->
        <mask :id="id + '-glass'" maskUnits="objectBoundingBox" maskContentUnits="objectBoundingBox"
              x="0" y="0" width="1" height="1" style="mask-type:alpha">
          <g :transform="`scale(${1/width} ${1/height})`">
            <use :href="'#' + id"/>
          </g>
        </mask>
        <filter :id="id + '-rim'" x="-15%" y="-25%" width="130%" height="150%" color-interpolation-filters="sRGB">
          <feOffset in="SourceAlpha" dy="1.9" dx=".75" result="offset"/>
          <feComposite in="SourceAlpha" in2="offset" operator="out" result="edge"/>
          <feFlood flood-color="white" flood-opacity=".92"/>
          <feComposite in2="edge" operator="in" result="rim"/>
          <!-- Keep contrast outside the lettering so the film stays visible inside. -->
          <feGaussianBlur in="SourceAlpha" stdDeviation="2.5" result="blur"/>
          <feComposite in="blur" in2="SourceAlpha" operator="out" result="halo"/>
          <feFlood flood-color="#041627"/>
          <feComposite in2="halo" operator="in" result="shadow"/>
          <feComponentTransfer in="SourceGraphic" result="body">
            <feFuncA type="linear" slope=".32"/>
          </feComponentTransfer>
          <feMerge>
            <feMergeNode in="shadow"/>
            <feMergeNode in="body"/>
            <feMergeNode in="rim"/>
          </feMerge>
        </filter>
      </defs>
      <g :filter="`url(#${id}-rim)`">
        <g :id="id"><slot/></g>
      </g>
    </svg>
  </span>
</template>

<style scoped>
.glass-lettering {
  position: relative;
  display: block;
  pointer-events: none;
}
.glass-lettering svg {
  display: block;
  position: relative;
  width: 100%;
  height: 100%;
  overflow: visible;
  filter: drop-shadow(0 3px 5px #03182980);
}
.glass {
  position: absolute;
  inset: 0;
  background: linear-gradient(115deg, transparent 43%, #fffd 49%, transparent 55%) 100% 0 / 270% 100% no-repeat;
  --film: blur(.9px) contrast(.71) saturate(2.4) brightness(1.52);
  -webkit-backdrop-filter: var(--film);
  backdrop-filter: var(--film);
}
@supports not ((backdrop-filter: brightness(1.5)) or (-webkit-backdrop-filter: brightness(1.5))) {
  .glass { display: none; }
  .glass-lettering svg > g { filter: none; }
}
@media (prefers-reduced-motion: no-preference) {
  .glass { animation: reflect .88s var(--shine, 1s) ease-in-out both; }
  @keyframes reflect {
    from { opacity: 0; background-position: 100% 0; }
    25% { opacity: 1; }
    to { opacity: 1; background-position: 0 0; }
  }
  .glass-lettering :deep(.letter) {
    transform-box: fill-box;
    transform-origin: center bottom;
    animation: land .86s calc(var(--start, 0s) + var(--order, 0) * .085s) backwards;
  }
  .glass-lettering :deep(.glyphs > :nth-child(even)) { --tilt: 8deg; }
  .glass-lettering :deep(.glyphs > :nth-child(2)) { --order: 1; }
  .glass-lettering :deep(.glyphs > :nth-child(3)) { --order: 2; }
  .glass-lettering :deep(.glyphs > :nth-child(4)) { --order: 3; }
  @keyframes land {
    0% { transform: translateY(-62svh) rotate(var(--tilt, -9deg)) scale(.9,1.12); animation-timing-function: cubic-bezier(.3,0,.7,.62); }
    52% { transform: scale(1.07,.88); animation-timing-function: ease-out; }
    72% { transform: translateY(-18%) rotate(calc(var(--tilt, -9deg) * -.32)); animation-timing-function: ease-in; }
    88% { transform: scale(1.02,.97); }
    100% { transform: none; }
  }
}
</style>
