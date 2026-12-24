<template>
  <div v-if="teachingObjective || instructions?.trim()" class="guide">
    <details v-if="compact || instructions?.length > 100">
      <summary>{{ instructions?.length > 100 ? '查看完整操作说明' : '查看学习目标与说明' }}</summary>
      <p v-if="teachingObjective">{{ teachingObjective }}</p>
      <p v-if="instructions">{{ instructions }}</p>
    </details>
    <template v-else>
      <p v-if="teachingObjective">{{ teachingObjective }}</p>
      <p v-if="instructions?.trim() && instructions.trim() !== teachingObjective">{{ instructions }}</p>
    </template>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({ objective: String, instructions: String, compact: Boolean })
const teachingObjective = computed(() => {
  const text = props.objective?.trim()
  // R19Generation uses this fallback when a lesson slot has no explicit learning objective.
  return /^完成本小节的教学目标[。.]?$/.test(text) ? '' : text
})
</script>

<style scoped>
.guide { overflow-wrap: anywhere; line-height: 1.75; color: var(--text-subtle); font-size: var(--text-sm); }
.guide p { margin: 0; white-space: pre-line; }
.guide > p:first-child { color: var(--text-body); font-size: var(--text-md); }
summary { color: var(--accent); width: fit-content; cursor: pointer; padding-block: 3px; }
details p { margin-top: 5px; border-inline-start: 2px solid var(--line-accent); padding-inline-start: 12px; }
</style>
