<template>
  <div class="parameter-preview">
    <ActivityGuide :objective="block.objective" :instructions="block.instructions" />
    <div class="preview-actions">
      <strong>实验参数</strong>
      <span v-if="pending" role="status">正在计算</span>
      <el-button size="small" link type="primary" :icon="RefreshLeft" data-testid="r19-reset" @click="resetControls">恢复初始参数</el-button>
    </div>
    <div class="parameter-controls">
      <label v-for="control in block.config.controls" :key="control.id" class="parameter-control">
        <span>{{ control.label }}
          <strong><small v-if="values[control.id] !== control.initial">初始 {{ format(control.initial) }} → </small>{{ format(values[control.id]) }}</strong>
        </span>
        <input
          :data-testid="'r19-control-' + control.id"
          type="range"
          :min="control.min"
          :max="control.max"
          :step="control.step"
          :value="values[control.id]"
          :aria-label="control.label"
          :style="{ '--fraction': ((values[control.id] - control.min) / (control.max - control.min) * 100) + '%' }"
          @input="updateControl(control.id, $event.target.valueAsNumber)"
        >
        <span class="range-ends" aria-hidden="true"><small>{{ format(control.min) }}</small><small>{{ format(control.max) }}</small></span>
      </label>
    </div>

    <div v-if="failure" class="experiment-fallback" role="status" data-testid="r19-preview-fallback">
      <p>{{ failure }}</p>
      <p>{{ block.fallback || '可接着阅读本课时的小结。' }}</p>
    </div>
    <dl v-else class="parameter-results" :aria-busy="pending" data-testid="r19-formulas">
      <div v-if="iteration" class="rules">
        <dt>计算规则 · 更新 {{ iteration.steps }} 步</dt>
        <dd>初值 {{ iteration.stateId }} = {{ formula(iteration.initial) }}</dd>
        <dd>每一步 {{ iteration.stateId }} ← {{ formula(iteration.update) }}</dd>
        <dd v-if="series.length" class="step-view">
          <div class="step-actions">
            <el-button size="small" :disabled="pending || !step" @click="step--">上一步</el-button>
            <el-button size="small" :disabled="pending || step >= iteration.steps" @click="step++">下一步</el-button>
          </div>
          <div data-testid="r19-step-values" class="step-values" aria-live="polite">
            <strong>{{ step ? '第 ' + step + ' 步' : '起点' }}</strong>
            <span v-if="pending">计算中…</span>
            <template v-else>
              <span v-for="(item, i) in series" :key="i">{{ item.label }} {{ format(item.values[step]) }}</span>
            </template>
          </div>
        </dd>
      </div>
      <div v-else-if="sampling" class="rules">
        <dt>采样规则 · {{ sampling.points }} 个点</dt>
        <dd>{{ sampling.sampleId }} 从 {{ sampling.from }} 到 {{ sampling.to }} 等距取值</dd>
      </div>
      <div v-for="(output, index) in outputs" :key="index" class="parameter-result" :class="{ scalar: output.view !== 'series' }">
        <dt>{{ output.label }}
          <span v-if="block.config.outputs[index]?.expression?.op !== 'var'" class="rule">
            计算式 {{ formula(block.config.outputs[index]?.expression) }}
          </span>
        </dt>
        <dd>
          <ParameterSeries v-if="output.view === 'series'" :index="index" :values="output.values"
            :selected-step="iteration ? step : undefined"
            :initial="initialOutputs[index]?.values" :sampling="block.config.sampling" />
          <div class="values" :class="{ comparing }">
            <div v-if="comparing" :data-testid="'r19-baseline-' + index" class="baseline">
              <span>初始</span>{{ initialOutputs[index].values.map(format).join(' → ') }}
            </div>
            <div><span v-if="comparing">本次</span>
              <output :data-testid="'r19-output-' + index" aria-live="polite">{{ output.values.map(format).join(' → ') }}</output>
            </div>
          </div>
        </dd>
      </div>
    </dl>
    <ExperimentReviewCard
      v-if="canReview"
      :controls="block.config.controls" :values="values" :initial-outputs="initialOutputs"
      :outputs="outputs" :format="format" :verify="verifyReview"
    />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, shallowRef, toRaw } from 'vue'
