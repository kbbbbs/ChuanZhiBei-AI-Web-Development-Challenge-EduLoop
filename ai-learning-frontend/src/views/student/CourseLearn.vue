<template>
  <div class="course-learn" :class="{ 'sidebar-collapsed': isLessonSidebarCollapsed, 'chat-expanded': chatExpanded, 'tools-open': toolsOpen }" v-loading="loading">
    <div class="reader-toolbar">
      <StudentClassSwitch :location="location" :unavailable="loadFailed && !experienceReady" />
      <div v-if="experienceReady" class="reader-controls">
        <el-button text :icon="Expand" :aria-expanded="!isLessonSidebarCollapsed && !toolsOpen"
          :aria-label="isLessonSidebarCollapsed || toolsOpen ? '展开课程目录' : '隐藏课程目录'"
          @click="toggleLessonSidebar">目录</el-button>
        <div v-if="currentLesson" role="tablist" aria-label="课时工具" class="reader-tabs">
          <button v-for="(tab, index) in tools" :id="'tool-' + tab.id" :key="tab.id" type="button" role="tab"
            :aria-selected="activeToolTab === tab.id" :aria-controls="'panel-' + tab.id"
            :tabindex="activeToolTab === tab.id ? 0 : -1" @click="openTool(tab.id)"
            @keydown.left.prevent="stepTool(index - 1)" @keydown.right.prevent="stepTool(index + 1)">
            <el-icon aria-hidden="true"><component :is="tab.icon" /></el-icon>{{ tab.name }}
          </button>
        </div>
      </div>
    </div>
    <ErrorNotice
      v-if="loadFailed"
      class="learn-load-error"
      title="课程内容未完整加载"
      message="请确认课程和班级是否开放，或稍后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadPage"
    />
    <el-row v-if="experienceReady" :gutter="20" class="study-layout">
      <!-- Chapter & Lesson List -->
      <el-col
        v-if="!isLessonSidebarCollapsed"
        v-show="!toolsOpen"
        :span="5"
        class="lesson-sidebar-col"
      >
        <LessonOutline v-model="activeChapters" :chapters="chapters" :title="course.title"
          :current-id="currentLesson?.id" :loading="loading" :load-failed="loadFailed"
          :is-lesson-locked="isLessonLocked" :is-lesson-completed="isLessonCompleted"
          @select="selectLesson" @collapse="toggleLessonSidebar" />
      </el-col>

      <!-- Lesson Content -->
      <el-col id="panel-read" role="tabpanel" aria-labelledby="tool-read" class="lesson-main-col">
        <template v-if="currentLesson">
          <el-card shadow="never" class="lesson-main-card" :data-agent-course-title="course.title || ''">
            <template #header>
              <div class="lesson-header">
                <div class="lesson-context">
                  <span v-if="lessonOrdinal">第 {{ lessonOrdinal }} 课时</span>
                  <span v-if="activityCount">{{ activityCount }} 个互动活动</span>
                  <span v-if="isLessonCompleted(currentLesson.id)" class="finished">已完成</span>
                </div>
                <h1>{{ currentLesson.title }}</h1>
                <div class="lesson-header-actions">
                  <el-button size="small" text :icon="MapLocation" @click="openLearningMap">选择课时</el-button>
                  <el-button size="small" text :icon="Share" @click="router.push({ path: `/courses/${courseId}`, query: { tab: 'graph', classId, lessonId: currentLesson.id } })">知识图谱</el-button>
                </div>
              </div>
            </template>

            <div v-if="isCurrentVideoLesson" class="lesson-content">
              <div v-if="playbackLoading" class="media-state" v-loading="playbackLoading"></div>
              <PlyrVideoPlayer
                v-else-if="canPlayCurrentVideo"
                :key="playerKey"
                :src="playerSource"
                @timeupdate="handleVideoTimeUpdate"
              />
              <div v-else-if="externalVideoUrl" class="external-video-card">
                <div>
                  <h3>外部网课视频</h3>
                  <p>视频会在新标签中打开。看完后请回到本课继续学习。</p>
                </div>
                <el-button type="primary" tag="a" :href="externalVideoUrl" target="_blank" rel="noopener noreferrer">
                  打开学习视频
                </el-button>
              </div>
              <el-result
                v-else-if="playbackStatus === 'FAILED'"
                icon="error"
                title="视频下载失败"
                :sub-title="playback?.errorMessage || '请稍后重试'"
              />
              <el-empty v-else :description="playbackStatusText" />
              <R19StudentLesson v-if="currentR19" class="mt-16" :key="r19Key" :packet="currentR19" @practice="beginPractice" />
              <LessonPageRenderer
                v-else-if="hasCurrentLessonPage"
                class="mt-16"
                :lesson="currentRichLesson"
                :page="currentLessonPage"
                :progress="currentLessonProgress"
                :resolve-url="resolveResourceUrl"
              />
            </div>

            <div v-else-if="currentR19" class="lesson-content">
              <R19StudentLesson :key="r19Key" :packet="currentR19" @practice="beginPractice" />
            </div>
            <div v-else-if="hasCurrentLessonPage" class="lesson-content">
              <LessonPageRenderer
                :lesson="currentRichLesson"
                :page="currentLessonPage"
                :progress="currentLessonProgress"
                :resolve-url="resolveResourceUrl"
              />
            </div>

            <div v-else class="lesson-content">
              <div v-if="currentLesson.resourceUrl" class="resource-link">
                <el-link :href="resolveResourceUrl(currentLesson.resourceUrl)" target="_blank" type="primary">
                  下载资料
                </el-link>
              </div>
              <el-empty v-else description="该课时暂无学习内容" />
            </div>

            <div class="lesson-actions">
              <el-button @click="prevLesson" :disabled="!hasPrev">上一课时</el-button>
              <el-button v-if="hasNext" :type="isLessonCompleted(currentLesson.id) ? 'primary' : 'default'" @click="nextLesson">下一课时</el-button>
              <el-button v-if="!isLessonCompleted(currentLesson.id)" type="primary" :icon="Check" :loading="savingProgress" @click="markComplete">
                {{ lessonOrdinal < allLessons.length ? '完成并进入下一课时' : '标记本课时完成' }}
              </el-button>
            </div>
          </el-card>

          <LessonCommentPanel
            v-if="showCommentPanel"
            :key="`comments-${currentLesson.id}`"
            class="lesson-comment-panel"
            :lesson-id="currentLesson.id"
          />
        </template>

        <el-empty v-else-if="!loading && !loadFailed" :description="location?.lessonId ? '该课时不存在或尚未解锁，请从课程目录重新选择。' : '请选择课时开始学习'">
          <el-button @click="openLearningMap">选择课时</el-button>
        </el-empty>
      </el-col>

      <el-col v-if="currentLesson" v-show="toolsOpen" ref="toolsPane" class="study-tools-col">
        <div v-show="activeToolTab === 'notes'" id="panel-notes" role="tabpanel" aria-labelledby="tool-notes">
          <MarkdownNotePanel
            :course-id="courseId"
            :key="`note-${userStore.userId}-${classId}-${currentLesson.id}`"
            :lesson-id="currentLesson.id"
            :lesson-title="currentLesson.title"
            :current-video-time="currentVideoTime"
            :has-video="canPlayCurrentVideo"
            :video-summary-md="playback?.summaryMd || ''"
            @update:content="noteContent = $event"
          />
        </div>
        <div v-show="activeToolTab === 'chat'" id="panel-chat" role="tabpanel" aria-labelledby="tool-chat">
          <LessonQuickChat
            ref="quickChat"
            :expanded="chatExpanded"
            @toggle="toggleChat"
            :key="`chat-${userStore.userId}-${classId}-${currentLesson.id}-${r19Key}`"
            :course-id="courseId"
            :lesson-id="currentLesson.id"
            :lesson-title="currentLesson.title"
            :note-content="noteContent"
            :video-summary-md="playback?.summaryMd || ''"
            :current-video-time="currentVideoTime"
          />
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, computed, watch, onBeforeUnmount, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, Expand, MapLocation, Share, Reading, EditPen, ChatDotRound } from '@element-plus/icons-vue'
import { useUserStore } from '@/store/user'
import LessonCommentPanel from '@/components/comments/LessonCommentPanel.vue'
import LessonQuickChat from '@/components/ai/LessonQuickChat.vue'
import MarkdownNotePanel from '@/components/notes/MarkdownNotePanel.vue'
import PlyrVideoPlayer from '@/components/player/PlyrVideoPlayer.vue'
import LessonOutline from '@/components/learning/LessonOutline.vue'
import { lessonPage } from '@/components/learning/lessonPage'
import LessonPageRenderer from '@/components/learning/LessonPageRenderer.vue'
import R19StudentLesson from '@/components/learning/r19/R19StudentLesson.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import { getLessonPlayback } from '@/api/videoResource'
import { getCourseById } from '@/utils/course'
import { currentUserId, formatLocalDateTime, getRecords, requireSuccess } from '@/utils/apiHelpers'
import { resolveResourceUrl } from '@/utils/backendUrl'
import request from '@/utils/request'
import { assistantPageContext } from '@/composables/useAssistant'
import { lessonChatExpanded as chatExpanded } from '@/utils/agentAssistant'
import StudentClassSwitch from './StudentClassSwitch.vue'
import { learningLocation, learningTarget, rememberLesson, requireClassExperience, selectPathNode } from './studentLearningContext'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const location = computed(() => learningLocation(route))
const courseId = computed(() => location.value?.courseId)
const classId = computed(() => location.value?.classId)
const experienceReady = ref(false)
const loading = ref(false)
const loadFailed = ref(false)
let pageRun = 0
const playbackLoading = ref(false)
const narrow = window.matchMedia('(max-width: 1039px)')
const defaultCollapsed = () => narrow.matches || localStorage.getItem('courseLessonSidebarCollapsed') === 'true'
const isLessonSidebarCollapsed = ref(defaultCollapsed())
function sizeChanged() { isLessonSidebarCollapsed.value = defaultCollapsed() }
narrow.addEventListener('change', sizeChanged)

