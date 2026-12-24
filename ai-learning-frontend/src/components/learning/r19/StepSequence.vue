<template>
  <div v-if="step" class="sequence">
    <p>第 {{ index + 1 }} / {{ steps.length }} 步</p>
    <div aria-live="polite">
      <h4>{{ step.title }}</h4>
      <p>{{ step.description }}</p>
      <dl>
        <div v-for="(row, rowIndex) in step.state" :key="rowIndex">
          <dt>{{ row.label }}</dt>
          <dd>{{ row.values.join('、') }}</dd>
        </div>
      </dl>
    </div>
    <div class="sequence-actions">
      <el-button size="small" :disabled="index === 0" @click="advance(-1)">上一步</el-button>
      <el-button size="small" :disabled="atEnd" @click="advance(1)">下一步</el-button>
      <el-button size="small" :disabled="atEnd && !playing" @click="playing ? pause() : play()">{{ playing ? '暂停' : '播放' }}</el-button>
      <el-button size="small" @click="reset">重置流程</el-button>
    </div>
  </div>
  <p v-else role="status">此活动暂不可用。{{ fallback }}</p>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'

const props = defineProps({ config: Object, fallback: String })
const emit = defineEmits(['interaction', 'reset'])
const steps = computed(() => props.config?.steps || [])
const index = ref(0)
const playing = ref(false)
const step = computed(() => steps.value[index.value])
const atEnd = computed(() => index.value >= steps.value.length - 1)
let timer

function advance(direction) {
  const next = index.value + direction
  if (next < 0 || next >= steps.value.length) return
  index.value = next
  emit('interaction', step.value.id)
  if (atEnd.value) pause()
}

function pause() {
  clearInterval(timer)
  playing.value = false
}

function play() {
  if (atEnd.value || playing.value) return
  playing.value = true
  timer = setInterval(() => advance(1), props.config.intervalMs)
}

function reset() {
  pause()
  index.value = 0
  emit('reset')
}

onBeforeUnmount(pause)
</script>

<style scoped>
.sequence-actions { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.sequence-actions :deep(.el-button + .el-button) { margin-left: 0; }
dl { padding: 8px 12px; background: var(--el-fill-color-light); border-radius: 6px; }
dl div + div { margin-top: 6px; }
dd { margin: 0; color: var(--el-text-color-primary); overflow-wrap: anywhere; }
</style>
