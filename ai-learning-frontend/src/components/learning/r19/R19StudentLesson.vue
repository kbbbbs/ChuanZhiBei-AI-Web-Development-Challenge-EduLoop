<template>
  <section v-if="lesson?.schemaVersion === 2" ref="reader" class="lesson-blocks" data-testid="r19-student-lesson">
    <details v-if="lesson.blocks.length > 1" class="lesson-nav">
      <summary><span>本节导航</span><small>共 {{ lesson.blocks.length }} 项</small>
        <small v-if="exampleSummary" class="example-summary">{{ exampleSummary }}</small>
      </summary>
      <nav aria-label="本节导航">
        <ol>
          <li v-for="(block, index) in lesson.blocks" :key="block.id">
            <a :href="'#' + anchor(block.id)">{{ block.title }}{{ followsIntroduction(index) ? ' · 操作' : '' }}</a>
          </li>
        </ol>
      </nav>
    </details>
    <article v-for="(block, index) in lesson.blocks" :id="anchor(block.id)" :key="block.id" tabindex="-1"
      :data-testid="'r19-block-' + block.id" :class="{ 'activity-block': block.type === 'activity' }">
      <h2 v-if="!followsIntroduction(index) && showTitle(block)">{{ block.title }}</h2>
      <div v-if="block.type === 'markdown'" class="reading" v-html="reading[index]" />
      <R19ActivityContent v-else-if="block.type === 'activity'" :block="block" :limits="packet.limits"
        :initial-outputs="packet.content.initialOutputs?.[block.id]"
        :has-experiment="!!experimentAfter(index)"
        @experiment="goToExperiment(index)" @retry="clearReturn(block.id)"
        :verify-current="preview ? undefined : signal => verifyCurrent(block, signal)" @practice="emit('practice', $event)"
        :post-event="preview ? undefined : (event, signal) => postEvent(block, event, signal)"
        :preview-answer="preview && previewAnswer ? (answer,signal) => previewAnswer(block.id,answer,signal) : undefined" />
      <p v-else>{{ block.message }}</p>
      <el-button v-if="returnLink?.lab === block.id" type="primary" plain class="return-to-question"
        @click="focusBlock(returnLink.question, true)">回到预测题</el-button>
      <div v-if="references(block).length || disabled.has(block.id) || (!exampleSummary && isExample(block))" class="source-list">
        <small v-if="!exampleSummary && isExample(block)">自编教学示例</small>
        <template v-for="origin in references(block)" :key="origin.refId">
          <small v-if="preview">{{ origin.label }}</small>
          <el-button v-else size="small" link type="primary" @click="show(origin)">
            <el-icon aria-hidden="true"><Document /></el-icon>{{ origin.label }}
          </el-button>
        </template>
        <small v-if="disabled.has(block.id)">部分出处当前不可查看</small>
      </div>
    </article>
    <div v-if="!preview"><el-button id="r19-history" ref="historyButton" @click="showHistory">我的作答历史</el-button></div>
    <el-dialog v-if="!preview" v-model="dialog" title="课程资料" width="min(620px, calc(100% - 24px))" @closed="cancel">
      <p v-if="loading" role="status">正在读取课程资料…</p>
      <p v-else-if="error" role="alert">{{ error }}</p>
      <template v-else-if="excerpt">
        <h3>{{ excerpt.title }}</h3>
        <p class="excerpt">{{ excerpt.content }}</p>
        <el-button size="small" :loading="downloading" @click="download">下载原始资料</el-button>
        <p v-if="downloadError" role="alert">{{ downloadError }}</p>
      </template>
    </el-dialog>
  </section>
  <p v-else role="status">此版本的课件暂不可用。</p>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Document } from '@element-plus/icons-vue'
import { renderMarkdown } from '@/utils/markdown'
import { requireSuccess } from '@/utils/apiHelpers'
import request from '@/utils/request'
import R19ActivityContent from './R19ActivityContent.vue'

