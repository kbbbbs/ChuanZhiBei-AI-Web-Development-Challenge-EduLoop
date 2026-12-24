<template>
  <div v-if="selected || cases.length" class="comparison">
    <div class="case-buttons" role="group" aria-label="比较条件">
      <button v-for="item in cases" :key="item.id" type="button" :aria-pressed="selected?.id === item.id"
        class="case-button" @click="choose(item)">{{ item.label }}</button>
    </div>
    <div v-if="selected" aria-live="polite">
      <dl class="metrics">
        <div v-for="metric in config.metrics" :key="metric.id">
          <dt>{{ metric.label }}</dt>
          <dd>{{ selected.values[metric.id] }} {{ metric.unit }}</dd>
        </div>
      </dl>
      <p>{{ selected.explanation }}</p>
    </div>
    <p v-else>请选择一个条件查看结果。</p>
    <el-button size="small" @click="reset">重新选择</el-button>
  </div>
  <p v-else role="status">此活动暂不可用。{{ fallback }}</p>
</template>

<script setup>
import { computed, shallowRef } from 'vue'

const props = defineProps({ config: Object, fallback: String })
const emit = defineEmits(['interaction', 'reset'])
const cases = computed(() => props.config?.cases || [])
const selected = shallowRef(null)

function choose(item) {
  if (selected.value?.id === item.id) return
  selected.value = item
  emit('interaction', item.id)
}

function reset() {
  selected.value = null
  emit('reset')
}
</script>

<style scoped>
.case-buttons, .metrics { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.case-button { color: var(--el-text-color-primary); background: var(--el-fill-color-light); border: 1px solid var(--el-border-color); border-radius: 6px; padding: 8px 12px; cursor: pointer; }
.case-button[aria-pressed="true"] { color: var(--el-color-primary); border-color: currentColor; }
.metrics div { padding: 8px 12px; background: var(--el-fill-color-light); border-radius: 6px; overflow-wrap: anywhere; }
dd { margin: 2px 0 0; font-weight: 600; }
</style>
