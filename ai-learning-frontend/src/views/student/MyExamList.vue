<template>
  <div class="my-exams workspace-page">
    <PageHeader
      :title="`我的${assessmentLabel}`"
    >
      <template #actions>
        <el-button :loading="loading" @click="loadExams">刷新</el-button>
      </template>
    </PageHeader>

    <ErrorNotice
      v-if="loadFailed"
      :title="`${assessmentLabel}列表未加载`"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadExams"
    />

    <template v-if="hasTarget && !loadFailed && !loading">
      <section v-if="targetSession" class="session-detail" :aria-label="`${assessmentLabel}安排`">
        <div>
          <span class="detail-kicker">{{ className || '教学班 ' + targetSession.classId }} · {{ assessmentLabel }}安排</span>
          <h2>{{ targetSession.title }}</h2>
          <p v-if="targetSession.submitTime || targetSession.assessmentId">
            {{ targetSession.cheated ? '已锁定' : targetSession.status === 2 ? '已提交，已批改' : '已提交，等待教师批改' }}
          </p>
          <template v-else>
            <p v-if="targetSession.description">{{ targetSession.description }}</p>
            <p>{{ dateText(targetSession.openAt) }} 开放 · {{ dateText(targetSession.deadline) }} 截止</p>
            <p v-if="isHomework"><template v-if="hasOwnLimit(targetSession)">开始后限时 {{ targetSession.duration }} 分钟。</template>请在截止时间前提交，保存作答后可继续修改。</p>
            <p v-else-if="targetSession.inProgress">已开始作答，继续答题沿用原计时。</p>
            <p v-else>{{ targetSession.duration ? '限时 ' + targetSession.duration + ' 分钟。' : '' }}点击开始后计时。</p>
          </template>
        </div>
        <el-button v-if="targetSession.assessmentId" @click="handleViewResult(targetSession)">查看结果</el-button>
        <el-button v-else type="primary" :disabled="!canStartExam(targetSession)" @click="handleStartExam(targetSession)">
          {{ actionTitle(targetSession) }}
        </el-button>
      </section>
      <p v-else role="status" class="session-detail">该安排不可用，请核对教学班或刷新列表。</p>
    </template>

    <section v-if="!loadFailed" class="study-list" v-loading="loading" :aria-label="`${assessmentLabel}列表`">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <el-tab-pane :label="pendingLabel" name="upcoming">
          <AppEmpty v-if="!loading && !upcomingExams.length" :description="`暂无${pendingLabel}的${assessmentLabel}`" />
          <article v-for="row in upcomingExams" :key="row.id" class="study-line">
            <div class="study-copy">
              <h2>{{ row.title }}</h2>
              <p>{{ dateText(row.openAt) }} 开放 · {{ dateText(row.deadline) }} 截止</p>
              <p>{{ (isHomework ? hasOwnLimit(row) : row.duration > 0) ? '作答限时 ' + row.duration + ' 分钟' : '截止前提交' }}
                <template v-if="row.inProgress && (isHomework ? hasOwnLimit(row) : row.duration > 0)"> · 沿用原计时</template>
              </p>
            </div>
            <div class="study-actions">
              <StatusBadge v-bind="availabilityState(row)" />
              <el-button type="primary" @click="handleStartExam(row)" :disabled="!canStartExam(row)">
                {{ actionTitle(row) }}
              </el-button>
            </div>
          </article>
          <el-pagination v-if="allUpcomingExams.length > upcomingPagination.pageSize" :pager-count="5"
            v-model:current-page="upcomingPagination.pageNum" v-model:page-size="upcomingPagination.pageSize"
            :total="allUpcomingExams.length" :page-sizes="[5,10,20,50]"
            layout="total, sizes, prev, pager, next" @size-change="handleUpcomingSizeChange" />
        </el-tab-pane>
        <el-tab-pane label="已完成" name="completed">
          <AppEmpty v-if="!loading && !completedExams.length" :description="`暂无已完成的${assessmentLabel}`" />
          <article v-for="row in completedExams" :key="row.id" class="study-line">
            <div class="study-copy">
              <h2>{{ row.title }}</h2>
              <p v-if="row.submitTime">{{ dateText(row.submitTime) }} 提交</p>
            </div>
            <div class="study-actions">
              <strong v-if="row.cheated" class="cheated-score">已锁定 · 作弊（-1）</strong>
              <strong v-else-if="row.status === 2">已批改 · {{ row.totalScore ?? '—' }} 分</strong>
              <span v-else>批改中</span>
              <el-button @click="handleViewResult(row)">查看结果</el-button>
            </div>
          </article>
          <el-pagination v-if="allCompletedExams.length > completedPagination.pageSize" :pager-count="5"
            v-model:current-page="completedPagination.pageNum" v-model:page-size="completedPagination.pageSize"
            :total="allCompletedExams.length" :page-sizes="[5,10,20,50]"
            layout="total, sizes, prev, pager, next" @size-change="handleCompletedSizeChange" />
        </el-tab-pane>
      </el-tabs>
    </section>
  </div>
