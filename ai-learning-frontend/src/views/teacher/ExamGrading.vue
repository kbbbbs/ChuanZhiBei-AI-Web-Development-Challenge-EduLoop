<template>
  <div class="exam-grading workspace-page">
    <PageHeader :title="pageTitle">
      <template #actions>
        <el-button @click="origin ? $router.push(classLink(isHomework?'HOMEWORK':'EXAM',origin,examId)) : $router.back()">返回</el-button>
      </template>
    </PageHeader>

    <ErrorNotice
      v-if="assessmentFailed"
      :title="`${assessmentLabel}信息未加载`"
      :message="origin ? '无法核对本班场次，已暂停读取提交记录。' : '无法确认当前批改对象，批改已暂停。下方提交记录按本页地址读取，仅供查看。'"
      retry-label="重新加载"
      :busy="assessmentLoading"
      @retry="loadExam"
    />

    <ErrorNotice
      v-if="loadFailed"
      title="提交列表未加载"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadSubmissions"
    />

    <section v-else class="table-panel" aria-label="提交列表">
      <div class="table-panel-head">
        <strong>已提交 {{ submittedCount }} 人</strong>
        <span>待批改 {{ pendingCount }} 人</span>
      </div>
      <el-table :data="submissions" v-loading="loading">
        <el-table-column label="学生" min-width="105">
          <template #default="{ row }">
            <strong>{{ studentLabel(row.studentId) }}</strong>
            <small v-if="narrow">{{ statusLabel(row) }}<template v-if="!isHomework"> · 切屏 {{ row.screenSwitchCount || 0 }} 次</template></small>
          </template>
        </el-table-column>
        <el-table-column v-if="!narrow" label="提交时间" min-width="165">
          <template #default="{ row }">{{ showTime(row.submitTime) }}</template>
        </el-table-column>
        <el-table-column v-if="!narrow" label="客观题 / 主观题" width="150">
          <template #default="{row}">{{ row.objectiveScore ?? '—' }} / {{ row.subjectiveScore ?? '—' }}</template>
        </el-table-column>
        <el-table-column label="总分" :width="narrow?60:90">
          <template #default="{ row }">{{ row.cheated ? -1 : row.totalScore ?? '—' }}</template>
        </el-table-column>
        <el-table-column v-if="!narrow && !isHomework" label="切屏" width="85">
          <template #default="{ row }">{{ row.screenSwitchCount || 0 }} 次</template>
        </el-table-column>
        <el-table-column v-if="!narrow" label="状态" width="100">
          <template #default="{ row }"><span :class="{locked:row.cheated}">{{ statusLabel(row) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="104" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status >= 1" link type="primary" :disabled="!canGrade(row)" @click="handleGrade(row)">
              {{ row.cheated ? '已锁定' : '批改' }}
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <AppEmpty />
        </template>
      </el-table>

      <el-pagination
        v-model:current-page="pagination.pageNum"
        v-model:page-size="pagination.pageSize"
        :total="allSubmissions.length"
        :page-sizes="[5, 10, 20, 50]"
        :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'" :pager-count="5"
        @size-change="handleSizeChange"
      />
    </section>

    <el-dialog v-model="gradingDialogVisible" title="批改主观题" width="min(920px, 94vw)" top="4vh"
      :before-close="closeGrading" :close-on-click-modal="false" :show-close="!submitLoading" destroy-on-close>
      <template v-if="currentSubmission.id">
        <div class="submission-meta">
          <strong>{{ studentLabel(currentSubmission.studentId) }}</strong>
          <span>{{ showTime(currentSubmission.submitTime) }}</span>
          <span>客观题 {{ currentSubmission.objectiveScore ?? '—' }} 分</span>
          <span v-if="!isHomework">切屏 {{ currentSubmission.screenSwitchCount || 0 }} 次</span>
        </div>
        <section v-for="(answer, idx) in subjectiveAnswers" :key="answer.submissionAnswerId" class="answer-card">
          <div class="answer-copy">
            <h3>{{ idx + 1 }}. {{ answer.questionText }}</h3>
            <div v-if="answer.questionType === 'FILE_UPLOAD' && answer.studentAnswer">
              学生答案 <el-link :href="resolveResourceUrl(answer.studentAnswer)" target="_blank" rel="noopener" type="primary">查看上传文件</el-link>
            </div>
            <p v-else>学生答案　{{ answer.studentAnswer || '未作答' }}</p>
            <p class="answer-reference">参考答案　{{ answer.referenceAnswer || '无' }}</p>
          </div>
          <el-form label-position="top" :disabled="submitLoading">
            <el-form-item label="得分">
              <el-input-number v-model="answer.score" :min="0" :max="answer.maxScore" />
              <span class="score-split">/ {{ answer.maxScore }}</span>
            </el-form-item>
            <el-form-item label="批注">
              <el-input v-model="answer.comment" type="textarea" :autosize="{minRows:2,maxRows:8}" placeholder="选填" />
            </el-form-item>
          </el-form>
        </section>
        <p v-if="!subjectiveAnswers.length">没有需要手动批改的题目。</p>
        <div v-else class="score-summary">主观题总分 {{ subjectiveTotal }} / {{ subjectiveMax }}</div>
        <p v-if="gradeError" class="locked" role="alert">{{ gradeError }}</p>
      </template>
      <template #footer>
        <el-button :disabled="submitLoading" @click="closeGrading()">取消</el-button>
        <el-button type="primary" :loading="submitLoading" :disabled="!subjectiveAnswers.length || !canGrade(currentSubmission)" @click="handleSubmitGrade">提交批改</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onBeforeUnmount } from 'vue'