const course = ref({})
const chapters = ref([])
const activeChapters = ref(null)
const currentLesson = ref(null)
watch(() => [courseId.value, experienceReady.value, currentLesson.value?.id, currentLesson.value?.title, course.value?.title], () => {
  assistantPageContext.courseId = experienceReady.value ? courseId.value : null
  assistantPageContext.lessonId = currentLesson.value?.id || null
  assistantPageContext.courseTitle = course.value?.title || ''
  assistantPageContext.lessonTitle = currentLesson.value?.title || ''
}, { immediate: true })
onBeforeUnmount(() => {
  narrow.removeEventListener('change', sizeChanged)
  chatExpanded.value = false
  pageRun++
  playbackRequestSeq++
  Object.assign(assistantPageContext, { courseId: null, lessonId: null, courseTitle: '', lessonTitle: '' })
})
const playback = ref(null)
const currentVideoTime = ref(0)
const noteContent = ref('')
const completedLessons = ref(new Set())
const progressByLessonId = ref(new Map())
const playerRenderVersion = ref(0)
const tools = [
  { id: 'read', name: '阅读', icon: Reading },
  { id: 'notes', name: '笔记', icon: EditPen },
  { id: 'chat', name: '问答', icon: ChatDotRound },
]
const activeToolTab = ref('read')
const toolsOpen = computed(() => activeToolTab.value !== 'read')
const toolsPane = ref(null)
const savingProgress = ref(false)
const quickChat = ref(null)
let originalScroll = 0
let readingScroll = 0

