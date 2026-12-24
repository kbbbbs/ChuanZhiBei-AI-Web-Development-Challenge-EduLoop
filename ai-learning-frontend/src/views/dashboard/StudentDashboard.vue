<template>
  <div class="role-dashboard student-dashboard" v-loading="loading">
    <header class="overview-title">
      <h1>AI 学习工作台</h1>
      <nav class="hero-actions" aria-label="学习操作">
        <router-link to="/learning-routes"><el-icon><Reading /></el-icon>课时进度</router-link>
        <button type="button" :disabled="loading" @click="loadDashboard"><el-icon><Refresh /></el-icon>刷新数据</button>
      </nav>
    </header>

    <section v-if="recent" class="resume-strip" aria-label="最近学习">
      <div v-if="recent.status === 'ready'" class="resume-title">
        <span>最近学习 · {{ recent.courseTitle || '课程 ' + recent.courseId }} · {{ recent.className || '教学班 ' + recent.classId }}</span>
        <h2>{{ recent.title }}</h2>
        <div class="lesson-progress">
          <progress :value="recent.completed" :max="recent.total" aria-label="课程完成进度" />
          <span>已完成 {{ recent.completed }} / {{ recent.total }} 课时</span>
        </div>
      </div>
      <p v-else-if="recent.status === 'updated'">课程内容已更新或课时已锁定，请在本班目录重新选择。</p>
      <p v-else-if="recent.status === 'unavailable'">上次学习的班级或课程已不可访问，请重新选择。</p>
      <p v-else>暂时无法核对学习进度，请刷新重试。</p>
      <div class="resume-actions">
        <el-button v-if="recent.status === 'ready'" type="primary" @click="learnCourse(recent)">
          {{ recent.completed === recent.total && recent.fromProgress ? '复习本课' :
             recent.completed === 0 && recent.fromProgress && recent.newCourse ? '开始学习' : '继续本课' }}
        </el-button>
        <el-button v-if="recent.classId" @click="go(learningTarget('LearningMap', {
          ...recent, lessonId: recent.status === 'ready' ? recent.lessonId : null
        }))">{{ recent.status === 'ready' ? '选择课时' : '重新定位' }}</el-button>
        <el-button v-else-if="recent.status === 'failed'" @click="loadDashboard">刷新重试</el-button>
        <el-button v-else @click="go('/my-classes')">重新选课</el-button>
      </div>
    </section>

    <div class="study-columns">
      <div>
        <section aria-label="学习待办">
          <header>
            <h2>学习待办</h2>
            <nav>
              <router-link to="/my-homeworks">我的作业</router-link>
              <router-link to="/my-exams">我的考试</router-link>
            </nav>
          </header>
          <p v-if="!loading && pendingHomework === null" role="alert">作业数据暂时不可用</p>
          <p v-if="!loading && upcomingExams === null" role="alert">考试数据暂时不可用</p>
          <p v-if="pendingHomework?.length===0 && upcomingExams?.length===0" class="quiet">暂无待完成的作业或考试</p>
          <article v-for="item of tasks" :key="item.kind+'-'+item.id" class="study-row">
            <div>
              <h3>{{ item.title }}</h3>
              <p>{{ item.kind==='HOMEWORK' ? '作业' : '考试' }} · {{ taskTime(item) }}</p>
            </div>
            <button type="button" @click="go(assessmentTarget(item))">查看安排</button>
          </article>
          <p v-if="taskCount > tasks.length" class="quiet">另有 {{ taskCount - tasks.length }} 项，请在作业或考试列表查看。</p>
        </section>

        <section class="study-courses" aria-label="我的课程">
          <header>
            <h2>我的课程</h2>
            <router-link to="/my-classes">全部课程 <el-icon><ArrowRight /></el-icon></router-link>
          </header>
          <div v-if="classPreview?.length">
            <article v-for="item in classPreview" :key="item.classId" class="study-row">
              <CourseArtwork :course-id="item.courseId" />
              <div>
                <h3>{{ item.courseName }}</h3>
                <p>{{ item.className }} · {{ item.semester || '当前学期' }}</p>
              </div>
              <button type="button" :disabled="!canOpenCourse(item)" @click="learnCourse(item)">进入学习</button>
            </article>
          </div>
          <p v-else-if="!loading && classPreview === null" role="alert">班级数据暂时不可用，请稍后刷新。</p>
          <p v-else-if="!loading" class="quiet">暂无开放的教学班</p>
        </section>
      </div>
      <aside>
        <section class="stat-grid" aria-label="学习概览">
          <header><h2>学习概览</h2><router-link to="/my-grades">查看成绩</router-link></header>
          <p v-if="completedExamCount" class="score">
            <strong v-if="averagePercentText!=='—'">{{ averagePercentText }}</strong>
            <span v-if="averagePercentText!=='—'">已评分考试平均得分率</span>
            <span>已提交 {{ countText(completedExamCount) }} 场考试<span v-if="gradingCount">，{{ countText(gradingCount) }} 场待批改</span></span>
          </p>
          <p v-else-if="!loading" class="quiet">{{ completedExamCount===null ? '考试成绩暂时不可用' : '还没有提交过考试' }}</p>
          <p v-if="classTotal" class="quiet">已加入 {{ countText(classTotal) }} 个教学班</p>
        </section>
        <nav aria-label="学习工具">
          <router-link to="/knowledge-base"><el-icon><ChatDotRound /></el-icon>智能学伴</router-link>
          <router-link to="/recommendation"><el-icon><Star /></el-icon>智能推荐</router-link>
          <router-link to="/paper-search"><el-icon><Search /></el-icon>论文检索</router-link>
        </nav>
        <section aria-label="勤工俭学">
          <header><h2>勤工俭学</h2></header>
          <nav>
            <router-link to="/work-study-jobs">岗位大厅</router-link>
            <router-link to="/my-work-study">我的申请</router-link>
          </nav>
          <p v-if="availableJobTotal || applicationTotal || pendingApplicationTotal" class="quiet">
            {{ availableJobTotal ? '招聘中 '+countText(availableJobTotal)+' 个岗位' : '' }}
            {{ applicationTotal ? '已申请 '+countText(applicationTotal)+' 个' : '' }}
            {{ pendingApplicationTotal ? '待审核 '+countText(pendingApplicationTotal)+' 个' : '' }}
          </p>
          <p v-if="!loading && [availableJobTotal, applicationTotal, pendingApplicationTotal].includes(null)" class="quiet">部分岗位信息暂时不可用</p>
        </section>
      </aside>
    </div>
  </div>
