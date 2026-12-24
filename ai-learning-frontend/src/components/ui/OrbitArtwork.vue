<template>
  <svg class="orbit-art" viewBox="0 0 640 380" aria-hidden="true" focusable="false" fill="none">
    <defs>
      <linearGradient :id="ink" x1="0" y1="0.2" x2="1" y2="0.8">
        <stop stop-color="#97f9e3" /><stop offset=".35" stop-color="#74cfff" />
        <stop offset=".68" stop-color="#bac4ff" /><stop offset="1" stop-color="#88eeef" />
      </linearGradient>
      <radialGradient :id="ball" cx="28%" cy="18%" r="85%">
        <stop stop-color="#f4fffc" /><stop offset=".42" stop-color="#86ffe7" /><stop offset="1" stop-color="#1598be" />
      </radialGradient>
    </defs>
    <g transform="rotate(-14 320 190)">
      <g stroke="#baccff" opacity=".4" stroke-width=".8">
        <ellipse cx="320" cy="190" rx="304" ry="144" stroke-dasharray="4 6"/>
        <ellipse cx="320" cy="190" rx="272" ry="176" transform="rotate(26 320 190)" />
      </g>
      <g :stroke="'url(#'+ink+')'" stroke-width="1.15">
        <path v-for="(d,i) in ribbons" :key="i" :d="d" :opacity=".42 + .36 * (i % 7 === 0)" />
      </g>
      <g :fill="'url(#'+ball+')'">
        <circle cx="16" cy="190" r="8" /><circle cx="471" cy="65" r="13" />
        <circle cx="320" cy="190" r="16" /><circle cx="586" cy="260" r="6" />
      </g>
      <path fill="#fff" d="M199 54l3 11 11 3-11 3-3 11-3-11-11-3 11-3zM459 291l2 8 8 2-8 2-2 8-2-8-8-2 8-2z"/>
    </g>
  </svg>
</template>
<script>
// One family of closed curves keeps the mark sharp at both dashboard and poster scale.
const ribbons = Array.from({ length: 57 }, (_, i) => {
  const t = (i - 28) / 28
  const x = 91 + 43 * t, y = 184 + 38 * t
  const rise = 179 + 30 * Math.cos(Math.PI * t)
  return `M${x} ${y} C${x} ${y-rise} ${533-120*t} ${386+50*t} ${640-x} ${380-y}
          C${640-x} ${380-y-rise} ${107+120*t} ${386+50*t} ${x} ${y}Z`
})
</script>
<script setup>
import { useId } from 'vue'
const uid = useId()
const ink = 'orbit-ink-' + uid
const ball = 'orbit-ball-' + uid
</script>
<style scoped>
.orbit-art { pointer-events: none; display: block; overflow: visible; }
</style>
