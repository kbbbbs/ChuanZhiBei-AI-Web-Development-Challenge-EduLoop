<template>
  <el-card class="quick-chat-card">
    <template #header>
      <div class="chat-header">
        <div class="chat-title">
          <el-icon><ChatDotRound /></el-icon>
          <span>课时快问</span>
        </div>
        <div class="chat-controls">
          <el-button size="small" :icon="RefreshRight" title="新对话" aria-label="新对话" :disabled="!ready || loading" @click="handleNewSession" />
        </div>
      </div>
      <p class="material-scope" data-testid="lesson-chat-scope" aria-live="polite">
        <template v-if="materialsState === 'loading'">正在读取本课程资料…</template>
        <template v-else-if="usableMaterials.length">依据课程资料回答：{{ materialSummary }}</template>
        <template v-else-if="materialsState === 'empty'">
          本课程还没有可用于问答的资料。<template v-if="isTeacher">可在「知识库」上传资料并授权给本课程。</template><template v-else>请联系任课教师添加。</template>
          <router-link v-if="isTeacher" to="/teacher-knowledge-base">去知识库</router-link>
        </template>
        <template v-else-if="materialsState === 'error'">课程资料暂时无法读取，请稍后刷新。</template>
      </p>
    </template>

    <div ref="messagesContainer" class="chat-messages">
      <el-empty v-if="messages.length === 0" description="暂无对话" />
      <div
        v-for="(msg, index) in messages"
        :key="index"
        class="message-row"
        :class="msg.role === 'user' ? 'user-row' : 'assistant-row'"
      >
        <div class="message-bubble" :class="{ streaming: msg.streaming, error: msg.error }">
          <div v-if="msg.content" v-html="renderMarkdown(msg.content)"></div>
          <span v-else-if="msg.streaming" class="typing-text">...</span>
          <p v-if="msg.streaming" class="typing-text">{{ progress }}</p>
          <p v-if="msg.status === 'cancelled'" class="typing-text">已停止生成，回答未完成。</p>
          <p v-if="msg.error" class="error-text">{{ msg.errorMessage }}</p>
          <RagCitations :course-id="courseId" :citations="msg.citations || []" />
          <RagAnswerStatus :status="msg.status" :warning="msg.warning" />
        </div>
      </div>
    </div>

    <div class="chat-input">
      <el-input
        v-model="question"
        type="textarea"
        :rows="2"
        resize="none"
        placeholder="针对本课时提问"
        :disabled="!ready"
        @keydown.ctrl.enter="handleSend"
      />
      <div class="input-actions">
        <el-button v-if="loading" size="small" @click="cancel">停止生成</el-button>
        <el-button
          type="primary"
          size="small"
          :icon="Position"
          :loading="loading"
          :disabled="!canSend"
          @click="handleSend"
        >
          发送
        </el-button>
      </div>
    </div>
  </el-card>
</template>

<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { listCourseMaterials, listSessions, ragList, unwrapRag } from '@/api/rag'
import { ElMessage } from 'element-plus'
import { ChatDotRound, Position, RefreshRight } from '@element-plus/icons-vue'
import { useUserStore } from '@/store/user'
import { useNativeRag } from '@/composables/useNativeRag'
import RagCitations from '@/components/knowledge/RagCitations.vue'
import RagAnswerStatus from '@/components/knowledge/RagAnswerStatus.vue'
import { renderMarkdown } from '@/utils/markdown'
import { buildLessonAiPrompt } from '@/utils/lessonAiPrompt'

const props = defineProps({
  lessonTitle: {
    type: String,
    default: ''
  },
  noteContent: {
    type: String,
    default: ''
  },
  videoSummaryMd: {
    type: String,
    default: ''
  },
  currentVideoTime: {
    type: Number,
    default: 0
  },
  courseId: {
    type: Number,
    default: null
  },
  lessonId: {
    type: Number,
    default: null
  }
})

const userStore = useUserStore()
const {
  messages,
  loading,
  currentSessionId,
  useCourseContext,
  createCourseSession,
  restoreSession,
  progress,
  cancel,
  sendMessage
} = useNativeRag()

const question = ref('')
const messagesContainer = ref(null)
const materials = ref([])
const materialsState = ref('loading') // loading | ready | empty | error

