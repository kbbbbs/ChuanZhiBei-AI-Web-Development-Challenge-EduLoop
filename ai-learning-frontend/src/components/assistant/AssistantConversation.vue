<template>
  <section
    class="assistant-conversation"
    :class="{ compact }"
    data-testid="assistant-conversation"
  >
    <header class="conversation-toolbar">
      <span class="scope-label">{{ scopeLabel }}</span>
      <div class="toolbar-actions">
        <el-select
          v-if="historyEnabled"
          :model-value="state.sessionId"
          aria-label="历史对话"
          placeholder="历史对话"
          clearable
          :disabled="Boolean(state.requestId)"
          @change="switchSession"
        >
          <el-option
            v-for="session in assistant.matchingSessions(scope)"
            :key="session.id"
            :label="`${session.title || '新对话'}${session.readOnly ? '（历史）' : ''}`"
            :value="session.id"
          />
        </el-select>
        <el-button :disabled="Boolean(state.requestId)" @click="startNew"
          >新对话</el-button
        >
        <el-button
          v-if="state.sessionId && !compact"
          :disabled="Boolean(state.requestId)"
          @click="rename"
          >修改标题</el-button
        >
        <el-button
          v-if="state.sessionId && !compact"
          :disabled="Boolean(state.requestId)"
          @click="remove"
          >删除对话</el-button
        >
        <el-button v-if="expandable" @click="expand">展开对话</el-button>
      </div>
    </header>
    <div
      ref="messageList"
      v-loading="state.loading"
      class="conversation-messages"
      aria-live="polite"
    >
      <el-empty
        v-if="state.ready && !state.messages.length"
        description="可以提问，也可以告诉我你要完成的任务"
        :image-size="50"
      />
      <article
        v-for="(message, index) in state.messages"
        :key="message.id || index"
        class="conversation-message"
        :class="message.role"
      >
        <span class="message-role">{{
          message.role === 'user' ? '你' : assistantName
        }}</span>
        <template v-if="message.sections?.length">
          <section
            v-for="(section, sectionIndex) in message.sections"
            :key="sectionIndex"
            class="answer-section"
          >
            <strong>{{ sectionLabel(section.type) }}</strong>
            <div v-html="renderMarkdown(section.content || '')" />
          </section>
        </template>
        <div v-else v-html="renderMarkdown(message.content || '')" />
        <RagCitations
          v-if="message.citations?.length"
          :course-id="scope.courseId"
          :citations="message.citations"
        />
        <GraphEvidencePaths :course-id="scope.courseId" :paths="message.graphPaths || []" />
        <p v-if="message.warning" class="message-warning">
          {{ message.warning }}
        </p>
        <p
          v-if="
            ['CANCELLED', 'INTERRUPTED', 'cancelled', 'interrupted'].includes(
              message.status,
            )
          "
          class="message-warning"
        >
          {{
            String(message.status).toUpperCase() === 'CANCELLED'
              ? '已停止生成'
              : '回答已中断，可以重新提问'
          }}
        </p>
        <div
          v-if="message.pendingAction && !user.isStudent"
          class="pending-action"
        >
          <p>
            {{
              message.pendingAction.summary ||
              message.pendingAction.description ||
              message.content
            }}
          </p>
          <el-button
            type="primary"
            :disabled="Boolean(message.actionResult)"
            @click="previewAction(message)"
            >{{ message.actionResult ? '已执行' : '查看并确认操作' }}</el-button
          >
        </div>
        <p v-if="message.actionResult" class="action-result">
          {{ message.actionResult }}
        </p>
      </article>
      <p v-if="state.generating" class="generation-status" role="status">
        正在处理，可以收起窗口稍后查看…
      </p>
    </div>
    <el-alert
      v-if="state.error"
      :title="state.error"
      type="error"
      :closable="false"
      show-icon
    >
      <el-button
        v-if="state.canRetry"
        size="small"
        @click="assistant.retry(state)"
        >重试</el-button
      >
    </el-alert>
    <p v-if="selectedContext?.text" class="selected-context">
      已选文字 {{ selectedContext.text.slice(0, 100)
      }}<el-button text @click="$emit('context-consumed')">移除</el-button>
    </p>
    <el-alert
      v-if="state.readOnly"
      title="历史对话仅供查看，可开始新对话继续提问"
      type="info"
      :closable="false"
    />
    <footer v-else class="conversation-input">
      <el-input
        v-model="state.draft"
        type="textarea"
        :rows="compact ? 2 : 3"
        maxlength="12000"
        placeholder="输入问题，Ctrl + Enter 发送"
        :disabled="!state.ready || state.generating"
        @keydown.ctrl.enter.prevent="send"
      />
      <div class="input-actions">
        <el-button v-if="state.requestId" @click="assistant.cancel(state)"
          >停止生成</el-button
        >
        <el-button
          type="primary"
          :disabled="
            !state.ready || !state.draft.trim() || Boolean(state.requestId)
          "
          @click="send"
          >发送</el-button
        >
      </div>
    </footer>
    <el-dialog
      v-model="actionVisible"
      title="确认操作"
      width="min(580px, 95vw)"
      :close-on-click-modal="false"
      append-to-body
    >
      <p>
        {{
          action?.summary || action?.description || '请检查操作对象和变更内容'
        }}
      </p>
      <dl class="action-parameters">
        <template v-for="field in actionParameters" :key="field.key"
          ><dt>{{ field.label }}</dt>
          <dd>{{ field.value }}</dd></template
        >
      </dl>
      <el-alert
        v-if="action?.confirmationText"
        :title="`请输入确认文字 ${action.confirmationText}`"
        type="warning"
        :closable="false"
      />
      <el-input
        v-if="action?.confirmationText"
        v-model="confirmation"
        aria-label="高风险确认文字"
      />
      <el-alert
        v-if="actionError"
        :title="actionError"
        type="error"
        :closable="false"
      />
      <template #footer
        ><el-button @click="actionVisible = false">取消</el-button
        ><el-button
          type="primary"
          :loading="confirming"
          :disabled="
            Boolean(
              action?.confirmationText &&
              confirmation !== action.confirmationText,
            )
          "
          @click="confirm"
          >确认执行</el-button
        ></template
      >
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '@/store/user'
import {
  useAssistant,
  assistantError,
  assistantSectionLabel as sectionLabel,
} from '@/composables/useAssistant'
import { confirmAgentAction } from '@/api/agent'
import { renameAssistantSession } from '@/api/assistant'
import RagCitations from '@/components/knowledge/RagCitations.vue'
import GraphEvidencePaths from '@/components/knowledge/GraphEvidencePaths.vue'
import { renderMarkdown } from '@/utils/markdown'

