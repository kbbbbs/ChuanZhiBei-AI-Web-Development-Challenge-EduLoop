<template>
  <div class="spatial-preview">
    <p>{{ block.objective }}</p>
    <p>{{ block.instructions }}</p>
    <div v-if="!scene" class="spatial-fallback" role="status" data-testid="r19-spatial-fallback">
      <p>暂时无法运行这项空间活动。</p>
      <p>{{ block.fallback || '可继续阅读本课时的小结。' }}</p>
    </div>
    <template v-else>
      <svg
        ref="plot"
        class="spatial-plot"
        :style="plotSize"
        viewBox="0 0 480 300"
        role="img"
        aria-label="二维坐标图。下方有坐标控件和观察结果。"
        data-testid="r19-spatial-plot"
        @pointermove="movePoint"
        @pointerup="stopDrag"
        @pointercancel="stopDrag"
        @lostpointercapture="stopDrag"
      >
        <rect :x="scene.left" :y="scene.top" :width="scene.width" :height="scene.height" class="plot-frame" />
        <line
          v-if="scene.axisX !== null"
          :x1="scene.axisX" :x2="scene.axisX" :y1="scene.top" :y2="scene.bottom"
          class="plot-axis"
        />
        <line
          v-if="scene.axisY !== null"
          :x1="scene.left" :x2="scene.right" :y1="scene.axisY" :y2="scene.axisY"
          class="plot-axis"
        />
        <text :x="scene.right + 6" :y="scene.axisY ?? scene.bottom" class="plot-label">X</text>
        <text :x="scene.axisX ?? scene.left" :y="scene.top - 7" class="plot-label">Y</text>
        <line
          v-for="{ line, start, end } in scene.lines"
          :key="line.id"
          :x1="start.x" :y1="start.y" :x2="end.x" :y2="end.y"
          :data-testid="'r19-spatial-line-' + line.id"
          class="plot-line"
        >
          <title>{{ line.label }}</title>
        </line>
        <g
          v-for="{ point, x, y } in scene.points"
          :key="point.id"
          :data-testid="'r19-spatial-point-' + point.id"
          :class="{ 'point-draggable': point.movable }"
          @pointerdown="startDrag(point, $event)"
        >
          <circle :cx="x" :cy="y" r="15" class="point-hit" />
          <circle :cx="x" :cy="y" r="6" class="plot-point" />
          <text
            :x="x + (x > 350 ? -10 : 10)" :y="y - 8"
            :text-anchor="x > 350 ? 'end' : 'start'" class="plot-label"
          >{{ point.label }}</text>
        </g>
      </svg>
      <p class="spatial-extent">
        X ∈ [{{ format(model.viewport.xMin) }}, {{ format(model.viewport.xMax) }}]
        · Y ∈ [{{ format(model.viewport.yMin) }}, {{ format(model.viewport.yMax) }}]
      </p>

      <div class="spatial-controls">
        <fieldset v-for="point in movablePoints" :key="point.id" class="spatial-coordinate-group">
          <legend>{{ point.label }}</legend>
          <label v-for="axis in axes" :key="axis.key">
            {{ axis.label }}
            <input
              :data-testid="'r19-spatial-' + axis.key + '-' + point.id"
              type="number"
              :min="model.viewport[axis.min]"
              :max="model.viewport[axis.max]"
              :step="model.viewport.step"
              :value="point[axis.key]"
              @input="updateCoordinate(point, axis, $event)"
              @change="updateCoordinate(point, axis, $event, true)"
            >
          </label>
        </fieldset>
        <fieldset v-for="line in movableLines" :key="line.id" class="spatial-coordinate-group">
          <legend>{{ line.label }}</legend>
          <label>
            直线偏移 c
            <input
              :data-testid="'r19-spatial-c-' + line.id"
              type="number"
              :min="line.offsetRange.min"
              :max="line.offsetRange.max"
              :step="line.offsetRange.step"
              :value="line.c"
              @input="updateValue(line, 'c', line.offsetRange, $event)"
              @change="updateValue(line, 'c', line.offsetRange, $event, true)"
            >
          </label>
        </fieldset>
      </div>

      <div class="spatial-results" role="status" aria-live="polite" data-testid="r19-spatial-result">
        <p v-for="{ point } in scene.points" :key="point.id">{{ point.label }}（{{ format(point.x) }}, {{ format(point.y) }}）</p>
        <p v-for="(observation, index) in scene.observations" :key="'observation-' + index">
          <strong>{{ observation.label }}</strong>
          <template v-if="observation.type === 'side'"> · 有符号距离 {{ format(observation.distance) }}</template>
          <template v-else> · 欧氏距离 {{ format(observation.distance) }}</template>
        </p>
      </div>
      <div><el-button size="small" data-testid="r19-spatial-reset" @click="reset">恢复初始坐标</el-button></div>
    </template>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import {
  evaluateSpatialObservations, prepareSpatialInteraction, snapSpatialValue, visibleLineSegment
} from './spatialInteraction.js'

