<template>
  <div class="series" :data-testid="'r19-chart-' + index" aria-hidden="true">
    <div class="plot">
      <svg viewBox="0 0 100 100" preserveAspectRatio="none" focusable="false">
        <defs>
          <linearGradient :id="fillId" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="currentColor" stop-opacity=".17" />
            <stop offset="1" stop-color="currentColor" stop-opacity=".015" />
          </linearGradient>
        </defs>
        <path v-for="row in [10, 30, 50, 70, 90]" :key="row" :d="'M0 ' + row + 'h100'" class="grid" />
        <path :d="'M0 ' + y(0) + 'h100'" class="axis" />
        <polygon :points="'0,100 ' + currentLine + ' 100,100'" :fill="'url(#' + fillId + ')'" />
        <polyline v-if="changed" data-track="initial" :points="points(initial)" class="initial" />
        <polyline data-track="current" :points="currentLine" />
      </svg>
      <i v-for="point in markers" :key="point" :class="{ selected: point === (selectedStep ?? values.length - 1) }"
        :style="{ left: x(point)+'%', top: y(values[point])+'%' }" />
    </div>
    <div class="ticks">
      <span>{{ sampling ? sampling.from : '起点' }}</span>
      <span v-if="changed" class="baseline">初始轨迹</span>
      <span>{{ sampling ? sampling.to : '第 ' + (values.length - 1) + ' 步' }}</span>
    </div>
  </div>
</template>

<script setup>
import { computed, useId } from 'vue'

const props = defineProps({
  values: { type: Array, required: true },
  initial: Array,
  index: Number,
  selectedStep: Number,
  sampling: Object,
})
const fillId = useId()
const changed = computed(() => props.initial?.length === props.values.length
  && props.values.some((v, i) => v !== props.initial[i]))
// Both lines use one domain, including zero. A flat series still has a valid scale.
const domain = computed(() => {
  const values = changed.value ? [...props.values, ...props.initial] : props.values
  const low = Math.min(...values, 0)
  const high = Math.max(...values, 0)
  return high === low ? { low: -1, high: 1 } : { low, high }
})
const x = i => i * 100 / Math.max(1, props.values.length - 1)
const y = v => 10 + 80 * ((domain.value.high - v) / (domain.value.high - domain.value.low))
const points = values => values.map((v, i) => x(i) + ',' + y(v)).join(' ')
const currentLine = computed(() => points(props.values))
const markers = computed(() => {
  if (props.values.length <= 8) return props.values.map((_, i) => i)
  const last = props.values.length - 1
  return props.selectedStep > 0 && props.selectedStep < last ? [0, props.selectedStep, last] : [0, last]
})
</script>

<style scoped>
.series { margin: 12px 0 4px; min-width: 0; color: var(--track); }
.plot { position: relative; height: 100px; margin-inline: 5px; }
svg { width: 100%; height: 100%; overflow: visible; }
path, polyline { vector-effect: non-scaling-stroke; fill: none; }
.grid { stroke: var(--line-subtle); stroke-dasharray: 3 4; }
.axis { stroke: var(--line-default); }
polyline { stroke: currentColor; stroke-width: 2.5; stroke-linejoin: round; }
polyline.initial { stroke: var(--text-subtle); stroke-dasharray: 4 4; stroke-width: 1.5; }
i { position: absolute; transform: translate(-50%, -50%); width: 9px; height: 9px; background: var(--surface-base); border: 2.5px solid currentColor; border-radius: 50%; }
i.selected { background: currentColor; box-shadow: 0 0 0 4px color-mix(in srgb, currentColor 13%, transparent); }
.ticks { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 2px 8px; color: var(--text-subtle); font-size: var(--text-xs); }
.baseline::before { content: ''; display: inline-block; width: 12px; margin: 0 5px 3px 0; border-top: 2px dashed; }
</style>