import { RefreshLeft } from '@element-plus/icons-vue'
import ParameterSeries from './ParameterSeries.vue'
import ExperimentReviewCard from './ExperimentReviewCard.vue'
import ActivityGuide from './ActivityGuide.vue'
import { describeFormula } from './parameterExperiment'

const props = defineProps({
  block: { type: Object, required: true },
  limits: { type: Object, required: true },
  verifyReview: Function,
  initialOutputs: { type: Array, required: true }
})
const emit = defineEmits(['interaction', 'reset'])

const defaultValues = () => Object.fromEntries(props.block.config.controls.map(control => [control.id, control.initial]))
const values = ref(defaultValues())
const iteration = computed(() => props.block.config.iteration)
const sampling = computed(() => props.block.config.sampling)
const bindings = computed(() => new Map([
  ...Object.entries(values.value),
  ...(props.block.config.constants || []).map(item => [item.id, item.value]),
]))
const formula = expression => describeFormula(expression, bindings.value)
const outputs = shallowRef(props.initialOutputs)
// Inspect a computed sample locally without claiming a parameter change or completing an activity.
const step = ref(0)
const series = computed(() => outputs.value.filter(item => item.view === 'series' && item.values?.length > step.value))
const pending = ref(false)
const failure = ref('')
const comparing = computed(() => !pending.value && !failure.value
  && outputs.value.length === props.initialOutputs.length
  && outputs.value.every((item, i) => item.label === props.initialOutputs[i].label && props.initialOutputs[i].values?.length)
  && props.block.config.controls.some(control => values.value[control.id] !== control.initial))
const canReview = computed(() => !!props.verifyReview && comparing.value)
const runtimeDuration = props.limits.runtime?.interactionTimeoutMs
const timeoutMs = Number.isFinite(runtimeDuration) && runtimeDuration > 0 ? Math.min(1000, runtimeDuration) : 1000
const formatNumber = new Intl.NumberFormat('zh-CN', { useGrouping: false, maximumFractionDigits: 8 })
let activeWorker
let calculationTimer
let inputTimer
const changedControls = new Set()

function format(value) {
  return formatNumber.format(Object.is(value, -0) ? 0 : value)
}

function cancelCalculation() {
  clearTimeout(inputTimer)
  clearTimeout(calculationTimer)
  activeWorker?.terminate()
  activeWorker = undefined
}

function resetControls() {
  cancelCalculation()
  step.value = 0
  changedControls.clear()
  values.value = defaultValues()
  outputs.value = props.initialOutputs
  failure.value = ''
  pending.value = false
  emit('reset')
}

function updateControl(id, value) {
  if (!Number.isFinite(value) || values.value[id] === value) return
  values.value = { ...values.value, [id]: value }
  changedControls.add(id)
  cancelCalculation()
  failure.value = ''
  pending.value = true
  inputTimer = setTimeout(calculate, 35)
}

function calculate() {
  let worker
  try {
    worker = new Worker(new URL('./parameterExperiment.worker.js', import.meta.url), { type: 'module' })
    activeWorker = worker

    const finish = (nextOutputs, message) => {
      if (worker !== activeWorker) return
      cancelCalculation()
      pending.value = false
      if (message) failure.value = message
      else {
        outputs.value = nextOutputs
        for (const id of changedControls) emit('interaction', id)
        changedControls.clear()
      }
    }
    worker.onmessage = ({ data }) => {
      if (Array.isArray(data?.outputs)) finish(data.outputs, '')
      else finish([], data?.code === 'DATA_LIMIT' ? '当前参数超出计算预算。' : '当前参数不能得到有效结果。')
    }
    worker.onerror = () => finish([], '此设备暂时无法运行实验。')
    calculationTimer = setTimeout(() => finish([], '本次计算超时，可以调整参数再试。'), timeoutMs)
    worker.postMessage({ config: toRaw(props.block.config), values: { ...values.value }, limits: toRaw(props.limits) })
  } catch {
    cancelCalculation()
    pending.value = false
    failure.value = '此设备暂时无法运行实验。'
  }
}