async function openTool(tab) {
  const main = document.getElementById('main-content')
  if (!toolsOpen.value) readingScroll = main?.scrollTop || 0
  const restore = toolsOpen.value && tab === 'read'
  if (tab !== 'chat') chatExpanded.value = false
  activeToolTab.value = tab
  await nextTick()
  if (!main) return
  if (restore && narrow.matches) main.scrollTop = readingScroll
  else if (toolsOpen.value && narrow.matches) toolsPane.value?.$el?.scrollIntoView({ block: 'start' })
}

function stepTool(index) {
  const tab = tools[(index + tools.length) % tools.length]
  openTool(tab.id)
  document.getElementById('tool-' + tab.id)?.focus({ preventScroll: true })
}

async function toggleChat() {
  const main = document.getElementById('main-content')
  if (!chatExpanded.value) originalScroll = main?.scrollTop || 0
  chatExpanded.value = !chatExpanded.value
  await nextTick()
  if (!main) return
  if (!chatExpanded.value) main.scrollTop = originalScroll
  else if (window.matchMedia('(max-width: 1039px)').matches) main.scrollTop = 0
}

async function beginPractice(details) {
  const chat = quickChat.value
  if (details.reset) return chat?.cancelPractice(details.activityId)
  await openTool('chat')
  if (chat === quickChat.value) chat?.openPractice(details)
}
const experience = ref({ overview: {}, textbook: [], experiments: [], challenges: [], codeLabs: [] })
let playbackRequestSeq = 0

