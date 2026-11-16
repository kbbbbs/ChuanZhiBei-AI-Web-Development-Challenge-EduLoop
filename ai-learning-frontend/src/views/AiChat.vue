<template>
  <div v-if="embedded" class="embedded-assistant">
    <AssistantConversation
      :course-id="pageScope.courseId"
      :lesson-id="pageScope.lessonId"
      :course-title="assistantPageContext.courseTitle"
      :lesson-title="assistantPageContext.lessonTitle"
      :selected-context="selectedContext"
      :draft-prompt="draftPrompt"
      :draft-version="draftVersion"
      compact
      expandable
      @context-consumed="$emit('context-consumed')"
      @expand="$emit('expand')"
    />
  </div>
  <div v-else class="workspace-page assistant-page">
    <PageHeader :title="user.isStudent ? '智能学伴' : '智能助手'" />
    <div class="assistant-page-controls">
      <el-select
        v-if="!user.isAdmin"
        v-model="selectedCourseId"
        aria-label="对话课程"
        placeholder="选择课程"
        :loading="coursesLoading"
        @change="changeCourse"
      >
        <el-option label="通用对话" :value="0" />
        <el-option
          v-for="course in courses"
          :key="course.id"
          :label="course.title"
          :value="Number(course.id)"
        />
      </el-select>
      <el-select
        :model-value="route.query.sessionId || undefined"
        aria-label="课程对话记录"
        placeholder="课程对话记录"
        @change="openHistory"
      >
        <el-option
          v-for="session in courseSessions"
          :key="session.id"
          :value="String(session.id)"
          :label="`${session.title || '新对话'}${session.lessonId ? ` · 课时 ${session.lessonId}` : ''}${session.readOnly ? '（历史）' : ''}`"
        />
      </el-select>
      <el-button v-if="selectedLessonId" @click="backToCourse"
        >返回课程对话</el-button
      >
      <router-link v-if="user.isAdmin" to="/settings/assistants"
        >助手设置</router-link
      >
    </div>
    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false"
      ><el-button @click="loadCourses">重新加载</el-button></el-alert
    >
    <AssistantConversation
      :course-id="selectedCourseId || undefined"
      :course-title="courseTitle"
      :lesson-id="selectedLessonId || undefined"
      :session-id="route.query.sessionId"
      :history-enabled="false"
    />
  </div>
</template>
<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/store/user'
import {
  assistantPageContext,
  assistantError,
  useAssistant,
} from '@/composables/useAssistant'
import { getCourses } from '@/utils/course'
import { unwrapAssistant } from '@/api/assistant'
import AssistantConversation from '@/components/assistant/AssistantConversation.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
const props = defineProps({
  embedded: Boolean,
  selectedContext: Object,
  draftPrompt: String,
  draftVersion: Number,
})
defineEmits(['context-consumed', 'expand'])
const user = useUserStore(),
  route = useRoute(),
  router = useRouter(),
  assistant = useAssistant()
const selectedCourseId = ref(Number(route.query.courseId) || 0),
  selectedLessonId = ref(Number(route.query.lessonId) || 0)
const courses = ref([]),
  coursesLoading = ref(false),
  loadError = ref('')
const pageScope = computed(() => ({
  courseId:
    Number(
      route.params.courseId ||
        (route.name === 'CourseDetail' ? route.params.id : null),
    ) ||
    undefined,
  lessonId: route.name === 'CourseLearn'
    ? Number(route.query.lessonId) || assistantPageContext.lessonId || undefined
    : undefined,
}))
const courseTitle = computed(
  () =>
    courses.value.find((course) => Number(course.id) === selectedCourseId.value)
      ?.title,
)
const courseSessions = computed(() =>
  assistant.workspace.sessions.filter(
    (session) => Number(session.courseId || 0) === selectedCourseId.value,
  ),
)
function openHistory(id) {
  const session = assistant.workspace.sessions.find(
    (item) => String(item.id) === String(id),
  )
  if (!session) return
  router.replace({
    path: '/knowledge-base',
    query: {
      sessionId: session.id,
      courseId: session.courseId || undefined,
      lessonId: session.lessonId || undefined,
    },
  })
}
async function loadCourses() {
  if (props.embedded || user.isAdmin) return
  coursesLoading.value = true
  loadError.value = ''
  try {
    const result = []
    let pageNum = 1,
      total
    do {
      const data = unwrapAssistant(
        await getCourses({
          pageNum,
          pageSize: 100,
          box: user.isTeacher ? 'all' : 'completed',
        }),
      )
      const rows = Array.isArray(data) ? data : data?.records || []
      result.push(...rows)
      total = Number(data?.total ?? result.length)
      pageNum++
      if (!rows.length) break
    } while (result.length < total)
    courses.value = result
  } catch (error) {
    loadError.value = assistantError(error)
  } finally {
    coursesLoading.value = false
  }
}
function changeCourse() {
  selectedLessonId.value = 0
  router.replace({
    path: '/knowledge-base',
    query: selectedCourseId.value ? { courseId: selectedCourseId.value } : {},
  })
}
function backToCourse() {
  selectedLessonId.value = 0
  router.replace({
    path: '/knowledge-base',
    query: { courseId: selectedCourseId.value },
  })
}
watch(
  () => [route.query.courseId, route.query.lessonId, route.query.sessionId],
  async () => {
    selectedCourseId.value = Number(route.query.courseId) || 0
    selectedLessonId.value = Number(route.query.lessonId) || 0
    if (route.query.sessionId && !route.query.courseId) {
      try {
        const sessions = await assistant.loadSessions(),
          session = sessions.find(
            (item) => String(item.id) === String(route.query.sessionId),
          )
        if (session?.courseId) {
          selectedCourseId.value = Number(session.courseId)
          selectedLessonId.value = Number(session.lessonId) || 0
        }
      } catch (error) {
        loadError.value = assistantError(error)
      }
    }
  },
  { immediate: true },
)
loadCourses()
</script>
<style scoped>
.assistant-page-controls {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}
.assistant-page-controls .el-select {
  width: min(350px, 100%);
}
.assistant-page {
  max-width: 1200px;
  margin: auto;
}
.embedded-assistant {
  height: 100%;
  min-height: 0;
}
</style>
