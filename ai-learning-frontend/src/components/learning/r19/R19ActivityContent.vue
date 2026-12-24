<template>
  <div v-if="renderer" class="r19-activity">
    <ActivityGuide v-if="configRenderer && !prediction" class="instructions" :objective="block.objective" :instructions="block.instructions" />
    <component :is="renderer" :key="resetCount" v-bind="rendererProps"
      @interaction="observe" @reset="clearObservations" @submit="submit" />
    <div v-if="postEvent && block.completion?.mode === 'confirm' && (canComplete || completed) && !expired" class="learning-actions">
      <span v-if="completed" role="status">已完成活动</span>
      <el-button v-else type="primary" :disabled="popupBusy || !!pendingAction" @click="complete">确认完成活动</el-button>
    </div>
    <p v-else-if="postEvent && block.completion?.mode === 'confirm' && block.componentId === 'parameter-experiment' && !expired"
      class="completion-hint">{{ completionHint }}</p>
    <div v-if="outcome" class="r19-feedback" :class="{ correct: outcome.correct }">
      <div role="status" data-testid="r19-answer-outcome">
        <strong><el-icon aria-hidden="true"><CircleCheckFilled v-if="outcome.correct" /><WarningFilled v-else /></el-icon>
          {{ outcome.correct ? '回答正确' : '这次回答有误' }}</strong>
        <details v-if="hasExperiment && !outcome.correct && outcome.feedback">
          <summary>展开解释</summary>
          <span>{{ outcome.feedback }}</span>
        </details>
        <template v-else>{{ outcome.feedback }}</template>
      </div>
      <div v-if="!expired" class="follow-up">
        <el-button v-if="hasExperiment" type="primary" @click="emit('experiment')">带着判断做实验</el-button>
        <el-button v-if="option && verifyCurrent" type="primary" plain :loading="checking" :icon="ChatDotRound"
          title="在课时问答中编辑，确认后再发送" @click="practice">
          {{ outcome.correct ? '变式练习' : '反例挑战' }}
        </el-button>
        <el-button class="retry-answer" :disabled="checking" @click="retryAnswer">重新作答</el-button>
      </div>
    </div>
    <ActivityGuide v-if="prediction" class="prediction-help" compact :objective="block.objective" :instructions="block.instructions" />
    <p v-if="error" role="alert" class="learning-error">{{ error }}</p>
    <el-button v-if="expired" size="small" @click="reload">加载当前课件</el-button>
    <el-button v-else-if="pendingAction && !popupBusy" size="small" @click="finishAction(pendingAction)">重试提交</el-button>
    <template v-else-if="participationError">
      <p role="status">参与记录暂未保存。</p>
      <el-button size="small" @click="saveParticipation">重试记录</el-button>
    </template>
  </div>
  <p v-else>{{ block.fallback || '此活动暂不可用，请继续阅读。' }}</p>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { ChatDotRound, CircleCheckFilled, WarningFilled } from '@element-plus/icons-vue'
import ParameterExperimentPreview from './ParameterExperimentPreview.vue'
import SpatialInteractionPreview from './SpatialInteractionPreview.vue'
import RelationshipStructurePreview from './RelationshipStructurePreview.vue'
import ConditionComparison from './ConditionComparison.vue'
import StepSequence from './StepSequence.vue'
import SortMatchActivity from './SortMatchActivity.vue'
import PredictionActivity from './PredictionActivity.vue'
import ActivityGuide from './ActivityGuide.vue'

const props = defineProps({ block: Object, limits: Object, initialOutputs: Array, postEvent: Function, previewAnswer: Function, verifyCurrent: Function, hasExperiment: Boolean })
const emit = defineEmits(['practice', 'experiment', 'retry'])
const prediction = computed(() => props.block?.componentId === 'prediction-feedback')
const renderers = {
  'parameter-experiment': [ParameterExperimentPreview, 'adjust-variable'],
  'condition-comparison': [ConditionComparison, 'select-condition', true],
  'step-sequence': [StepSequence, 'visit-step', true],
  'spatial-interaction': [SpatialInteractionPreview, 'move-object'],
  'relationship-structure': [RelationshipStructurePreview, 'inspect-element'],
  'sort-match': [SortMatchActivity, 'arrange-item', true],
  'prediction-feedback': [PredictionActivity, 'choose-option', true],
}
const entry = computed(() => renderers[props.block?.componentId])
const renderer = computed(() => props.block?.componentVersion === 1
  && (props.block.componentId !== 'parameter-experiment' || props.initialOutputs?.length) ? entry.value?.[0] : null)
const configRenderer = computed(() => entry.value?.[2])
const observed = ref(new Set())
const completed = ref(false)
const stale = ref(false)
const error = ref('')
const expired = computed(() => stale.value)
const outcome = shallowRef(null)
const option = shallowRef(null)
const checking = ref(false)
const resetCount = ref(0)
const popupBusy = ref(false)
const pendingAction = shallowRef(null)
const participationError = ref(false)
const controller = new AbortController()
let participation
let participating = false
let participated = false
const canComplete = computed(() => observed.value.size > 0
  && (props.block.completion?.targetIds || []).every(id => observed.value.has(id)))