const allLessons = computed(() => {
  return chapters.value.flatMap(ch => ch.lessons || [])
})

const richLessonsById = computed(() => {
  const map = new Map()
  for (const chapter of experience.value.textbook || []) {
    for (const lesson of chapter.lessons || []) {
      map.set(Number(lesson.id), lesson)
    }
  }
  return map
})

const currentRichLesson = computed(() => {
  if (!currentLesson.value) return null
  return richLessonsById.value.get(Number(currentLesson.value.id)) || currentLesson.value
})
const currentR19 = computed(() => currentRichLesson.value?.r19 || null)
const activityCount = computed(() => currentR19.value?.content?.lesson?.blocks?.filter(block => block.type === 'activity').length || 0)
const lessonOrdinal = computed(() => allLessons.value.findIndex(lesson => lesson.id === currentLesson.value?.id) + 1)
const r19Key = computed(() => [courseId.value, classId.value, currentR19.value?.lessonReleaseId].join(':'))
watch([r19Key, () => currentLesson.value?.id, () => userStore.userId], () => {
  chatExpanded.value = false
  activeToolTab.value = 'read'
  if (narrow.matches && currentLesson.value) isLessonSidebarCollapsed.value = true
})

const currentLessonPage = computed(() => lessonPage(currentRichLesson.value, currentLesson.value))

const hasCurrentLessonPage = computed(() => Boolean(currentLessonPage.value?.blocks?.length))
const currentLessonProgress = computed(() => Number(currentRichLesson.value?.progress ?? currentLesson.value?.progress ?? 0))

const pathNodeByLessonId = computed(() => {
  const map = new Map()
  for (const node of experience.value.path || []) {
    map.set(Number(node.id), node)
  }
  return map
})

const toggleLessonSidebar = () => {
  const show = toolsOpen.value || isLessonSidebarCollapsed.value
  if (toolsOpen.value) openTool('read')
  isLessonSidebarCollapsed.value = !show
  if (!narrow.matches) localStorage.setItem('courseLessonSidebarCollapsed', String(!show))
  if (show && narrow.matches) nextTick(() => document.querySelector('.lesson-sidebar-col')?.scrollIntoView({ block: 'start' }))
}

const hasPrev = computed(() => {
  if (!currentLesson.value) return false
  const idx = allLessons.value.findIndex(l => l.id === currentLesson.value.id)
  return allLessons.value.slice(0, idx).some(lesson => !isLessonLocked(lesson.id))
})

const hasNext = computed(() => {
  if (!currentLesson.value) return false
  const idx = allLessons.value.findIndex(l => l.id === currentLesson.value.id)
  return allLessons.value.slice(idx + 1).some(lesson => !isLessonLocked(lesson.id))
})

const isCurrentVideoLesson = computed(() => isVideoLesson(currentLesson.value))

const fallbackVideoUrl = computed(() => {
  if (!currentLesson.value) return ''
  const type = currentLesson.value.resourceType
  if (type === 'video_file' || type === 'video_url') {
    return currentLesson.value.videoUrl || currentLesson.value.resourceUrl || ''
  }
  if (type === 'video_link') {
    return currentLesson.value.resourceUrl || currentLesson.value.videoUrl || ''
  }
  return ''
})

const playerSource = computed(() => {
  const url = playback.value?.playUrl || fallbackVideoUrl.value
  return resolveResourceUrl(url)
})

const externalVideoUrl = computed(() => {
  if (!isCurrentVideoLesson.value) return ''
  const url = playbackStatus.value === 'READY' ? playerSource.value : resolveResourceUrl(fallbackVideoUrl.value)
  return url && !isDirectMediaUrl(url) ? url : ''
})

const playerKey = computed(() => `${currentLesson.value?.id || 'none'}:${playerRenderVersion.value}:${playerSource.value}`)

const playbackStatus = computed(() => {
  if (playback.value?.status) return playback.value.status
  return playerSource.value ? 'READY' : 'PENDING'
})

const canPlayCurrentVideo = computed(() => {
  return playbackStatus.value === 'READY' && Boolean(playerSource.value) && isDirectMediaUrl(playerSource.value)
})