</template>

<script setup>
import { computed, reactive, ref, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import StatusBadge from '@/components/ui/StatusBadge.vue'
import { activeClassIds, canStartAssessment, studentAssessments, hasPersonalLimit as hasOwnLimit } from './studentAssessments'
import { readStudentClasses } from './studentLearningContext'
import { getRecords, paginateRecords, requireSuccess } from '@/utils/apiHelpers'
import request from '@/utils/request'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const activeTab = ref('upcoming')
const now = ref(Date.now())
let clock
const pending = ref([])
const allUpcomingExams = computed(() => pending.value.filter(row => row.deadline > now.value)
  .sort((a,b) => Number(!!b.inProgress) - Number(!!a.inProgress) || Number(b.openAt <= now.value) - Number(a.openAt <= now.value) || a.deadline - b.deadline))
const allCompletedExams = ref([])
const upcomingPagination = reactive({
  pageNum: 1,
  pageSize: 10
})
const completedPagination = reactive({
  pageNum: 1,
  pageSize: 10
})
const upcomingExams = computed(() => paginateRecords(allUpcomingExams.value, upcomingPagination.pageNum, upcomingPagination.pageSize))
const completedExams = computed(() => paginateRecords(allCompletedExams.value, completedPagination.pageNum, completedPagination.pageSize))
const loading = ref(false)
const loadFailed = ref(false)
let loadRun = 0
const assessmentType = computed(() => route.meta.assessmentType || 'EXAM')
const assessmentLabel = computed(() => assessmentType.value === 'HOMEWORK' ? '作业' : '考试')
const isHomework = computed(() => assessmentType.value === 'HOMEWORK')
const pendingLabel = computed(() => isHomework.value ? '待完成' : '待参加')
const assessmentSources = {
  EXAM: { assessmentUrl: '/api/exams', submissionUrl: '/api/submissions' },
  HOMEWORK: { assessmentUrl: '/api/homeworks', submissionUrl: '/api/homework-submissions' },
}

const dateFormat = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
})
const dateText = value => {
  const date = new Date(value)
  return Number.isFinite(date.getTime()) ? dateFormat.format(date) : '时间待定'
}
const className = ref('')
const hasTarget = computed(() => route.query.sessionId != null)
const targetSession = computed(() => {
  const { sessionId, classId } = route.query
  if (typeof sessionId !== 'string' || typeof classId !== 'string') return null
  const matches = row => String(row.assessmentId ?? row.id) === sessionId && String(row.classId) === classId
  return allCompletedExams.value.find(matches) || pending.value.find(matches)
})
const canStartExam = row => !loading.value && canStartAssessment(row, now.value)
const hasExamEnded = row => now.value >= row.deadline
const actionTitle = row => {
  if (hasExamEnded(row)) return '已截止'
  if (row.openAt > now.value) return '未到时间'
  return row.inProgress ? '继续作答' : '开始' + assessmentLabel.value
}
const availabilityState = row => {
  if (hasExamEnded(row)) return { label: '已截止', tone: 'neutral' }
  if (row.inProgress) return { label: '作答中', tone: 'positive' }
  if (row.openAt <= now.value) return { label: isHomework.value ? '已开放' : '已开始', tone: 'positive' }
  return { label: isHomework.value ? '未开放' : '未开始', tone: 'caution' }
}

