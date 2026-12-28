<template>
  <h1>
    <span class="label">下一站，去哪儿？</span>
    <svg viewBox="0 0 720 120" aria-hidden="true">
      <g transform="translate(8 0) skewX(-7)" fill="none" stroke="currentColor"
         stroke-width="11.5" stroke-linecap="round" stroke-linejoin="round">
        <path d="M7 25Q48 20 92 20 M49 25Q46 70 48 103 M52 49Q72 57 84 69"/>
        <path d="M107 61Q147 56 183 57" transform="rotate(1 145 60)"/>
        <g transform="translate(198 10) rotate(-3 47 48)">
          <path d="M16 7 22 15 M3 30 42 25 M10 45 15 62 M35 40 24 74 M1 82 34 73 M65 5 62 52 M65 28 92 25 M48 56 49 94 M50 56 90 51 87 90 M50 91 87 88"/>
        </g>
        <path d="M320 85Q320 98 309 106" stroke-width="13"/>
        <g transform="translate(345 10) rotate(2 44 46)">
          <path d="M14 25Q45 21 76 20 M46 5 45 47 M3 52Q47 46 89 46 M42 52Q31 71 14 87L78 80 M66 64 85 91"/>
        </g>
        <g transform="translate(450 13) rotate(-3 44 44)" stroke-width="9.5">
          <path d="M1 24 2 70 M2 25 22 22 21 64 3 67 M34 11 62 9 59 80Q58 94 44 85 M43 13Q44 63 28 84 M32 35 58 32 M31 56 57 53 M74 11 73 93 M74 11 97 7 87 36Q108 67 84 69"/>
        </g>
        <path d="M587 26Q592 79 558 99 M616 18Q611 61 612 83C613 101 647 94 650 77"/>
        <g>
          <path d="M661 37C665 6 711 10 707 37C704 54 681 52 679 72"/>
          <path d="M676 94v1" stroke-width="15"/>
        </g>
      </g>
    </svg>
  </h1>
</template>

<style scoped>
h1 {
  position: relative;
  width: min(47vw, 870px);
  margin-inline: auto;
}
svg {
  display: block;
  width: 100%;
  overflow: visible;
  filter: drop-shadow(0 2px 7px #03192b88);
}
.label {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
  white-space: nowrap;
}
@media (max-width: 780px) {
  h1 { width: min(80vw, 94svh); }
}
@media (max-height: 500px) {
  h1 { max-width: 95svh; }
}
</style>