const showCommentPanel = computed(() => {
  return Boolean(currentLesson.value) && canPlayCurrentVideo.value
})

const playbackStatusText = computed(() => {
  const labels = {
    PENDING: '视频待下载',
    DOWNLOADING: '视频下载中',
    READY: '暂无可播放地址',
    FAILED: '视频下载失败'
  }
  return labels[playbackStatus.value] || '暂无可播放地址'
})

// Lesson locks and completion come from these reads, so a failed one is reported, never assumed.
const markLoadFailed = (run) => {
  if (run === pageRun) loadFailed.value = true
}

const loadCourse = async (run) => {
  try {
    const res = requireSuccess(await getCourseById(courseId.value))
    if (run !== pageRun) return
    if (Number(res.data?.id) !== courseId.value) throw new Error('课程信息已变更')
    course.value = res.data
  } catch {
    markLoadFailed(run)
  }
}

const loadChapters = async (run) => {
  try {
    if (experience.value.courseReleaseId) {
      chapters.value = experience.value.textbook
      const lesson = findInitialLesson()
      if (lesson) {
        activeChapters.value = chapters.value.find(chapter => chapter.lessons?.some(item => item.id === lesson.id))?.id
        await selectLesson(lesson)
      }
      return
    }
    const res = requireSuccess(await request.get(`/courses/${courseId.value}/chapters`, { params: { classId: classId.value } }))
    if (run !== pageRun) return
    chapters.value = res.data
    for (const chapter of chapters.value) {
      try {
        const lessonsRes = requireSuccess(await request.get(`/chapters/${chapter.id}/lessons`, { params: { classId: classId.value } }))
        chapter.lessons = lessonsRes.data
      } catch {
        chapter.lessons = []
        markLoadFailed(run)
      }
      if (run !== pageRun) return
    }

    const defaultLesson = findInitialLesson()
    if (defaultLesson) {
      const chapter = chapters.value.find(ch => (ch.lessons || []).some(lesson => lesson.id === defaultLesson.id))
      activeChapters.value = chapter?.id || chapters.value[0].id
      await selectLesson(defaultLesson)
    }
  } catch {
    markLoadFailed(run)
  }
}

const loadProgress = async (run) => {
  if (!Number.isFinite(classId.value) || classId.value <= 0) {
    completedLessons.value = new Set()
    progressByLessonId.value = new Map()
    return
  }

  try {
    const res = requireSuccess(await request.get('/learning-progress', {
      params: {
        studentId: currentUserId(userStore),
        classId: classId.value,
        pageSize: 200
      }
    }))
    if (run !== pageRun) return
    const records = getRecords(res.data).filter(row =>
      (row.classId == null || Number(row.classId) === classId.value)
      && (row.studentId == null || Number(row.studentId) === currentUserId(userStore)))
    progressByLessonId.value = new Map(records.map(p => [Number(p.lessonId), p]))
    completedLessons.value = new Set(
      records
        .filter(p => Number(p.progress) >= 100)
        .map(p => Number(p.lessonId))
    )
  } catch {
    markLoadFailed(run)
  }
}

const loadExperience = async (run) => {
  try {
    const target = location.value
    const res = await request.get(`/courses/${target.courseId}/experience`, { params: { classId: target.classId } })
    if (run !== pageRun) return
    const data = requireClassExperience(res, target)
    experience.value = {
      overview: {},
      textbook: [],
      experiments: [],
      challenges: [],
      codeLabs: data.codeLabs?.length ? data.codeLabs : (data.codeLab ? [data.codeLab] : []),
      ...data
    }
    experienceReady.value = true
  } catch {
    if (run !== pageRun) return
    experienceReady.value = false
    currentLesson.value = null
    chapters.value = []
    course.value = {}
    markLoadFailed(run)
  }
}

const isLessonCompleted = (lessonId) => {
  return completedLessons.value.has(Number(lessonId))
}

const isLessonLocked = (lessonId) => {
  const node = pathNodeByLessonId.value.get(Number(lessonId))
  return node ? !node.unlocked : pathNodeByLessonId.value.size > 0
}

