<template>
  <svg class="home-brand" viewBox="0 -3 410 106" preserveAspectRatio="xMidYMid meet" role="img" aria-label="出逃计划"
       stroke="currentColor" stroke-width="12" stroke-linejoin="round" fill="none">
    <g transform="translate(7 0)">
      <path d="M12 14V44H78V14 M45 5V88 M7 61V88H83V61"/>
      <g transform="translate(100 0)">
        <path d="M4 10L19 24 M0 42H16V76L2 91 M16 76Q25 88 47 88H95"/>
        <path stroke-width="10.5" d="M47 5V40Q47 63 29 73 M29 17L37 30 M26 54L42 43
          M68 5V61Q68 70 77 70H93 M91 16L78 30 M78 44L92 55"/>
      </g>
      <path d="M212 10L227 24 M204 42H223V84L244 68 M239 39H294 M267 5V91"/>
      <g transform="translate(305 0)">
        <path d="M0 35L54 24 M15 5Q17 65 44 86L52 73 M48 44Q34 72 1 88
          M64 19V69 M85 5V80Q85 89 77 89H66" stroke-width="11"/>
        <path d="M33 7L45 16" stroke-width="10"/>
      </g>
    </g>
  </svg>
</template>

<style scoped>
.home-brand {
  display: block;
  flex: none;
  width: 4.6em;
  height: auto;
  overflow: visible;
}
.nav .home-brand { filter: drop-shadow(0 1px 4px #05192966); }
@media (hover: hover) and (prefers-reduced-motion: no-preference) {
  .home-brand:hover > g > * { animation: lift .45s ease-out; }
  .home-brand:hover > g > :nth-child(2) { animation-delay: .055s; }
  .home-brand:hover > g > :nth-child(3) { animation-delay: .11s; }
  .home-brand:hover > g > :nth-child(4) { animation-delay: .165s; }
  @keyframes lift {
    35% { translate: 0 -12px; }
    72% { translate: 0 3px; }
  }
}
</style>
