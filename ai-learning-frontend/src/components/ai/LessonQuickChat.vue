<template>
  <el-card class="quick-chat-card" :class="{ expanded }" ref="card">
    <template #header>
      <div class="chat-heading">
        <strong>课时快问</strong>
        <el-button text type="primary" size="small" :aria-expanded="expanded"
          :aria-label="expanded ? '收起课时问答' : '展开课时问答'" @click="emit('toggle')">
          {{ expanded ? '收起问答' : '展开问答' }}
        </el-button>
      </div>
    </template>
    <AssistantConversation
      :course-id="courseId"
      :lesson-id="lessonId"
      :lesson-title="lessonTitle"
      :task-context="{ currentVideoTime, selectedText: '' }"
      :selected-context="practice"
      :verify-selection="practice?.verify"
      @context-consumed="clearPractice"
      compact
    />
  </el-card>
</template>
<script setup>
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useAssistant } from '@/composables/useAssistant'
import AssistantConversation from '@/components/assistant/AssistantConversation.vue'
const props = defineProps({
  expanded: Boolean,
  courseId: Number,
  lessonId: Number,
  lessonTitle: String,
  noteContent: String,
  videoSummaryMd: String,
  currentVideoTime: Number,
})
const emit = defineEmits(['toggle'])
const card = ref(null)
const practice = ref(null)
const state = useAssistant().stateFor(props)

function clearPractice() {
  if (practice.value?.prompt === state.draft) state.draft = ''
  practice.value = null
}

function cancelPractice(activityId) {
  if (practice.value?.activityId === activityId) clearPractice()
}

async function openPractice({ activityId, correct, text, verify }) {
  if (!state.ready || state.generating || state.requestId || state.readOnly) {
    ElMessage.warning('课时问答暂时不可用，请稍后重试。')
    return
  }
  if (state.draft.trim() && state.draft !== practice.value?.prompt) {
    ElMessage.warning('已保留未发送的问题，请先发送或清空。')
  } else {
    const prompt = correct
      ? '请围绕这个知识点出一道变式练习。先只出题，等我回答后再解释。'
      : '请用一个反例挑战我的判断。先给出情境和问题，等我回答后再解释。'
    practice.value = { activityId, text, prompt, verify, lessonTitle: correct ? '变式练习' : '反例挑战' }
    state.draft = prompt
  }
  await nextTick()
  const input = card.value?.$el.querySelector('textarea')
  input?.focus({ preventScroll: true })
  const bounds = input?.getBoundingClientRect()
  if (bounds && (bounds.top < 130 || bounds.bottom > window.innerHeight - 64)) {
    input.scrollIntoView({ block: 'center' })
  }
}

watch(() => state.draft, text => { if (!text.trim()) clearPractice() })
onBeforeUnmount(() => {
  // The assistant shares a course/lesson session. A release-bound selection must not follow it.
  if (practice.value) state.draft = ''
  clearPractice()
})
defineExpose({ openPractice, cancelPractice })
</script>
<style scoped>
.quick-chat-card {
  height: 650px;
}
.chat-heading { display: flex; align-items: center; justify-content: space-between; }
.chat-heading .el-button { flex-shrink: 0; }
.quick-chat-card.expanded { height: clamp(410px, calc(100dvh - var(--topbar-height) - 153px), 830px); }
@media (max-width: 1039px) {
  .expanded .chat-heading .el-button::before { content: '返回课时 · '; white-space: pre; }
}
@media (min-width: 1200px) {
  .quick-chat-card { height: clamp(480px, calc(100dvh - var(--topbar-height) - 164px), 650px); }
}
:deep(.selected-context-card p) {
  display: block;
  max-height: 7.2em;
  overflow: auto;
  overflow-wrap: anywhere;
}
:deep(.el-card__body) {
  height: calc(100% - 62px);
  box-sizing: border-box;
}
</style>