onBeforeUnmount(cancelCalculation)
</script>

<style scoped>
.parameter-preview {
  display: grid;
  gap: var(--space-3);
  min-width: 0;
}
.parameter-preview p { margin: 0; line-height: 1.75; }
.parameter-controls {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 164px), 1fr));
  gap: var(--space-3) var(--space-6);
  padding: 12px 16px;
  background: var(--surface-canvas);
  border-radius: var(--radius-md);
}
.parameter-control { display: grid; gap: 2px; min-width: 0; font-size: var(--text-sm); }
.parameter-control span { display: flex; justify-content: space-between; align-items: center; gap: var(--space-2); }
.parameter-control strong { font-size: var(--text-lg); color: var(--accent); font-variant-numeric: tabular-nums; }
.parameter-control small { color: var(--text-subtle); font-size: var(--text-xs); font-weight: 400; }
.range-ends { color: var(--text-subtle); }
.parameter-control input {
  width: 100%; min-width: 0; margin: 0; height: 24px; cursor: pointer; accent-color: var(--accent);
}
.parameter-control input::-webkit-slider-runnable-track {
  height: 5px; border-radius: 5px;
  background: linear-gradient(to right, var(--accent) var(--fraction), var(--line-default) var(--fraction));
}
.parameter-control input::-webkit-slider-thumb { margin-block-start: -5px; }
.preview-actions { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.preview-actions strong { margin-right: auto; }
.preview-actions span { color: var(--text-subtle); font-size: var(--text-xs); }
.parameter-results { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--space-3); margin: 0; }
.rules, .rule { overflow-wrap: anywhere; font-size: var(--text-sm); color: var(--text-subtle); line-height: 1.7; font-weight: 400; }
.rules dt { font-weight: 600; color: var(--text-body); }
.rules dd { margin: 0; }
.step-view, .step-values { display: flex; gap: 6px 14px; align-items: center; flex-wrap: wrap; }
.rules .step-view { margin-block-start: 8px; }
.step-values { color: var(--text-body); font-variant-numeric: tabular-nums; }
.step-values strong { color: var(--accent); }
.rule { display: inline-block; max-width: 100%; padding-inline: 6px; font-family: monospace; }
.parameter-result {
  --track: var(--accent);
  padding: 14px 16px;
  border: 1px solid var(--line-subtle);
  background: var(--surface-base);
  border-radius: var(--radius-md);
  min-width: 0;
}
.parameter-result:nth-child(even) { --track: color-mix(in srgb, var(--positive) 68%, var(--accent)); }
.parameter-result dt { font-weight: 600; font-size: var(--text-sm); color: var(--text-body); }
.parameter-result dd { margin: 0; overflow-wrap: anywhere; display: flex; flex-direction: column; }
.parameter-result .values { order: -1; font-variant-numeric: tabular-nums; line-height: 1.65; margin-top: 5px; }
.parameter-result .values > div { max-height: 6em; overflow-y: auto; }
.parameter-result .comparing > div { display: grid; grid-template-columns: 3em minmax(0, 1fr); align-items: baseline; }
.values span, .baseline { color: var(--text-subtle); font-size: var(--text-sm); }
.parameter-result output { color: var(--track); font-weight: 650; font-size: var(--text-lg); }
.parameter-result.scalar { display: flex; align-items: center; justify-content: space-between; gap: 8px; background: var(--surface-canvas); border: 0; flex-wrap: wrap; }
.parameter-result.scalar dd { min-width: 0; }
.parameter-results[aria-busy=true] .parameter-result { opacity: .55; }
.experiment-fallback {
  display: grid;
  gap: var(--space-1);
  padding: var(--space-2) var(--space-3);
  color: var(--el-text-color-primary);
  border-left: 3px solid var(--el-color-warning);
  background: var(--el-fill-color-light);
}
</style>