</template>

<script setup>
import CourseArtwork from '@/components/ui/CourseArtwork.vue'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight, ChatDotRound, Reading, Refresh, Search, Star } from '@element-plus/icons-vue'
import request from '@/utils/request'
import { getRecords } from '@/utils/apiHelpers'
import { activeClassIds, assessmentTarget, studentAssessments } from '../student/studentAssessments'
import { formatPercent, meanPercent, scorePercent, submissionFullScore } from '@/utils/scoreMetrics'
import { useUserStore } from '@/store/user'
import { checkRecent, learningTarget, readRecent, readStudentClasses } from '../student/studentLearningContext'
import { countText, exactTotal, formatDateTime, safeResponse } from './dashboardUtils'

const router = useRouter()
const userStore = useUserStore()
const loading = ref(false)

const classPreview = ref(null)
const classNames = ref(new Map())
const classTotal = ref(null)
const recent = ref(null)
const ownerId = userStore.userId
let mounted = true
onBeforeUnmount(() => { mounted = false })
const isCurrent = () => mounted && userStore.isStudent && userStore.userId === ownerId
const homework = ref(null)
const exams = ref(null)
const now = ref(Date.now())
let clock
onMounted(() => { clock = window.setInterval(() => { now.value = Date.now() }, 1000) })
onBeforeUnmount(() => { window.clearInterval(clock) })
const pendingHomework = computed(() => homework.value?.filter(row => row.deadline > now.value) ?? null)
const upcomingExams = computed(() => exams.value?.filter(row => row.deadline > now.value) ?? null)