const selectLesson = async (lesson, options = { syncRoute: true }) => {
  if (!experienceReady.value || !lesson) return
  if (isLessonLocked(lesson.id)) {
    ElMessage.info('请先完成目录中的前置课时')
    return
  }
  const previousLessonId = currentLesson.value?.id
  currentLesson.value = lesson
  if (userStore.isStudent && !loadFailed.value) {
    rememberLesson(userStore.userId, { ...location.value, lessonId: lesson.id }, experience.value)
  }
  if (Number(previousLessonId) !== Number(lesson.id)) {
    playerRenderVersion.value += 1
    if (options.syncRoute) document.getElementById('main-content')?.scrollTo({ top: 0 })
  }
  currentVideoTime.value = 0
  noteContent.value = ''
  if (options.syncRoute) {
    syncLessonQuery(lesson.id)
  }
  await loadPlayback(lesson)
}

const syncLessonQuery = (lessonId) => {
  const nextLessonId = String(lessonId)
  if (String(route.query.lessonId || '') === nextLessonId) return
  router.replace({
    name: 'CourseLearn',
    params: { courseId: route.params.courseId },
    query: {
      ...route.query,
      lessonId: nextLessonId
    }
  })
}

const loadPlayback = async (lesson) => {
  const requestId = ++playbackRequestSeq
  playback.value = null
  if (!isVideoLesson(lesson)) {
    playbackLoading.value = false
    return
  }

  playbackLoading.value = true
  try {
    const res = await getLessonPlayback(lesson.id, classId.value)
    if (requestId !== playbackRequestSeq) return
    if (res.code !== '200' || !res.data) return
    // Class releases may reuse a lesson ID while retaining an earlier video snapshot.
    if (res.data.lessonId != null && Number(res.data.lessonId) !== Number(lesson.id)) return
    if (lesson.videoResourceId != null && String(res.data.videoResourceId) !== String(lesson.videoResourceId)) return
    playback.value = res.data
  } catch {
    if (requestId !== playbackRequestSeq) return
    playback.value = null
  } finally {
    if (requestId === playbackRequestSeq) {
      playbackLoading.value = false
    }
  }
}

const markComplete = async () => {
  if (!currentLesson.value || savingProgress.value) return

  if (!Number.isFinite(classId.value) || classId.value <= 0) {
    ElMessage.error('缺少教学班信息，请从“我的课程”进入课程学习')
    return
  }

  const run = pageRun
  const lessonId = Number(currentLesson.value.id)
  const existingProgress = progressByLessonId.value.get(lessonId)
  const duration = Number(playback.value?.duration || currentLesson.value.duration || 0)
  const data = {
    studentId: currentUserId(userStore),
    classId: classId.value,
    lessonId,
    progress: 100,
    learnedSeconds: duration,
    lastPosition: Math.max(duration, currentVideoTime.value),
    lastLearnTime: formatLocalDateTime(new Date())
  }

  savingProgress.value = true
  try {
    const res = existingProgress?.id
      ? await request.put(`/learning-progress/${existingProgress.id}`, data)
      : await request.post('/learning-progress', data)
    if (run !== pageRun) return
    if (res.code === '200') {
      const nextProgress = new Map(progressByLessonId.value)
      nextProgress.set(lessonId, { ...existingProgress, ...data, id: existingProgress?.id })
      progressByLessonId.value = nextProgress
      completedLessons.value = new Set([...completedLessons.value, lessonId])
      ElMessage.success('已标记完成')
      await loadExperience(run)
      if (run !== pageRun || !experienceReady.value) return
      await loadProgress(run)
      if (run === pageRun && Number(currentLesson.value?.id) === lessonId) nextLesson()
    }
  } catch {} finally { savingProgress.value = false }
}

const prevLesson = () => {
  const idx = allLessons.value.findIndex(l => l.id === currentLesson.value.id)
  const target = [...allLessons.value.slice(0, idx)].reverse().find(lesson => !isLessonLocked(lesson.id))
  if (target) {
    selectLesson(target)
  }
}

const nextLesson = () => {
  const idx = allLessons.value.findIndex(l => l.id === currentLesson.value.id)
  const target = allLessons.value.slice(idx + 1).find(lesson => !isLessonLocked(lesson.id))
  if (target) {
    selectLesson(target)
  }
}

const handleVideoTimeUpdate = (seconds) => {
  currentVideoTime.value = seconds
}