const canUseAssistant = computed(() => userStore.isLoggedIn)
const isTeacher = computed(() => ['teacher', 'admin'].includes(userStore.roleCode))
const usableMaterials = computed(() => materials.value.filter(item => Number(item.searchable) === 1 || item.searchable === true))
const materialSummary = computed(() => {
  const names = usableMaterials.value.map(item => `《${item.title}》`)
  return names.length > 2 ? `${names.slice(0, 2).join('、')} 等 ${names.length} 份` : names.join('、')
})
const ready = computed(() => canUseAssistant.value && materialsState.value === 'ready')
const canSend = computed(() => ready.value && Boolean(question.value.trim()) && !loading.value)

// Materials come from the course grants, and the latest conversation of this lesson is resumed.
onMounted(async () => {
  if (!canUseAssistant.value || !props.courseId) { materialsState.value = 'error'; return }
  useCourseContext(props.courseId, props.lessonId)
  try {
    materials.value = ragList(await listCourseMaterials(props.courseId))
    materialsState.value = usableMaterials.value.length ? 'ready' : 'empty'
  } catch { materialsState.value = 'error'; return }
  if (materialsState.value !== 'ready') return
  try {
    const previous = ragList(unwrapRag(await listSessions()))
      .find(session => session.courseId === props.courseId && session.lessonId === props.lessonId)
    if (previous) await restoreSession(previous)
  } catch { /* a new conversation starts on the first question */ }
})

watch(messages, async () => {
  await nextTick()
  if (messagesContainer.value) {
    messagesContainer.value.scrollTop = messagesContainer.value.scrollHeight
  }
}, { deep: true })

const handleNewSession = async () => {
  if (!ready.value) return
  try { await createCourseSession('课时快问') } catch { ElMessage.error('新对话创建失败，请重试') }
}

const handleSend = async () => {
  const value = question.value.trim()
  if (!canUseAssistant.value) {
    ElMessage.warning('请先登录后使用 AI')
    return
  }
  if (!ready.value) return
  if (!value || loading.value) return

  const prompt = buildLessonAiPrompt({
    task: 'quick_chat',
    question: value,
    lessonTitle: props.lessonTitle,
    noteContent: props.noteContent,
    videoSummaryMd: props.videoSummaryMd,
    selectedText: readSelectedText(),
    currentVideoTime: props.currentVideoTime
  })

  question.value = ''
  try {
    if (!currentSessionId.value) await createCourseSession('课时快问')
    await sendMessage('knowledge', prompt, value)
  } catch (e) {
    // useNativeRag 已提示
  }
}

const readSelectedText = () => {
  const text = window.getSelection?.().toString()?.trim()
  return text || ''
}
</script>

<style scoped>
.quick-chat-card {
  margin-top: 16px;
}

.chat-header,
.chat-title,
.chat-controls,
.input-actions {
  display: flex;
  align-items: center;
}

.chat-header {
  justify-content: space-between;
  gap: 10px;
}

.chat-title {
  gap: 6px;
  font-weight: 600;
}

.chat-controls {
  gap: 6px;
}

.material-scope {
  margin: 8px 0 0;
  color: var(--text-subtle);
  font-size: var(--text-xs);
  font-weight: 400;
  line-height: 1.6;
}

.chat-messages {
  height: 260px;
  overflow-y: auto;
  padding-right: 4px;
}

.message-row {
  display: flex;
  margin-bottom: 10px;
}

.user-row {
  justify-content: flex-end;
}

.assistant-row {
  justify-content: flex-start;
}

.message-bubble {
  max-width: 88%;
  padding: 8px 10px;
  border-radius: var(--radius-md);
  color: var(--text-body);
  line-height: 1.6;
  font-size: var(--text-sm);
  word-break: break-word;
}

.user-row .message-bubble {
  background: var(--surface-accent);
  border: 1px solid var(--line-accent);
}

.assistant-row .message-bubble {
  background: var(--surface-canvas);
  border: 1px solid var(--line-subtle);
}

.message-bubble.error {
  border-color: var(--critical-line);
}

.typing-text {
  color: var(--text-subtle);
}

.error-text {
  color: var(--critical);
}

.chat-input {
  margin-top: 10px;
}

.input-actions {
  justify-content: flex-end;
  margin-top: 8px;
}

:deep(.message-bubble p) {
  margin: 0 0 6px;
}

:deep(.message-bubble p:last-child) {
  margin-bottom: 0;
}

:deep(.message-bubble ul),
:deep(.message-bubble ol) {
  padding-left: 18px;
  margin: 4px 0;
}
</style>