import { useConfirm } from '@/composables/useConfirm'
import { useNarrowScreen } from '@/composables/useNarrowScreen'
import { useRoute, onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { currentUserId, enumName, getRecords, normalizeStatus, paginateRecords, requireSuccess } from '@/utils/apiHelpers'
import { resolveResourceUrl } from '@/utils/backendUrl'
import { useUserStore } from '@/store/user'
import { classLink, classOrigin, showTime } from '@/components/assessment/wizard'
import request from '@/utils/request'

const route = useRoute()
const userStore = useUserStore()
const origin = computed(() => userStore.isTeacher ? classOrigin(route.query) : null)
const examId = computed(() => Number(route.params.id))
const isHomework = computed(() => route.meta.assessmentType === 'HOMEWORK')
const assessmentLabel = computed(() => isHomework.value ? '作业' : '考试')
const assessmentApi = computed(() => isHomework.value ? '/api/homeworks' : '/api/exams')
const submissionApi = computed(() => isHomework.value ? '/api/homework-submissions' : '/api/submissions')

const { loading, loadFailed, guarded, reset:resetSubmissions } = useGuardedLoad(() => {
  allSubmissions.value = []
})
const {
  loading: assessmentLoading,
  loadFailed: assessmentFailed,
  guarded: guardedAssessment,
  reset: resetAssessmentLoad,
} = useGuardedLoad()
const submitLoading = ref(false)
const exam = ref({})
// The assessment this page has confirmed; grading stays closed until it matches the route.
const loadedExamId = ref(null)
const assessmentReady = computed(() => loadedExamId.value === examId.value)
const pageTitle = computed(() => {
  const title = assessmentReady.value ? exam.value.title : ''
  return title ? `${assessmentLabel.value}批改：${title}` : `${assessmentLabel.value}批改`
})
const allSubmissions = ref([])
// Submissions carry only ids; names are looked up once per student and fall back to the id.
const studentNames = reactive({})
const studentLabel = (studentId) => studentNames[studentId] || `学生${studentId}`

const loadStudentNames = async (records) => {
  const ids = [...new Set(records.map(r => r.studentId).filter(id => id && !(id in studentNames)))]
  const results = await Promise.all(ids.map(id => request.get(`/users/${id}`, { silentError: true }).catch(() => null)))
  results.forEach((res, index) => {
    const user = res?.code === '200' ? res.data : null
    if (user) studentNames[ids[index]] = user.nickname || user.username
  })
}
const pagination = reactive({
  pageNum: 1,
  pageSize: 10
})
const gradingDialogVisible = ref(false)
const currentSubmission = ref({})
// Fixed when the dialog opens, so a grade always goes to the API it was read from.
const gradingApi = ref('')
let gradeRun = 0
const subjectiveAnswers = ref([])
const initialAnswers = ref('')
const gradeError = ref('')
const narrow = useNarrowScreen()
const { confirmDelete } = useConfirm()
const submittedCount = computed(() => allSubmissions.value.filter(row => row.status >= 1).length)
const pendingCount = computed(() => allSubmissions.value.filter(row => row.status === 1 && !row.cheated).length)
const statusLabel = row => row.cheated ? '作弊 · 已锁定' : ['未提交','待批改','已批改'][row.status]
const canGrade = row => !!row.id && row.status >= 1 && !row.cheated && assessmentReady.value && !submitLoading.value
const dirty = computed(() => gradingDialogVisible.value && JSON.stringify(subjectiveAnswers.value) !== initialAnswers.value)
let deciding = false
async function canLeave() {
  if (submitLoading.value || deciding) return false
  if (!dirty.value) return true
  deciding = true
  try {
    return await confirmDelete('「' + studentLabel(currentSubmission.value.studentId) + '」的得分或批注尚未提交，离开会丢失本次修改。', {
      title: '放弃本次批改？', confirmButtonText:'放弃修改', cancelButtonText:'继续批改',
    })
  } finally { deciding = false }
}
async function closeGrading(done) {
  if (!await canLeave()) return
  if (done) done()
  else gradingDialogVisible.value = false
}
onBeforeRouteLeave(canLeave)
onBeforeRouteUpdate(canLeave)
function warnUnload(event) {
  if (!dirty.value && !submitLoading.value) return
  event.preventDefault()
  event.returnValue = ''
}
window.addEventListener('beforeunload', warnUnload)
onBeforeUnmount(() => {
  gradeRun++
  window.removeEventListener('beforeunload', warnUnload)
})

const subjectiveTotal = computed(() => {
  return subjectiveAnswers.value.reduce((sum, a) => sum + (a.score || 0), 0)
})

const subjectiveMax = computed(() => {
  return subjectiveAnswers.value.reduce((sum, a) => sum + (a.maxScore || 0), 0)
})

const submissions = computed(() => paginateRecords(allSubmissions.value, pagination.pageNum, pagination.pageSize))

const mapSubmission = (submission) => ({
  ...submission,
  submitTime: submission.submittedAt,
  status: normalizeStatus(submission.status, {
    IN_PROGRESS: 0,
    SUBMITTED: 1,
    PENDING_MANUAL_REVIEW: 1,
    GRADED: 2,
  }, 0),
})

const isManualGradable = (answer) => ['SHORT_ANSWER', 'FILE_UPLOAD'].includes(enumName(answer.questionType))

const loadExam = () => {
  const id = examId.value
  const api = assessmentApi.value
  return guardedAssessment(async (isCurrent) => {
    const res = requireSuccess(await request.get(`${api}/${id}`))
    if (!isCurrent()) return
    const data = res.data
    if (!data || typeof data !== 'object' || Array.isArray(data) || String(data.id ?? id) !== String(id)) {
      throw new Error('评测信息无效')
    }
    if (origin.value && Number(data.classId)!==origin.value.classId) throw new Error('场次不属于当前班级')
    exam.value = {
      ...data,
      title: data.name || data.title || '',
    }
    loadedExamId.value = id
    if (origin.value) loadSubmissions()
  })
}

const loadSubmissions = () => guarded(async (isCurrent) => {
  const submissionKey = isHomework.value ? 'homeworkId' : 'examId'
  const res = requireSuccess(await request.get(submissionApi.value, { params: { [submissionKey]: examId.value } }))
  if (!isCurrent()) return
  allSubmissions.value = getRecords(res.data).map(mapSubmission)
  normalizePage()
  await loadStudentNames(allSubmissions.value)
})

const normalizePage = () => {
  const maxPage = Math.max(1, Math.ceil(allSubmissions.value.length / pagination.pageSize))
  if (pagination.pageNum > maxPage) {
    pagination.pageNum = maxPage
  }
}

const handleSizeChange = () => {
  pagination.pageNum = 1
}

const handleGrade = async (row) => {
  if (!canGrade(row) || gradingDialogVisible.value) return
  const api = submissionApi.value
  const assessmentId = examId.value
  const run = ++gradeRun

  // Load submission details
  try {
    const res = await request.get(`${api}/${row.id}/grading`)
    if (run !== gradeRun) return
    if (res.code === '200') {
      const detail = res.data
      const ownerId = detail.homeworkId ?? detail.examId
      if (detail.cheated || (detail.status != null && !mapSubmission(detail).status)) {
        ElMessage.warning('答卷已锁定或尚未提交，不能评分')
        loadSubmissions()
        return
      }
      if ((ownerId != null && String(ownerId) !== String(assessmentId)) ||
          (detail.id != null && Number(detail.id) !== Number(row.id)) ||
          (detail.studentId != null && Number(detail.studentId) !== Number(row.studentId))) {
        ElMessage.error(`该提交不属于当前${assessmentLabel.value}，已取消批改`)
        return
      }
      currentSubmission.value = row
      gradingApi.value = api

      // Extract subjective questions
      subjectiveAnswers.value = (detail.answers || [])
        .filter(isManualGradable)
        .map(a => ({
          submissionAnswerId: a.id,
          questionId: a.questionId,
          questionText: a.questionContent,
          questionType: a.questionType,
          studentAnswer: a.answerContent,
          referenceAnswer: a.referenceAnswer || '',
          maxScore: Number(a.maxScore || 0),
          score: Number(a.score ?? a.obtainedScore ?? 0),
          comment: a.comment || ''
        }))

      initialAnswers.value = JSON.stringify(subjectiveAnswers.value)
      gradeError.value = ''
      gradingDialogVisible.value = true
    }
  } catch (e) {
    // 全局已提示
  }
}

const handleSubmitGrade = async () => {
  if (!gradingApi.value || !canGrade(currentSubmission.value) || !subjectiveAnswers.value.length) return
  gradeError.value = ''
  if (subjectiveAnswers.value.some(a => !Number.isFinite(a.score) || a.score < 0 || a.score > a.maxScore)) {
    ElMessage.warning('主观题得分不能小于0或超过题目分值')
    return
  }

  const data = {
    graderId: currentUserId(userStore),
    grades: subjectiveAnswers.value.map(a => ({
      submissionAnswerId: a.submissionAnswerId,
      score: Number(a.score || 0),
      comment: a.comment
    }))
  }

  submitLoading.value = true
  try {
    const res = await request.post(`${gradingApi.value}/${currentSubmission.value.id}/grade-subjective`, data)
    if (res.code === '200') {
      ElMessage.success('批改成功')
      gradingDialogVisible.value = false
      await loadSubmissions()
    } else gradeError.value = res.msg || '批改未保存，请重试。'
  } catch (e) {
    gradeError.value = e.response?.data?.msg || '批改未保存，请重试。'
  } finally {
    submitLoading.value = false
  }
}

const loadPage = () => {
  // The instance also sees navigation away from both grading routes; that must load nothing.
  if (!['ExamGrading', 'HomeworkSubmissions'].includes(route.name)) return
  resetAssessmentLoad()
  resetSubmissions()
  exam.value = {}
  loadedExamId.value = null
  allSubmissions.value = []
  pagination.pageNum = 1
  gradingDialogVisible.value = false
  gradeRun += 1
  gradingApi.value = ''
  currentSubmission.value = {}
  subjectiveAnswers.value = []
  loadExam()
  if (!origin.value) loadSubmissions()
}

watch(
  () => route.fullPath,
  loadPage,
  { immediate: true }
)
</script>

<style scoped>
.exam-grading { gap: 14px; }
.table-panel { border-radius:8px; box-shadow:none; }
.table-panel-head { justify-content:flex-start; color:var(--text-body); font-size:15px; }
.table-panel-head strong,.submission-meta strong { color:var(--text-strong); }
small { display:block; font-size:13px; color:var(--text-subtle); }
.locked { color:var(--el-color-danger); }
.submission-meta { display:flex; gap:6px 18px; flex-wrap:wrap; overflow-wrap:anywhere; color:var(--text-subtle); padding-bottom:14px; }
.answer-card { display:grid; grid-template-columns:minmax(0,1fr) minmax(250px,32%); gap:24px; padding:20px 0 8px; border-top:1px solid var(--line-subtle); }
.answer-copy { min-width:0; overflow-wrap:anywhere; color:var(--text-body); line-height:1.75; white-space:pre-wrap; font-size:16px; }
.answer-copy h3 { font-size:16px; margin:0 0 10px; color:var(--text-strong); }
.answer-copy p { margin:8px 0; }
.answer-reference { font-size:14px; color:var(--text-subtle); }
.score-split { margin-left:10px; }
.score-summary { text-align:right; font-size:16px; font-weight:600; border-top:1px solid var(--line-subtle); padding-top:14px; }
@media (max-width:720px) {
  .answer-card { grid-template-columns:minmax(0,1fr); gap:8px; }
  .el-button { min-height:44px; }
  .el-form :deep(.el-textarea__inner) { font-size:16px; }
}
</style>