const completionHint = computed(() => {
  const remaining = props.block.completion?.targetIds?.filter(id => !observed.value.has(id))
  const labels = props.block.config.controls.filter(control => remaining?.includes(control.id)).map(control => control.label)
  return labels.length ? '还需调整' + labels.join('、') + '，再确认完成活动。' : '调整参数后，可确认完成活动。'
})
const rendererProps = computed(() => configRenderer.value ? {
  config: props.block.config, fallback: props.block.fallback,
  ...(props.block.completion?.mode === 'submit' ? { locked: popupBusy.value || !!outcome.value || !!pendingAction.value || expired.value } : {}),
} : {
  block: props.block, limits: props.limits,
  ...(props.block.componentId === 'parameter-experiment' ? {
    initialOutputs: props.initialOutputs,
    verifyReview: props.verifyCurrent && !expired.value ? checkCurrent : undefined,
  } : {}),
})

function event(type, values) { return { eventId: crypto.randomUUID(), type, ...values } }
function clearObservations() { observed.value = new Set() }

function observe(subjectId) {
  observed.value.add(subjectId)
  if (!props.postEvent || participated || participation || stale.value) return
  participation = event('participate', { trigger: entry.value[1], subjectId })
  saveParticipation()
}

function checkFailure(failure) {
  if (failure?.response?.data?.data?.errorCode === 'RELEASE_EXPIRED') stale.value = true
  return failure?.response?.data?.msg || failure?.message || '暂时无法保存，请重试。'
}

async function saveParticipation() {
  if (participating || !participation || participated || controller.signal.aborted) return
  participating = true
  try {
    const receipt = await props.postEvent(participation, controller.signal)
    participated = true
    completed.value ||= receipt.completed
    participationError.value = false
  } catch (failure) {
    if (controller.signal.aborted || participated) return
    const message = checkFailure(failure)
    if (stale.value) error.value = message
    else participationError.value = true
  } finally { participating = false }
}

function complete() {
  if (canComplete.value && !pendingAction.value) finishAction(event('complete', { observedIds: [...observed.value] }))
}

function submit(answer) {
  if ((props.postEvent || props.previewAnswer) && !pendingAction.value && !outcome.value) finishAction(event('submit', { answer }))
}

async function finishAction(request) {
  if (popupBusy.value || stale.value || controller.signal.aborted) return
  pendingAction.value = request
  popupBusy.value = true
  error.value = ''
  try {
    if (props.postEvent) {
      const receipt = await props.postEvent(request, controller.signal)
      completed.value ||= receipt.completed
      outcome.value = receipt.outcome || null
      if (outcome.value && props.block.componentId === 'prediction-feedback') {
        option.value = props.block.config.options.find(item => item.id === request.answer?.optionId)
      }
      participated = true
      participationError.value = false
    } else {
      outcome.value = await props.previewAnswer(request.answer, controller.signal)
    }
    pendingAction.value = null
  } catch (failure) {
    if (controller.signal.aborted) return
    error.value = checkFailure(failure)
    if (failure?.response?.status >= 400 && failure.response.status < 500) pendingAction.value = null
  } finally { popupBusy.value = false }
}

async function checkCurrent() {
  if (checking.value || stale.value || controller.signal.aborted) return false
  checking.value = true
  error.value = ''
  try {
    if (await props.verifyCurrent(controller.signal)) return !controller.signal.aborted && !stale.value
    stale.value = true
  } catch (failure) {
    if (controller.signal.aborted) return false
    stale.value = [403, 404].includes(failure?.response?.status)
  } finally { checking.value = false }
  error.value = stale.value ? '此活动已更新或不可用，请重新加载课件。' : '暂时无法核对课件，请稍后重试。'
  return false
}

async function practice() {
  if (!option.value || !await checkCurrent()) return
  // Only pass the student's own selection and prompt, never the grading rule or feedback.
  emit('practice', {
    activityId: props.block.id,
    verify: checkCurrent,
    correct: outcome.value.correct,
    text: `本题：${props.block.config.prompt.slice(0, 800)}\n我的选择：${option.value.label.slice(0, 500)}`,
  })
}

function retryAnswer() {
  emit('retry')
  clearObservations()
  if (option.value) emit('practice', { activityId: props.block.id, reset: true })
  option.value = null
  error.value = ''
  outcome.value = null
  resetCount.value += 1
}

function reload() { window.location.reload() }
onBeforeUnmount(() => controller.abort())
</script>

<style scoped>
.r19-activity { min-width: 0; overflow-wrap: anywhere; }
.instructions { margin-bottom: 16px; }
.learning-actions { margin-top: var(--space-4); }
.completion-hint { font-size: var(--text-sm); color: var(--text-subtle); margin: var(--space-4) 0 0; }
.r19-feedback { margin-block: 14px; line-height: 1.7; color: var(--text-body); }
.r19-feedback > [role="status"] { border-inline-start: 3px solid var(--caution); padding-inline-start: 12px; }
.r19-feedback.correct > [role="status"] { border-color: var(--positive); }
.r19-feedback strong { color: var(--caution); }
.r19-feedback.correct strong { color: var(--positive); }
.r19-feedback summary { color: var(--accent); cursor: pointer; width: fit-content; font-size: var(--text-sm); }
.prediction-help { margin-top: 10px; }
.r19-feedback strong { display: flex; align-items: center; gap: 6px; margin-bottom: 2px; }
.follow-up { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; }
.follow-up .el-button { margin: 0; }
.learning-error { color: var(--el-color-danger); }
</style>