const loadExams = async () => {
  // /my-exams and /my-homeworks share this instance, so one run must never use the other's values.
  const run = ++loadRun
  const kind = assessmentType.value
  const { assessmentUrl, submissionUrl } = assessmentSources[kind] || assessmentSources.EXAM
  const studentId = userStore.userId
  className.value = ''
  loading.value = true
  loadFailed.value = false
  try {
    // An unknown class or submission state must not offer a second attempt, so all three are required.
    const [classes, sessions, submissions] = await Promise.all([
      request.get(`/class-students/student/${studentId}`),
      request.get(assessmentUrl),
      request.get(submissionUrl, { params: { studentId } }),
    ])
    if (run !== loadRun || userStore.userId !== studentId) return
    const current = studentAssessments(kind, studentId,
      activeClassIds(getRecords(requireSuccess(classes).data)),
      getRecords(requireSuccess(sessions).data), getRecords(requireSuccess(submissions).data))
    pending.value = current.pending
    allCompletedExams.value = current.completed
    if (targetSession.value) {
      const targetId = targetSession.value.classId
      const isCurrent = () => run === loadRun && studentId === userStore.userId
      const get = (path, options) => request.get(path, { ...options, silentError: true })
      // The optional display name must not decide whether this student may attempt a task.
      readStudentClasses(get, isCurrent).then(rows => {
        if (isCurrent()) className.value = rows.find(row => row.id === targetId)?.className || ''
      }).catch(() => { /* Keep the verified class ID. */ })
    }
    now.value = Date.now()
    normalizePage(upcomingPagination, allUpcomingExams.value.length)
    normalizePage(completedPagination, allCompletedExams.value.length)
  } catch (e) {
    if (run !== loadRun) return
    pending.value = []
    allCompletedExams.value = []
    loadFailed.value = true
  } finally {
    if (run === loadRun) loading.value = false
  }
}

const normalizePage = (pagination, total) => {
  const maxPage = Math.max(1, Math.ceil(total / pagination.pageSize))
  if (pagination.pageNum > maxPage) {
    pagination.pageNum = maxPage
  }
}

const handleUpcomingSizeChange = () => {
  upcomingPagination.pageNum = 1
}

const handleCompletedSizeChange = () => {
  completedPagination.pageNum = 1
}

const handleTabChange = () => {
  if (activeTab.value === 'upcoming') {
    normalizePage(upcomingPagination, allUpcomingExams.value.length)
  } else {
    normalizePage(completedPagination, allCompletedExams.value.length)
  }
}

const handleStartExam = (exam) => {
  now.value = Date.now()
  if (!canStartExam(exam) || !pending.value.includes(exam)) {
    ElMessage.warning(hasExamEnded(exam) ? `${assessmentLabel.value}已截止` : `${assessmentLabel.value}未到开始时间`)
    return
  }

  router.push({
    name: 'ExamTaking',
    params: { examId: exam.id },
    query: assessmentType.value === 'HOMEWORK' ? { assessmentType: 'HOMEWORK' } : undefined
  })
}

const handleViewResult = (submission) => {
  router.push({
    name: 'ExamResult',
    params: { submissionId: submission.id },
    query: isHomework.value ? { assessmentType: 'HOMEWORK' } : undefined
  })
}

onMounted(() => {
  clock = window.setInterval(() => { now.value = Date.now() }, 1000)
  loadExams()
})
onBeforeUnmount(() => {
  loadRun++
  window.clearInterval(clock)
})

// /my-homeworks and /my-exams share this component, so a switch must not show the other list.
watch(
  () => [route.name, route.query.sessionId, route.query.classId],
  ([name]) => {
    // The shared instance also sees the navigation away from both lists; that must load nothing.
    if (!['MyExamList', 'MyHomeworkList'].includes(name)) {
      loadRun += 1
      return
    }
    pending.value = []
    allCompletedExams.value = []
    activeTab.value = 'upcoming'
    upcomingPagination.pageNum = 1
    completedPagination.pageNum = 1
    loadExams()
  }
)
</script>

<style scoped src="./studyList.css"></style>
<style scoped>
.session-detail {
  display:flex;
  align-items:center;
  justify-content:space-between;
  gap:var(--space-3);
  flex-wrap:wrap;
  background:var(--surface-accent);
  padding:var(--space-4) var(--space-5);
  border:1px solid var(--line-accent);
  border-radius:var(--radius-lg);
  overflow-wrap:anywhere;
}
.session-detail h2 { font-size:var(--text-lg); margin:var(--space-1) 0; }
.session-detail p { margin:0; color:var(--text-subtle); font-size:var(--text-sm); line-height:1.65; }
.detail-kicker { font-size:var(--text-xs); color:var(--el-color-primary); font-weight:600; }

.study-list :deep(.el-tabs__header) {margin:0}
.cheated-score {
  color: var(--critical);
  font-weight: 600;
}
</style>