function taskTime(item) {
  const label = classNames.value.get(item.classId) || '教学班 ' + item.classId
  if (item.openAt > now.value) return label + ' · ' + formatDateTime(item.startTime) + ' 开放'
  return label + (item.inProgress ? ' · 作答中 · ' : ' · ') + formatDateTime(item.deadline) + ' 截止'
}
const completedExams = ref(null)
const availableJobTotal = ref(null)
const applicationTotal = ref(null)
const pendingApplicationTotal = ref(null)

const completedExamCount = computed(() => completedExams.value === null ? null : completedExams.value.length)
const gradingCount = computed(() => completedExams.value === null
  ? null
  : completedExams.value.filter(item => item.status === 1 || item.status === 3).length)
// Exams can have different full scores, so only their share of the real full score is averaged.
const averagePercentText = computed(() => {
  if (completedExams.value === null) return '—'
  const percents = completedExams.value
    .filter(item => item.status === 2 && !item.cheated)
    .map(item => scorePercent(item.totalScore, submissionFullScore(item)))
    .filter(percent => percent !== null)
  return formatPercent(meanPercent(percents))
})

const tasks = computed(() => [...(pendingHomework.value || []), ...(upcomingExams.value || [])]
  .sort((a,b) => a.deadline - b.deadline).slice(0,6))
const taskCount = computed(() => (pendingHomework.value?.length || 0) + (upcomingExams.value?.length || 0))

function go(path) {
  router.push(path)
}

function canOpenCourse(item) {
  return Number(item?.courseId) > 0 && Number(item?.classId) > 0
}

function learnCourse(item) {
  if (!canOpenCourse(item)) {
    ElMessage.warning('课程信息不完整，暂不能进入学习')
    return
  }
  router.push(learningTarget('CourseLearn', item))
}

async function loadCoursePreview() {
  recent.value = null
  classNames.value = new Map()
  try {
    const get = (path, options) => request.get(path, { ...options, silentError: true })
    const classes = await readStudentClasses(get, isCurrent)
    if (!isCurrent()) return
    classNames.value = new Map(classes.map(row => [row.id, row.className]))
    const preview = classes.slice(0, 4)
    const names = new Map()
    const courses = [...new Set(preview.map(item => item.courseId))]
    const [resume] = await Promise.all([
      checkRecent(get, classes, readRecent(ownerId)),
      ...courses.map(async id => {
        const result = await get('/courses/' + id).catch(() => null)
        if (result?.code === '200' && Number(result.data?.id) === id) names.set(id, result.data.title)
      }),
    ])
    if (!isCurrent()) return
    recent.value = resume
    classPreview.value = preview.map(item => ({
      ...item, classId: item.id, courseName: names.get(item.courseId) || '课程 ' + item.courseId,
    }))
  } catch {
    if (isCurrent()) classPreview.value = null
  }
}

async function loadMemberships() {
  const response = await safeResponse(`/class-students/student/${userStore.userId}`)
  if (!response) {
    classTotal.value = null
    return null
  }
  const classes = activeClassIds(getRecords(response.data))
  classTotal.value = classes.size
  return [...classes]
}

async function loadAssessments(classIds, type) {
  const target = type === 'homework' ? homework : exams
  const completedTarget = type === 'exam' ? completedExams : null
  if (!Array.isArray(classIds)) {
    target.value = null
    if (completedTarget) completedTarget.value = null
    return
  }
  if (!classIds.length) {
    target.value = []
    if (completedTarget) completedTarget.value = []
    return
  }

  const assessmentPath = type === 'homework' ? '/api/homeworks' : '/api/exams'
  const submissionPath = type === 'homework' ? '/api/homework-submissions' : '/api/submissions'
  const [assessmentResponse, submissionResponse] = await Promise.all([
    safeResponse(assessmentPath),
    safeResponse(submissionPath, { studentId: userStore.userId }),
  ])
  if (!assessmentResponse || !submissionResponse) {
    target.value = null
    if (completedTarget) completedTarget.value = null
    return
  }

  if (!isCurrent()) return
  const {pending, completed} = studentAssessments(type.toUpperCase(), ownerId, classIds,
    getRecords(assessmentResponse.data), getRecords(submissionResponse.data))
  target.value = pending
  if (completedTarget) completedTarget.value = completed
}