const props = defineProps({
  block: { type: Object, required: true },
  limits: { type: Object, required: true }
})
const emit = defineEmits(['interaction', 'reset'])

const axes = [
  { key: 'x', label: '横坐标 X', min: 'xMin', max: 'xMax' },
  { key: 'y', label: '纵坐标 Y', min: 'yMin', max: 'yMax' }
]
const plot = ref(null)
const model = ref(null)
const movablePoints = computed(() => model.value?.points.filter(point => point.movable) ?? [])
const movableLines = computed(() => model.value?.lines.filter(line => line.movable) ?? [])
const numberFormat = new Intl.NumberFormat('zh-CN', { useGrouping: false, maximumFractionDigits: 9 })
let drag = null

function displayLimit(value, maximum) {
  return Number.isFinite(value) && value > 0 ? Math.min(value, maximum) : maximum
}

const plotSize = computed(() => ({
  '--spatial-desktop-height': displayLimit(props.limits.layout?.desktopChartHeightPx, 480) + 'px',
  '--spatial-mobile-height': displayLimit(props.limits.layout?.mobileChartHeightPx, 360) + 'px'
}))

function format(value) {
  return numberFormat.format(Object.is(value, -0) ? 0 : value)
}

function reset() {
  drag = null
  try {
    model.value = prepareSpatialInteraction(props.block.config, props.limits)
  } catch {
    model.value = null
  }
  emit('reset')
}

watch(() => [props.block.config, props.limits], reset, { immediate: true })

const scene = computed(() => {
  if (!model.value) return null
  const { viewport } = model.value
  const { xMin, xMax, yMin, yMax } = viewport
  const scale = Math.min(426 / (xMax - xMin), 240 / (yMax - yMin))
  const width = (xMax - xMin) * scale
  const height = (yMax - yMin) * scale
  if (!Number.isFinite(scale) || Math.min(width, height) < 1) return null

  const left = (480 - width) / 2
  const top = (300 - height) / 2
  const bottom = top + height
  const right = left + width
  const project = (x, y) => ({ x: left + (x - xMin) * scale, y: top + (yMax - y) * scale })
  try {
    const lines = model.value.lines.flatMap(line => {
      const segment = visibleLineSegment(line, viewport)
      if (!segment) return []
      const [start, end] = segment.map(({ x, y }) => project(x, y))
      return [{ line, start, end }]
    })
    return {
      scale, left, top, width, height, right, bottom,
      axisX: xMin <= 0 && xMax >= 0 ? project(0, yMin).x : null,
      axisY: yMin <= 0 && yMax >= 0 ? project(xMin, 0).y : null,
      points: model.value.points.map(point => ({ point, ...project(point.x, point.y) })),
      lines,
      observations: evaluateSpatialObservations(model.value)
    }
  } catch {
    return null
  }
})