const loadPage = async () => {
  const run = ++pageRun
  playbackRequestSeq++
  loading.value = false
  experienceReady.value = false
  loadFailed.value = false
  course.value = {}
  chapters.value = []
  activeChapters.value = null
  currentLesson.value = null
  playback.value = null
  currentVideoTime.value = 0
  noteContent.value = ''
  playerRenderVersion.value = 0
  completedLessons.value = new Set()
  progressByLessonId.value = new Map()
  activeToolTab.value = 'read'
  experience.value = { overview: {}, textbook: [], experiments: [], challenges: [], codeLabs: [] }
  // The instance also sees navigation away from this route; that must load nothing.
  if (!userStore.isStudent || route.name !== 'CourseLearn' || !classId.value) return
  loading.value = true
  try {
    await loadExperience(run)
    if (run !== pageRun || !experienceReady.value) return
    await Promise.all([loadCourse(run), loadProgress(run)])
    if (run === pageRun && course.value.id) await loadChapters(run)
  } finally {
    if (run === pageRun) loading.value = false
  }
}

const openLearningMap = () => {
  if (!experienceReady.value || !classId.value) return
  router.push(learningTarget('LearningMap', { ...location.value, lessonId: currentLesson.value?.id }))
}

const findInitialLesson = () => {
  const path = experience.value.path || []
  const targetId = location.value?.lessonId || selectPathNode(path)?.id
  return allLessons.value.find(lesson => (!targetId || Number(lesson.id) === Number(targetId)) && !isLessonLocked(lesson.id))
}

const isVideoLesson = (lesson) => {
  return ['video_url', 'video_file', 'video_link'].includes(lesson?.resourceType)
}

const isDirectMediaUrl = (url) => {
  if (!url) return false
  const clean = String(url).split('?')[0].toLowerCase()
  return /(\.mp4|\.webm|\.mov|\.m3u8)$/.test(clean) || clean.startsWith('blob:') || clean.startsWith('data:video/')
}

watch(
  [courseId, classId, () => userStore.userId, () => userStore.roleCode],
  loadPage,
  { immediate: true }
)

watch(
  () => location.value?.lessonId,
  async lessonId => {
    if (route.name !== 'CourseLearn' || !chapters.value.length || !experienceReady.value) return
    if (Number(currentLesson.value?.id) === lessonId) return
    const matched = findInitialLesson()
    if (matched) await selectLesson(matched)
    else currentLesson.value = null
  }
)
</script>

<style scoped>
.course-learn {
  position: relative;
  --toolbar-space: 58px;
  max-width: 1270px;
  margin-inline: auto;
}

.reader-toolbar {
  position: sticky;
  top: calc(-1 * var(--space-6));
  z-index: 8;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-inline: 14px 6px;
  margin-bottom: 12px;
  background: var(--surface-base);
  border-bottom: 1px solid var(--line-default);
  gap: 12px;
}
.student-class-switch { flex: 1; min-width: 0; }
.reader-controls { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.reader-tabs { display: flex; align-items: stretch; gap: 6px; }
.reader-tabs button {
  display: inline-flex;
  gap: 6px;
  align-items: center;
  min-height: 44px;
  padding-inline: clamp(8px, 1vw, 16px);
  color: var(--text-body);
  font: inherit;
  font-size: var(--text-sm);
  border: 0;
  background: none;
  cursor: pointer;
}
.reader-tabs button:hover, .reader-tabs button[aria-selected=true] { color: var(--accent); }
.reader-tabs button[aria-selected=true] { box-shadow: inset 0 -2px var(--accent); font-weight: 600; }
.reader-tabs button:focus-visible { outline: 2px solid var(--accent); outline-offset: -3px; }

.learn-load-error {
  margin-bottom: var(--space-4);
}

.study-layout {
  display: grid;
  grid-template-columns: clamp(228px, 20vw, 276px) minmax(0, 1fr);
  gap: 20px;
  margin: 0 !important;
  align-items: flex-start;
}

.study-layout > .el-col {
  min-width: 0;
  width: 100%;
  max-width: 100%;
  padding: 0 !important;
}

.sidebar-collapsed .study-layout {
  grid-template-columns: minmax(0, 1fr);
}
.tools-open .study-layout { grid-template-columns: minmax(0, 1fr) minmax(395px, 38%); }

.lesson-sidebar-col,
.study-tools-col {
  position: sticky;
  /* The workspace scrolls below its own fixed header. */
  top: var(--toolbar-space);
  scroll-margin-top: var(--toolbar-space);
  max-height: calc(100dvh - var(--topbar-height) - var(--toolbar-space) - var(--space-8));
  overflow-y: auto;
  scrollbar-width: thin;
}

.lesson-main-col,
.study-tools-col {
  display: flex;
  flex-direction: column;
}

.lesson-main-card,
.lesson-comment-panel {
  width: 100%;
}

.lesson-comment-panel {
  margin-top: 16px;
}

.study-tools-col :deep(.note-card),
.study-tools-col :deep(.quick-chat-card) {
  margin: 0;
  --el-card-padding: 16px;
}

.lesson-main-card { border:0; border-radius:0; --el-card-padding: clamp(16px, 3vw, 40px); }
.lesson-main-card :deep(> .el-card__header) { padding-block: 24px 14px; border-bottom: none; }
.lesson-main-card :deep(> .el-card__body) { padding-block-start: 8px; }
.lesson-main-card :deep(> .el-card__header), .lesson-main-card :deep(> .el-card__body) {
  max-width: calc(800px + 2 * var(--el-card-padding));
  margin-inline: auto;
  width: 100%;
}

.lesson-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  color: var(--text-strong);
  font-weight: 600;
}