const props = defineProps({
  courseId: Number,
  lessonId: Number,
  courseTitle: String,
  lessonTitle: String,
  sessionId: [Number, String],
  compact: Boolean,
  expandable: Boolean,
  selectedContext: Object,
  draftPrompt: String,
  draftVersion: Number,
  taskContext: Object,
  historyEnabled: { type: Boolean, default: true },
})
const emit = defineEmits(['context-consumed', 'session-change', 'expand'])
const user = useUserStore(),
  router = useRouter(),
  assistant = useAssistant()
const scope = computed(() => ({
  courseId: props.courseId || null,
  lessonId: props.lessonId || null,
}))
const state = computed(() => assistant.stateFor(scope.value))
const assistantName = computed(() => (user.isStudent ? '智能学伴' : '智能助手'))
const scopeLabel = computed(() =>
  props.lessonId
    ? `${props.courseTitle || '当前课程'} · ${props.lessonTitle || `课时 ${props.lessonId}`}`
    : props.courseId
      ? props.courseTitle || `课程 ${props.courseId}`
      : '通用对话',
)
const messageList = ref(null),
  actionVisible = ref(false),
  actionMessage = ref(null),
  confirmation = ref(''),
  confirming = ref(false),
  actionError = ref('')
const action = computed(() => actionMessage.value?.pendingAction)
const actionLabels = {
  courseId: '课程编号',
  courseTitle: '课程名称',
  title: '名称',
  name: '名称',
  classId: '教学班编号',
  classIds: '开放教学班编号',
  chapterId: '章节编号',
  lessonId: '课时编号',
  studentId: '学生编号',
  teacherId: '教师编号',
  className: '教学班名称',
  content: '内容',
  description: '说明',
  status: '目标状态',
  sortOrder: '排序',
  difficulty: '难度',
  categoryId: '分类编号',
  noticeId: '通知编号',
  homeworkId: '作业编号',
  resourceUrl: '资源地址',
  semester: '学期',
  parameters: '操作内容',
}
const actionParameters = computed(() => {
  const parameters = action.value?.parameters || {}
  const schema = Array.isArray(parameters.parameterSchema)
    ? parameters.parameterSchema
    : []
  return Object.entries(parameters)
    .filter(
      ([key]) =>
        ![
          'parameterSchema',
          'missingRequiredFields',
          'requiredAnyOf',
          'rawRequest',
          'workflowVersion',
          'contentVersion',
          'version',
          'expectedVersion',
        ].includes(key),
    )
    .map(([key, value]) => ({
      key,
      label:
        schema.find((field) => field.name === key)?.label ||
        actionLabels[key] ||
        '操作参数',
      value: Array.isArray(value)
        ? value.join('、')
        : typeof value === 'object'
          ? JSON.stringify(value)
          : value,
    }))
})