const props = defineProps({ packet: { type: Object, required: true }, preview: Boolean, previewAnswer: Function })
const emit = defineEmits(['practice'])
const lesson = computed(() => props.packet.content?.lesson)
const reader = ref(null)
const returnLink = ref(null)
const titleKey = text => text?.trim().replace(/\s+/g, '')
const heading = content => content?.trimStart().match(/^#{1,6}\s+([^\n]+)(?:\n|$)/)
function followsIntroduction(index) {
  const block = lesson.value.blocks[index]
  const intro = lesson.value.blocks[index - 1]
  if (block.type !== 'activity' || intro?.type !== 'markdown' || !block.title) return false
  const title = titleKey(block.title)
  return title === titleKey(intro.title) || title === titleKey(heading(intro.content)?.[1])
}
function showTitle(block) {
  if (block.type === 'activity' && block.componentId === 'prediction-feedback') return false
  if (block.type !== 'markdown') return true
  const title = titleKey(block.title)
  return title !== titleKey(lesson.value.title) && title !== titleKey(heading(block.content)?.[1])
}
const reading = computed(() => lesson.value.blocks.map(block => {
  if (block.type !== 'markdown') return null
  const first = heading(block.content)
  const text = first && titleKey(first[1]) === titleKey(lesson.value.title)
    ? block.content.trimStart().slice(first[0].length) : block.content
  return renderMarkdown(text, { allowRemoteImages: false })
}))
// Sections may start with explanatory text. Never skip another activity or a restricted block.
function experimentAfter(index) {
  const blocks = lesson.value.blocks
  if (blocks[index].componentId !== 'prediction-feedback') return
  let cursor = index + 1
  while (blocks[cursor]?.type === 'markdown') cursor++
  const next = blocks[cursor]
  if (next?.type === 'activity' && next.componentId === 'parameter-experiment'
    && next.componentVersion === 1 && props.packet.content.initialOutputs?.[next.id]?.length) return next
}
function focusBlock(id, returning = false) {
  const article = reader.value?.querySelector('#' + CSS.escape(anchor(id)))
  const target = (returning && article?.querySelector('.retry-answer')) || article
  target?.focus({ preventScroll: true })
  target?.scrollIntoView({ block: returning ? 'center' : 'start' })
}
function goToExperiment(index) {
  const lab = experimentAfter(index)
  if (!lab) return
  returnLink.value = { lab: lab.id, question: lesson.value.blocks[index].id }
  focusBlock(lab.id)
}
function clearReturn(id) {
  if (returnLink.value?.question === id) returnLink.value = null
}
const disabled = computed(() => new Set(props.packet.content?.disabledCitations || []))
const anchor = id => `r19-${props.packet.lessonId}-${id}`
const references = block => block.origins?.filter(origin => origin.type === 'reference') || []
const isExample = block => block.origins?.some(origin => origin.type === 'teaching-example')
// Keep mixed or scattered attributions next to the source. Only combine a single continuous run.
const exampleSummary = computed(() => {
  const blocks = lesson.value.blocks
  const examples = blocks.filter(isExample)
  if (examples.length < 2 || examples.some(block => references(block).length || disabled.value.has(block.id))) return ''
  const first = blocks.indexOf(examples[0]) + 1
  const last = blocks.indexOf(examples.at(-1)) + 1
  if (last - first + 1 !== examples.length) return ''
  return examples.length === blocks.length ? '本节为自编教学示例' : '第 ' + first + '–' + last + ' 项为自编教学示例'
})
const dialog = ref(false)
const historyButton = ref(null)
const router = useRouter()
const route = useRoute()
function showHistory() {
  const { courseId, classId, lessonId, lessonReleaseId } = props.packet
  router.push({ name: 'StudentAttemptHistory', params: { courseId }, query: { classId, lessonId, lessonReleaseId } })
}
onMounted(async () => {
  if (props.preview || route.hash !== '#r19-history') return
  await nextTick()
  const button = historyButton.value?.$el
  button?.scrollIntoView({ block: 'center' })
  button?.focus({ preventScroll: true })
})
const loading = ref(false)
const error = ref('')
const excerpt = shallowRef(null)
const current = shallowRef(null)
const downloading = ref(false)
const downloadError = ref('')
let pending

function endpoint(origin) {
  const { courseId, lessonId } = props.packet
  return `/courses/${courseId}/r19/lessons/${lessonId}/sources/${encodeURIComponent(origin.refId)}`
}

async function postEvent(block, event, signal) {
  const { courseId, lessonId, classId, lessonReleaseId } = props.packet
  return requireSuccess(await request.post(`/courses/${courseId}/r19/events`, {
    ...event,
    courseId: String(courseId), lessonId: String(lessonId), classId: String(classId), lessonReleaseId,
    activityId: block.id, activityVersion: block.activityVersion,
  }, { signal, silentError: true })).data
}

// The open page may still contain an older release or a now-restricted block.
async function verifyCurrent(block, signal) {
  const packet = props.packet
  const { courseId, lessonId, classId, lessonReleaseId } = packet
  const { data } = requireSuccess(await request.get(`/courses/${courseId}/r19/lessons/${lessonId}`, {
    params: { classId }, signal, silentError: true,
  }))
  const current = data?.content?.lesson?.blocks?.find(item => item.id === block.id)
  return props.packet === packet && data?.courseId === courseId && data.lessonId === lessonId
    && data.classId === classId && data.lessonReleaseId === lessonReleaseId
    && current?.type === 'activity' && current.activityVersion === block.activityVersion
    && current.componentId === block.componentId && current.componentVersion === block.componentVersion
}

function cancel() { pending?.abort(); pending = null; excerpt.value = null }
onBeforeUnmount(cancel)

async function show(origin) {
  cancel()
  const controller = new AbortController()
  pending = controller
  current.value = origin
  dialog.value = true
  loading.value = true
  error.value = ''
  downloadError.value = ''
  try {
    const result = requireSuccess(await request.get(endpoint(origin), {
      params: { classId: props.packet.classId }, signal: controller.signal, silentError: true,
    }))
    if (pending === controller) excerpt.value = result.data
  } catch {
    if (pending === controller) error.value = '此出处当前不可查看。'
  } finally {
    if (pending === controller) loading.value = false
  }
}

async function download() {
  const origin = current.value
  if (!origin || downloading.value) return
  downloading.value = true
  downloadError.value = ''
  try {
    const blob = await request.get(endpoint(origin) + '/download', {
      params: { classId: props.packet.classId }, responseType: 'blob', silentError: true,
    })
    if (!(blob instanceof Blob) || blob.type.includes('json')) throw new Error('无法下载')
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = excerpt.value?.title || '课程资料'
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch { downloadError.value = '当前账号没有原始资料下载权限，或授权已更新。' }
  finally { downloading.value = false }
}
</script>

<style scoped>
.lesson-blocks { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--space-6); min-width: 0; overflow-wrap: anywhere; }
article { min-width: 0; scroll-margin-block-start: calc(var(--topbar-height) + 18px); }
.lesson-nav { border-block-end: 1px solid var(--line-subtle); padding-bottom: 12px; }
.lesson-nav summary { cursor: pointer; font-size: var(--text-sm); font-weight: 600; color: var(--text-body); }
.lesson-nav small { float: right; color: var(--text-subtle); font-size: var(--text-xs); font-weight: 400; }
.lesson-nav .example-summary { float: none; margin-inline-start: 12px; display: inline-block; }
.lesson-nav ol { margin: 10px 0 0; padding-inline-start: 20px; line-height: 1.9; }
.lesson-nav a { color: var(--accent); }
h2 { font-size: 1.15rem; margin-block: 0 var(--space-3); line-height: 1.5; }
.reading { line-height: 1.96; font-size: .98rem; letter-spacing: .012em; color: var(--text-body); }
.reading :deep(> :first-child) { margin-top: 0; }
.reading :deep(> :last-child) { margin-bottom: 0; }
.reading :deep(blockquote) { margin-inline: 0; padding-inline: 1em; color: var(--text-subtle); border-inline-start: 3px solid var(--line-accent); }
.reading :deep(.katex-display) { overflow-x: auto; overflow-y: hidden; padding: 10px; border-radius: var(--radius-md); background: var(--surface-canvas); }
.reading :deep(img) { max-width: 100%; height: auto; }
.activity-block + article { border-block-start: 1px solid var(--line-default); padding-top: var(--space-6); }
.return-to-question { margin-top: 16px; }
.reading :deep(pre), .reading :deep(table) { max-width: 100%; overflow: auto; }
.reading :deep(table) { display: block; }
.source-list { display: flex; gap: var(--space-2); overflow-x: auto; padding: 4px; align-items: center; margin-block-start: var(--space-2); color: var(--el-text-color-secondary); }
.source-list small, .source-list :deep(.el-button) { flex: none; white-space: nowrap; }
.source-list :deep(.el-button) { margin-left: 0; text-align: left; height: auto; line-height: 1.6; font-size: var(--text-xs); }
.source-list :deep(.el-button > span) { min-width: 0; }
.source-list :deep(.el-icon) { flex-shrink: 0; margin-right: 5px; }
.excerpt { white-space: pre-wrap; max-height: 55dvh; overflow: auto; }
</style>
