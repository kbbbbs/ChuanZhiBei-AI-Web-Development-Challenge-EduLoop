<template>
  <svg class="course-art" viewBox="0 0 88 64" aria-hidden="true" focusable="false" :style="{ background: colors[tone][0] }">
    <g :stroke="colors[tone][1]" fill="none" stroke-width="0.9" opacity=".76">
      <path v-for="i in 16" :key="i"
        :d="tone % 2 ? `M-4 ${i*4} Q21 ${72-i*2} 45 ${i*2+10} T96 ${42-i*2}` : `M-6 ${21+i*3} C22 ${68+i} 56 ${-30+i*2} 96 ${i*4}`" />
    </g>
    <circle :cx="tone % 2 ? 25 : 63" :cy="tone % 2 ? 18 : 15" r="7" :fill="colors[tone][2]"/>
  </svg>
</template>
<script setup>
import { computed } from 'vue'
const props = defineProps({ courseId: [Number, String] })
const colors = [
  ['#1a4b6c','#77e6d4','#ffdb90'], ['#42469b','#c4caff','#f8b395'],
  ['#2656bd','#9ce7ff','#b5f7d0'], ['#0b716a','#94eedb','#ffe8b3'],
  ['#974b3d','#ffb396','#ffdc98']
]
const tone = computed(() => Math.abs(Number(props.courseId) || 0) % colors.length)
</script>
<style scoped>
.course-art { display: block; width: 72px; border-radius: 9px; flex: none; }
</style>