.lesson-context { width: 100%; display: flex; gap: 12px; flex-wrap: wrap; color: var(--text-subtle); font-weight: 400; font-size: var(--text-sm); }
.lesson-context span + span { border-inline-start: 1px solid var(--line-default); padding-inline-start: 12px; }
.lesson-context .finished { color: var(--positive); }
.lesson-header h1 {
  min-width: 0;
  margin: 0;
  font-size: clamp(1.2rem, 1.6vw, 1.6rem);
  line-height: 1.4;
  overflow-wrap: anywhere;
}

.lesson-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.lesson-header-actions :deep(.el-button + .el-button) { margin-left: 0; }
.lesson-header-actions :deep(.el-button) { min-height: 30px; }
.lesson-content {
  min-height: 400px;
}

.mt-16 {
  margin-top: 16px;
}

.media-state {
  min-height: 320px;
}

.external-video-card {
  padding: var(--space-4);
  border-radius: var(--radius-lg);
  border: 1px solid var(--line-accent);
  background: var(--surface-accent);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
}

.external-video-card h3 {
  margin: 0 0 8px;
}

.external-video-card p {
  margin: 0;
  color: var(--text-body);
  line-height: 1.8;
}

.lesson-content :deep(.plyr) {
  border-radius: var(--radius-md);
  overflow: hidden;
}

.resource-link {
  padding: 50px;
  text-align: center;
}

.lesson-actions {
  margin-top: 24px;
  padding-top: 20px;
  border-top: 1px solid var(--line-subtle);
  display: flex;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.lesson-actions :deep(.el-button) { margin: 0; }
.lesson-actions :deep(.el-button:first-child) { margin-right: auto; }

/* The tools and lesson stay mounted so a resize does not restart a lab, video or conversation. */
.course-learn.chat-expanded .study-layout {
  grid-template-columns: minmax(0, 1fr) minmax(406px, 44%);
}
@media (max-width: 1039px) {
  .reader-toolbar { display: contents; }
  .student-class-switch { margin-bottom: 10px; }
  .reader-controls {
    position: sticky;
    top: calc(-1 * var(--space-5));
    z-index: 8;
    background: var(--surface-base);
    border-bottom: 1px solid var(--line-default);
    margin-bottom: 12px;
  }
  .course-learn .study-layout, .course-learn.chat-expanded .study-layout { grid-template-columns: minmax(0, 1fr); }
  .lesson-sidebar-col { position: static; max-height: 46dvh; }
  .study-tools-col { grid-row: 1; max-height: none; position: static; }
  .chat-expanded .lesson-main-col { display: none; }
  .external-video-card { flex-direction: column; align-items: flex-start; }
}
@media (max-width: 760px) {
  .reader-controls { top: calc(-1 * var(--space-4)); }
}
@media (max-width: 540px) {
  .reader-controls :deep(.el-button), .lesson-header-actions :deep(.el-button), .lesson-actions :deep(.el-button) {min-height:44px}
  .reader-tabs { gap: 0; }
  .reader-tabs button { gap: 4px; }
  .lesson-actions :deep(.el-button--primary) { flex: 1 1 100%; }
}
@media (max-width: 360px) {
  .reader-tabs .el-icon { display: none; }
}
</style>
