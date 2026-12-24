<template>
  <p v-if="!attempts.length">暂无作答记录。</p>
  <ol v-else-if="learners" class="attempts teacher-rows" aria-label="作答记录">
    <li v-for="item in attempts" :key="item.sequence">
      <strong>{{ learners[item.studentId] || '学生 ' + item.studentId }}
        <small>{{ attemptLabels.get(item.sequence) }}</small>
      </strong>
      <div>
        <div>{{ item.answer || '作答内容暂不可查看' }}</div>
        <p v-if="item.feedback">{{ item.feedback }}</p>
        <small>{{ date(item.acceptedAt) }} · 课时版本 {{ String(item.lessonReleaseId).slice(-8) }} · 活动版本 {{ item.activityVersion }}</small>
      </div>
      <strong :class="item.correct ? 'right' : 'wrong'">{{ item.correct ? '正确' : '有误' }}</strong>
    </li>
  </ol>
  <ol v-else class="attempts" aria-label="作答记录">
    <li v-for="item in attempts" :key="item.sequence">
      <div class="attempt-title">
        <strong>{{ item.title }}</strong>
        <span :class="{ correct: item.correct }">{{ item.correct ? '正确' : '有误' }}</span>
      </div>
      <p class="attempt-meta">
        {{ item.className || '原教学班' }}
        <template v-if="item.lessonReleaseId"> · 课时版本 {{ String(item.lessonReleaseId).slice(-8) }}</template>
        · 活动版本 {{ item.activityVersion }} · {{ date(item.acceptedAt) }}
      </p>
      <p v-if="item.answer">作答：{{ item.answer }}</p>
      <details v-if="item.feedback"><summary>查看反馈</summary><p>{{ item.feedback }}</p></details>
    </li>
  </ol>
</template>

<script setup>
import { computed } from 'vue'
const props = defineProps({ attempts: { type: Array, default: () => [] }, learners: Object, complete:Boolean })
const attemptLabels = computed(() => {
  // The service pages newest first. The oldest visible answer can only
  // be called "first" after all pages of this selection have been read.
  const bounds = new Map()
  for (const item of props.attempts) {
    if (!bounds.has(item.studentId)) bounds.set(item.studentId, {latest:item.sequence})
    bounds.get(item.studentId).first = item.sequence
  }
  const result = new Map()
  for (const {first,latest} of bounds.values()) {
    result.set(latest,'最近')
    if (props.complete) result.set(first,first===latest?'首次 · 最近':'首次')
  }
  return result
})
const formatter = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })
function date(value) { return value ? formatter.format(new Date(value)) : '' }
</script>

<style scoped>
.attempts { margin: 0; padding: 0; list-style: none; }
li { padding-block: var(--space-3); border-bottom: 1px solid var(--el-border-color-light); overflow-wrap: anywhere; }
.attempt-title { display: flex; justify-content: space-between; gap: var(--space-2); }
.attempt-title span { color: var(--el-color-warning-dark-2); flex-shrink: 0; }
.attempt-title .correct { color: var(--el-color-success-dark-2); }
summary {color:var(--accent);cursor:pointer;padding-block:6px;width:fit-content}
.attempt-meta { color: var(--el-text-color-secondary); font-size: var(--el-font-size-small); }
.teacher-rows li {display:grid;grid-template-columns:minmax(76px,17%) minmax(0,1fr) auto;gap:12px;font-size:14px;line-height:1.65}
.teacher-rows small,.teacher-rows p {display:block;color:var(--text-subtle);font-size:13px;font-weight:400;margin-top:3px}
.teacher-rows .right {color:var(--positive)}
.teacher-rows .wrong {color:var(--el-color-warning-dark-2)}
@media(max-width:650px){
  .teacher-rows li {grid-template-columns:minmax(0,1fr) auto;gap:6px}
  .teacher-rows li>div {grid-column:1/-1;grid-row:2}
  .teacher-rows strong small {display:inline;margin-left:8px}
}
p { margin: 5px 0 0; }
</style>