function updateValue(target, key, range, event, committed = false) {
  const input = event.target
  const next = input.valueAsNumber
  if (Number.isFinite(next) && (input.validity.valid || committed)) {
    const snapped = snapSpatialValue(next, range.min, range.max, range.step)
    if (target[key] !== snapped) {
      target[key] = snapped
      emit('interaction', target.id)
    }
  }
  if (committed) input.value = target[key]
}

function updateCoordinate(point, axis, event, committed = false) {
  const view = model.value.viewport
  updateValue(point, axis.key, { min: view[axis.min], max: view[axis.max], step: view.step }, event, committed)
}

function startDrag(point, event) {
  if (!point.movable || !event.isPrimary || event.button !== 0) return
  event.preventDefault()
  plot.value.setPointerCapture(event.pointerId)
  drag = { point, pointerId: event.pointerId }
}

function movePoint(event) {
  if (drag?.pointerId !== event.pointerId || !scene.value) return
  const transform = plot.value.getScreenCTM()
  if (!transform) return
  const local = new DOMPoint(event.clientX, event.clientY).matrixTransform(transform.inverse())
  const view = model.value.viewport
  const { scale, left, top } = scene.value
  if (!Number.isFinite(local.x) || !Number.isFinite(local.y)) return
  const x = view.xMin + (local.x - left) / scale
  const y = view.yMax - (local.y - top) / scale
  const nextX = snapSpatialValue(x, view.xMin, view.xMax, view.step)
  const nextY = snapSpatialValue(y, view.yMin, view.yMax, view.step)
  if (drag.point.x !== nextX || drag.point.y !== nextY) {
    drag.point.x = nextX
    drag.point.y = nextY
    emit('interaction', drag.point.id)
  }
}

function stopDrag(event) {
  if (drag?.pointerId === event.pointerId) drag = null
}
</script>

<style scoped>
.spatial-preview { display: grid; gap: var(--space-3); min-width: 0; }
.spatial-preview p { margin: 0; }
.spatial-plot { display: block; width: 100%; height: auto; max-height: var(--spatial-desktop-height); }
.plot-frame { fill: var(--el-fill-color-light); stroke: var(--el-border-color); }
.plot-axis { stroke: var(--el-text-color-secondary); stroke-dasharray: 3 4; }
.plot-line { stroke: var(--el-color-danger); stroke-width: 2.5; vector-effect: non-scaling-stroke; }
.plot-label { fill: var(--el-text-color-primary); font-size: 13px; }
.plot-point { fill: var(--el-color-primary); stroke: var(--el-bg-color); stroke-width: 2; }
.point-hit { fill: transparent; }
.point-draggable { cursor: grab; touch-action: none; }
.point-draggable:active { cursor: grabbing; }
.spatial-extent { color: var(--el-text-color-secondary); }
.spatial-controls {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 200px), 1fr));
  gap: var(--space-2);
}
.spatial-controls:empty { display: none; }
.spatial-coordinate-group {
  min-width: 0;
  margin: 0;
  padding: var(--space-2);
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
}
.spatial-coordinate-group legend { padding-inline: var(--space-1); font-weight: 600; }
.spatial-coordinate-group label { display: grid; gap: var(--space-1); margin-bottom: var(--space-2); }
.spatial-coordinate-group input {
  width: 100%;
  box-sizing: border-box;
  min-height: 32px;
  padding-inline: var(--space-2);
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
  color: var(--el-text-color-primary);
  background: var(--el-bg-color);
  font: inherit;
}
.spatial-coordinate-group input:focus-visible { outline: 2px solid var(--el-color-primary); outline-offset: 2px; }
.spatial-results, .spatial-fallback {
  display: grid;
  gap: var(--space-1);
  padding: var(--space-2) var(--space-3);
  background: var(--el-fill-color-light);
  overflow-wrap: anywhere;
}
.spatial-fallback { border-left: 3px solid var(--el-color-warning); }
@media (max-width: 600px) {
  .spatial-plot { max-height: var(--spatial-mobile-height); }
}
</style>