watch(
  () => [props.courseId, props.lessonId, props.sessionId],
  async () => {
    try {
      await assistant.open(scope.value, props.sessionId)
    } catch {
      /* visible state error */
    }
  },
  { immediate: true },
)
watch(
  () => props.draftVersion,
  () => {
    if (props.draftPrompt) state.value.draft = props.draftPrompt
  },
  { immediate: true },
)
watch(
  () => state.value.sessionId,
  (id) => emit('session-change', id),
)
watch(
  () => [state.value.messages.length, state.value.generating],
  async () => {
    await nextTick()
    messageList.value?.scrollTo({ top: messageList.value.scrollHeight })
  },
)
async function startNew() {
  try {
    await assistant.newSession(scope.value)
  } catch (error) {
    state.value.error = assistantError(error)
  }
}
async function switchSession(id) {
  if (id) {
    try {
      await assistant.open(scope.value, id)
    } catch {
      /* visible error */
    }
  }
}
async function remove() {
  try {
    await ElMessageBox.confirm('删除这段对话？', '删除对话', {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await assistant.remove(state.value)
  } catch (error) {
    state.value.error = assistantError(error)
  }
}
async function rename() {
  try {
    const current = assistant.workspace.sessions.find(
      (session) => String(session.id) === String(state.value.sessionId),
    )
    const { value } = await ElMessageBox.prompt('输入对话标题', '修改标题', {
      inputValue: current?.title || '',
      inputValidator: (value) => Boolean(value?.trim()) || '请输入标题',
    })
    await renameAssistantSession(state.value.sessionId, value.trim())
    await assistant.loadSessions()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close')
      state.value.error = assistantError(error)
  }
}
async function send() {
  if (!state.value.draft.trim() || state.value.requestId || !state.value.ready)
    return
  const context = {
    ...props.taskContext,
    selectedText:
      props.selectedContext?.text || props.taskContext?.selectedText || '',
  }
  try {
    await assistant.send(scope.value, state.value.draft.trim(), 'CHAT', context)
    emit('context-consumed')
  } catch {
    /* visible error */
  }
}
async function expand() {
  if (!state.value.sessionId) await startNew()
  router.push({
    path: '/knowledge-base',
    query: {
      sessionId: state.value.sessionId,
      courseId: props.courseId || undefined,
      lessonId: props.lessonId || undefined,
    },
  })
  emit('expand')
}
function previewAction(message) {
  actionMessage.value = message
  confirmation.value = ''
  actionError.value = ''
  actionVisible.value = true
}
async function confirm() {
  confirming.value = true
  actionError.value = ''
  try {
    const response = await confirmAgentAction({
      actionId: action.value.actionId,
      confirmed: true,
      confirmationText: confirmation.value || null,
    })
    if (response?.code && String(response.code) !== '200')
      throw new Error(response.msg || '操作失败')
    const result = response?.data || response
    actionMessage.value.actionResult =
      result?.message || result?.summary || '操作已完成'
    actionVisible.value = false
  } catch (error) {
    actionError.value = assistantError(error)
  } finally {
    confirming.value = false
  }
}
defineExpose({ sessionId: computed(() => state.value.sessionId) })
</script>

<style scoped>
.assistant-conversation {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 420px;
  height: min(72vh, 760px);
  gap: 12px;
}
.conversation-toolbar,
.toolbar-actions,
.input-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.conversation-toolbar {
  justify-content: space-between;
}
.scope-label {
  font-weight: 600;
  color: var(--text-strong);
}
.toolbar-actions .el-select {
  width: 170px;
}
.conversation-messages {
  overflow: auto;
  flex: 1;
  min-height: 130px;
  padding: 8px;
}
.conversation-message {
  margin: 0 0 18px;
  padding: 14px;
  border-radius: 12px;
  background: var(--surface-muted, var(--surface-base));
  overflow-wrap: anywhere;
}
.conversation-message.user {
  margin-left: 12%;
  background: var(--accent-soft);
}
.message-role {
  font-size: 12px;
  color: var(--text-muted);
}
.answer-section {
  margin-top: 12px;
}
.answer-section > strong {
  font-size: 13px;
  color: var(--text-muted);
}
.message-warning,
.generation-status {
  color: var(--text-muted);
  font-size: 13px;
}
.input-actions {
  justify-content: flex-end;
  margin-top: 8px;
}
.selected-context {
  font-size: 13px;
  margin: 0;
  color: var(--text-muted);
}
.compact {
  height: 100%;
  min-height: 300px;
}
.compact .conversation-toolbar {
  align-items: flex-start;
}
.compact .toolbar-actions .el-select {
  width: 125px;
}
.compact .conversation-message {
  padding: 10px;
}
.action-parameters {
  display: grid;
  grid-template-columns: minmax(90px, 1fr) 2fr;
  gap: 10px;
  overflow-wrap: anywhere;
}
.action-parameters dd {
  margin: 0;
}
.action-parameters dt {
  color: var(--text-muted);
}
.action-result {
  color: var(--el-color-success);
}
:deep(pre) {
  overflow: auto;
}
:deep(img) {
  max-width: 100%;
}
@media (max-width: 600px) {
  .conversation-toolbar {
    gap: 8px;
  }
  .toolbar-actions {
    width: 100%;
  }
  .assistant-conversation {
    height: 72vh;
  }
  .compact {
    height: 100%;
  }
}
</style>