async function loadWorkStudy() {
  const [jobsResponse, applicationsResponse, pendingResponse] = await Promise.all([
    safeResponse('/work-studies', { status: 1, pageNum: 1, pageSize: 1 }),
    safeResponse('/work-studies/my-applications', { studentId: userStore.userId, pageNum: 1, pageSize: 1 }),
    safeResponse('/work-studies/my-applications', { studentId: userStore.userId, auditStatus: 0, pageNum: 1, pageSize: 1 }),
  ])
  availableJobTotal.value = jobsResponse ? exactTotal(jobsResponse.data) : null
  applicationTotal.value = applicationsResponse ? exactTotal(applicationsResponse.data) : null
  pendingApplicationTotal.value = pendingResponse ? exactTotal(pendingResponse.data) : null
}

async function loadDashboard() {
  if (!userStore.userId || loading.value) return
  loading.value = true
  try {
    const workStudyPromise = loadWorkStudy()
    const preview = loadCoursePreview()
    const classIds = await loadMemberships()
    if (!isCurrent()) return
    await Promise.allSettled([
      loadAssessments(classIds, 'homework'),
      loadAssessments(classIds, 'exam'),
      workStudyPromise,
      preview,
    ])
  } finally {
    loading.value = false
  }
}

onMounted(loadDashboard)
</script>

<style scoped src="./overview.css"></style>
<style scoped>
.resume-strip {
  display:flex; align-items:center; flex-wrap:wrap; gap:20px; justify-content:space-between;
  background:var(--surface-sunken); border-radius:7px; padding:clamp(16px,2vw,28px)
}
.resume-strip h2 { font-size:clamp(21px,1.7vw,26px); margin:6px 0 14px }
.resume-title { min-width:0; flex:1 1 300px }
.resume-actions,.lesson-progress { display:flex; align-items:center; gap:10px; flex-wrap:wrap }
.resume-actions .el-button { margin:0; min-height:36px }
.lesson-progress progress { width:min(200px,40%); height:7px; border:0; appearance:none; background:var(--line-default); border-radius:8px; overflow:hidden }
progress::-webkit-progress-bar {background:var(--line-default)}
progress::-webkit-progress-value {background:var(--accent)}
progress::-moz-progress-bar {background:var(--accent)}
.study-columns { display:grid; grid-template-columns:minmax(0,1.9fr) minmax(270px,1fr); gap:clamp(22px,3vw,48px) }
.study-columns header { margin-bottom:10px }
.study-courses { margin-top:30px }
.study-row {
  display:flex; align-items:center; gap:14px; padding:15px 0; min-width:0;
  border-top:1px solid var(--line-subtle);
}
.study-row h3,.study-row p { overflow-wrap:anywhere; margin:0; line-height:1.65 }
.study-row>div { flex:1; min-width:0 }
.study-row button { flex:none }
.study-row :deep(.course-art) { width:62px; height:46px; border-radius:5px; flex:none }
.study-columns aside { border-left:1px solid var(--line-subtle); padding-left:clamp(20px,2.2vw,34px) }
.study-columns aside>*+* { margin-top:20px; padding-top:20px; border-top:1px solid var(--line-subtle) }
.score { display:flex; align-items:baseline; gap:4px 9px; flex-wrap:wrap; margin:0 }
.score strong { font-size:24px; color:var(--text-strong) }
.quiet { margin:6px 0 }
@media(max-width:940px) {
  .study-columns { grid-template-columns:minmax(0,1fr) }
  .study-columns aside { padding:20px 0 0; border-left:none; border-top:1px solid var(--line-subtle) }
}
@media(max-width:600px) {
  .resume-strip { gap:15px }
  .resume-actions .el-button, .study-row button {min-height:44px}
  .study-row { gap:9px }
  .study-row :deep(.course-art) { display:none }
  .study-row p, .resume-title span { font-size:13px }
  .study-courses { margin-top:22px }
}
</style>
