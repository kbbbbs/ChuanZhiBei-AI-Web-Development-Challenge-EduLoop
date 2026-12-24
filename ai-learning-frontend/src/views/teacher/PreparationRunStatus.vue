<template>
  <section class="generation-banner" role="status" :class="{ interrupted }">
    <div class="run-context">
      <el-icon class="spinner is-loading" aria-hidden="true"><Loading /></el-icon>
      <div>
        <strong>{{ heading }}</strong>
        <p v-if="interrupted">暂时无法获取最新进度，页面保留上次读取的内容。</p>
        <p v-else>可以离开页面，生成进度会保存在草稿中。</p>
      </div>
    </div>
    <div v-if="interrupted" class="run-hint">连接恢复后自动刷新</div>
    <div v-else-if="waiting" class="run-hint" aria-busy="true">{{ waiting }}</div>
    <div v-else-if="interactiveLessons" class="run-details">
      <div class="run-meta">
        <span v-if="current">{{ current.title }}</span>
        <span v-else>本轮课时</span>
        <span v-if="current">活动已完成 <b>{{ current.completedActivityCount }} / {{ current.activityCount }}</b></span>
        <span v-else-if="lessons.length">已就绪 <b>{{ readyCount }} / {{ lessons.length }}</b></span>
      </div>
      <el-progress v-if="current" :percentage="currentPercent" :stroke-width="6" :show-text="false" aria-label="当前课时活动完成比例" />
      <div v-if="failedActivities" class="failure">{{ failedActivities }} 个活动待修复，生成结束后可单独重试。</div>
      <div v-else-if="failedLessons" class="failure">{{ failedLessons }} 个课时待处理，请在生成结束后查看原因。</div>
    </div>
    <el-progress v-else :percentage="project.progress || 0" :stroke-width="8" />
  </section>
</template>

<script setup>
import { computed } from 'vue'
import { Loading } from '@element-plus/icons-vue'

const props = defineProps({
  project: { type: Object, required: true },
  lessons: { type: Array, required: true },
  interactive: Boolean,
  interrupted: Boolean,
})
const waiting = computed(() => {
  if (props.project.generationStatus === 'WAITING') return '正在等待课程资料就绪'
  if (props.project.currentStage === 'CONFIG') return '等待模型返回课程骨架'
  return ''
})
const interactiveLessons = computed(() => props.interactive &&
  ['OUTLINE_REVIEW', 'LESSON_REVIEW'].includes(props.project.currentStage))
const readyCount = computed(() => props.lessons.filter(lesson => lesson.status === 'GENERATED').length)
const failedLessons = computed(() => props.lessons.filter(lesson => lesson.status === 'FAILED').length)
const failedActivities = computed(() => props.lessons.reduce((sum, lesson) => sum + (lesson.failedActivityCount || 0), 0))
// A failed activity can coexist with pending work. Only count successful
// activities as completed, and never treat course progress as elapsed time.
const current = computed(() => props.lessons.find(lesson =>
  lesson.activityCount > lesson.completedActivityCount + lesson.failedActivityCount))
const currentPercent = computed(() => Math.floor(100 * current.value.completedActivityCount / current.value.activityCount))
const heading = computed(() => {
  if (props.interrupted) return '正在重新连接'
  if (props.project.generationStatus === 'WAITING') return '等待课程资料处理，有可用内容后自动生成'
  if (props.project.generationStatus === 'RECOVERING_R19') return '正在恢复先前的互动课件生成'
  const stage = props.project.currentStage
  if (stage === 'CONFIG') return '正在设计课程骨架'
  if (interactiveLessons.value) {
    if (current.value) return '正在生成互动活动'
    if (!props.lessons.length || readyCount.value + failedLessons.value < props.lessons.length) return '正在生成课时正文'
    return '正在整理备课草稿'
  }
  if (stage === 'OUTLINE_REVIEW' || stage === 'LESSON_REVIEW') return '正在生成课时 Markdown'
  if (stage === 'QUESTION_REVIEW') return '正在按章节生成题目'
  return '正在重写所选内容'
})
</script>

<style scoped>
.generation-banner {
  display: grid;
  grid-template-columns: minmax(280px, 1fr) minmax(0, 1fr);
  gap: var(--space-6);
  align-items: center;
  margin-top: var(--space-5);
  padding: var(--space-4) var(--space-5);
  color: var(--text-body);
  font-size: var(--text-sm);
  background: var(--surface-accent);
  border: 1px solid var(--line-accent);
  border-radius: var(--radius-lg);
  overflow-wrap: anywhere;
}
.run-context { display: flex; align-items: center; gap: var(--space-3); }
.spinner { flex: none; color: var(--el-color-primary); font-size: 22px; }
strong, b { color: var(--text-strong); font-size: 15px; }
p { margin: 2px 0 0; }
.run-meta { display: flex; flex-wrap: wrap; align-items: baseline; justify-content: space-between; gap: 0 var(--space-2); }
.run-meta > :last-child { white-space: nowrap; }
b { margin-left: 4px; font-variant-numeric: tabular-nums; }
.run-details .el-progress, .failure { margin-top: var(--space-2); }
.failure, .interrupted .spinner { color: var(--caution); }
@media (max-width: 850px) {
  .generation-banner { grid-template-columns: minmax(0, 1fr); gap: var(--space-3); padding: var(--space-3); }
  .run-context { align-items: flex-start; gap: var(--space-2); }
  .spinner { font-size: 16px; margin-top: 3px; }
}
@media (prefers-reduced-motion: reduce) { .spinner { animation: none; } }
</style>
