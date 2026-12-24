<template>
  <el-dialog
    :model-value="modelValue"
    title="互动课件样例"
    width="min(750px, calc(100% - 24px))"
    destroy-on-close
    data-testid="r19-preview-dialog"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <p class="r19-description">这是固定教学示例。操作仅影响本次试用。</p>
    <div class="r19-sample-picker" role="group" aria-label="选择互动课件样例">
      <el-button
        v-for="sample in samples"
        :key="sample.id"
        :data-testid="'r19-sample-' + sample.id"
        :aria-pressed="activeSample === sample.id"
        :type="activeSample === sample.id ? 'primary' : 'default'"
        plain
        @click="selectSample(sample.id)"
      >{{ sample.label }}</el-button>
    </div>
    <div class="r19-preview-content">
      <p v-if="loading" role="status">正在读取样例</p>
      <div v-else-if="problem" role="status">
        <p>{{ problem }}</p>
        <el-button size="small" @click="load">重新读取</el-button>
      </div>
      <section v-else-if="modelValue && payload" class="r19-lesson" aria-label="样例课时">
        <h2>{{ payload.lesson.title }}</h2>
        <article
          v-for="block in payload.lesson.blocks"
          :key="block.id"
          :data-testid="'r19-block-' + block.id"
          class="r19-block"
        >
          <h3>{{ block.title }}</h3>
          <div
            v-if="block.type === 'markdown'"
            class="r19-markdown"
            v-html="renderMarkdown(block.content, { allowRemoteImages: false })"
          />
          <R19ActivityContent
            v-else-if="block.type === 'activity'"
            :block="block"
            :limits="payload.limits"
            :initial-outputs="payload.initialOutputs"
            :preview-answer="(answer, signal) => tryAnswer(block.id, answer, signal)"
          />
          <p v-else>{{ block.fallback || '该活动暂不可试用，可接着阅读本课时。' }}</p>
        </article>
      </section>
    </div>
  </el-dialog>
</template>

<script setup>
import { onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { requireSuccess } from '@/utils/apiHelpers'
import { renderMarkdown } from '@/utils/markdown'
import request from '@/utils/request'
import R19ActivityContent from './R19ActivityContent.vue'

const samples = [
  { id: 'parameter-experiment', label: '参数实验' },
  { id: 'spatial-interaction', label: '空间交互' },
  { id: 'relationship-structure', label: '关系结构' },
  { id: 'condition-comparison', label: '条件对比' },
  { id: 'step-sequence', label: '分步流程' },
  { id: 'sort-match', label: '排序与匹配' },
  { id: 'prediction-feedback', label: '预测与反馈' },
]

const props = defineProps({ modelValue: Boolean })
const emit = defineEmits(['update:modelValue'])
const payload = shallowRef(null)
const loading = ref(false)
const problem = ref('')
const activeSample = ref(samples[0].id)
let activeRequest

async function tryAnswer(activityId, answer, signal) {
  return requireSuccess(await request.post('/learning-content/r19/preview/' + activeSample.value + '/answer',
    { activityId, answer }, { signal, silentError: true })).data
}

function selectSample(id) {
  if (id === activeSample.value) return
  activeSample.value = id
  load()
}

async function load() {
  activeRequest?.abort()
  const controller = new AbortController()
  activeRequest = controller
  payload.value = null
  loading.value = true
  problem.value = ''
  try {
    const response = requireSuccess(await request.get('/learning-content/r19/preview/' + activeSample.value, {
      signal: controller.signal,
      silent: true
    }))
    if (controller !== activeRequest) return
    const data = response.data
    if (data?.lesson?.schemaVersion !== 2 || !Array.isArray(data.lesson.blocks) || !data.limits) {
      problem.value = '当前样例的课时内容不可用。'
      return
    }
    payload.value = data
  } catch {
    if (controller === activeRequest) problem.value = '暂时无法读取互动课件样例，请重试。'
  } finally {
    if (controller === activeRequest) loading.value = false
  }
}

function cancelRequest() {
  activeRequest?.abort()
  activeRequest = undefined
}

watch(() => props.modelValue, open => {
  if (open) load()
  else cancelRequest()
}, { immediate: true })

onBeforeUnmount(cancelRequest)
</script>

<style scoped>
.r19-description { margin: 0 0 var(--space-3); color: var(--el-text-color-secondary); }
.r19-sample-picker { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-block-end: var(--space-3); }
.r19-sample-picker :deep(.el-button + .el-button) { margin-inline-start: 0; }
.r19-preview-content {
  max-height: min(68dvh, calc(100dvh - 205px));
  overflow-y: auto;
  overscroll-behavior: contain;
}
.r19-lesson {
  display: grid;
  gap: var(--space-3);
  min-width: 0;
  overflow-wrap: anywhere;
}
.r19-lesson h2, .r19-block h3 { margin: 0; }
.r19-block {
  display: grid;
  min-width: 0;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
}
.r19-block p, .r19-markdown :deep(p) { margin: 0; }
.r19-markdown :deep(pre) { overflow-x: auto; }
</style>

