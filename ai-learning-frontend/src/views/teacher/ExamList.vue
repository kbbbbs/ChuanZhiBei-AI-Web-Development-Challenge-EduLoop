<template>
  <div class="exam-list workspace-page" :class="{embedded:inClassKind}">
    <header v-if="inClassKind" class="class-publication">
      <h2>本班{{ assessmentLabel }}</h2>
      <div class="publication-actions">
        <el-button :disabled="!classScope" :loading="exporting" @click="handleExport('xlsx')">导出Excel</el-button>
        <el-button :disabled="!classScope" :loading="exporting" @click="handleExport('csv')">导出CSV</el-button>
        <el-button type="primary" :disabled="!classScope" @click="handleCreate">新建{{ assessmentLabel }}</el-button>
      </div>
    </header>
    <PageHeader v-else :title="assessmentLabel+'管理'">
      <template #actions>
        <el-button :disabled="userStore.isTeacher && !classScope" :loading="exporting" @click="handleExport('xlsx')">导出Excel</el-button>
        <el-button :disabled="userStore.isTeacher && !classScope" :loading="exporting" @click="handleExport('csv')">导出CSV</el-button>
        <el-button type="primary" @click="handleCreate">{{ useWizard ? '新建' : '发布' }}{{ assessmentLabel }}</el-button>
      </template>
    </PageHeader>

    <AssessmentTabs v-if="!inClassKind" />
    <p v-if="userStore.isTeacher && !classScope && route.query.sessionId != null && !context.loading" role="status">该场次不可用，请核对课程和教学班，或刷新列表。</p>
    <p v-else-if="userStore.isTeacher && !classScope" role="status">选择教学班后查看场次，也可先新建草稿，在发布前明确选班。</p>
    <DraftTasks v-if="userStore.isTeacher && (classScope || (route.query.classId == null && route.query.courseId == null))"
      :kind="assessmentType" :course-id="classScope?.courseId" :class-id="classScope?.id" />
    <section class="filter-panel" :aria-label="`筛选${assessmentLabel}`">
      <el-form :model="searchForm" @submit.prevent="handleSearch">
        <el-select v-if="!inClassKind" v-model="searchForm.classId" aria-label="教学班" placeholder="请选择教学班" clearable filterable @change="changeScope">
          <el-option v-for="cls in classList" :key="cls.id" :label="cls.className" :value="cls.id" />
        </el-select>
        <el-input v-model="searchForm.keyword" :aria-label="assessmentLabel+'名称'" :placeholder="'搜索'+assessmentLabel+'名称'" clearable @clear="handleSearch" />
        <div>
          <el-button type="primary" plain native-type="submit">查询</el-button>
          <el-button text @click="handleReset">重置</el-button>
        </div>
        <router-link v-if="!inClassKind && classScope" :to="{path:'/teaching-classes/'+classScope.id,query:{courseId:classScope.courseId,tab:isHomework?'homeworks':'exams'}}">进入{{ classScope.className }}</router-link>
      </el-form>
    </section>

    <ErrorNotice
      v-if="loadFailed"
      :title="`${assessmentLabel}列表未加载`"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadExams"
    />

    <section v-else-if="!userStore.isTeacher || classScope" class="table-panel" :aria-label="`${assessmentLabel}列表`">
      <p v-if="targetUnavailable" role="status">该场次不可用，请核对课程和教学班，或刷新列表。</p>
      <el-table :data="exams" v-loading="loading" :row-class-name="rowClass">
        <el-table-column prop="title" :label="assessmentLabel+'名称'" min-width="160">
          <template #default="{ row }">
            <strong>{{ row.title }}</strong>
            <TeacherOwner v-if="narrow && userStore.isAdmin" :row="row" inline />
            <small v-if="!classScope">{{ className(row) }}</small>
            <small v-if="narrow">{{ sessionStatus(row) }} · {{ isHomework?'截止':'结束' }} {{ showTime(row.endTime) }}</small>
            <small v-if="narrow && isHomework">
              <el-button link type="primary" :loading="counting[row.id]" @click="readCount(row)">
                {{ countLabel(row) }}
              </el-button>
            </small>
          </template>
        </el-table-column>
        <el-table-column v-if="userStore.isAdmin && !narrow" label="所属教师" min-width="142">
          <template #default="{row}"><TeacherOwner :row="row" /></template>
        </el-table-column>
        <el-table-column v-if="!narrow" :label="isHomework ? '截止时间' : '考试时间'" width="188">
          <template #default="{ row }">
            <span>{{ showTime(isHomework ? row.endTime : row.startTime) }}</span>
            <small>{{ isHomework ? '开放' : '结束' }} {{ showTime(isHomework ? row.startTime : row.endTime) }}</small>
          </template>
        </el-table-column>
        <el-table-column v-if="isHomework && !narrow" label="已提交" width="110">
          <template #default="{row}">
            <el-button link type="primary" :loading="counting[row.id]" @click="readCount(row)">
              {{ countLabel(row) }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column v-if="!narrow" label="状态" width="108">
          <template #default="{row}">{{ sessionStatus(row) }}</template>
        </el-table-column>
        <el-table-column label="操作" :width="narrow ? ROW_SHEET_COLUMN_WIDTH : 280" fixed="right">
          <template #default="{ row }">
            <RowActions :label="row.title || `${assessmentLabel} ${row.id}`">
              <el-button v-if="classScope" link type="primary" @click="details=row">详情</el-button>
              <el-button v-if="row.status!==0" link type="primary" @click="handleGrading(row)">批改</el-button>
              <el-button v-if="row.status === 0" link type="primary" @click="handleEdit(row)">编辑</el-button>
              <el-button v-if="row.status === 1 && isExamStarted(row) && !isExamEnded(row)" link type="danger"
                :disabled="mutating" @click="handleEnd(row)">提前结束</el-button>
              <el-button v-if="!isHomework && isExamEnded(row) && row.status!==0 && (!classScope || row.status !== 3)"
                link type="primary" :disabled="mutating" @click="handleSubmitResults(row)">{{ row.status===3?'更新成绩':'提交成绩' }}</el-button>
              <el-button v-if="!isHomework && row.status === 3" link type="primary" @click="handleResultDetails(row)">{{ classScope?'成绩':'详情' }}</el-button>
              <el-button v-if="row.status !== 1" link type="danger" :disabled="mutating" @click="handleDelete(row)">删除</el-button>
            </RowActions>
          </template>
        </el-table-column>
        <template #empty>
          <AppEmpty />
        </template>
      </el-table>

      <el-pagination
        v-model:current-page="pagination.pageNum"
        v-model:page-size="pagination.pageSize"
        :total="pagination.total"
        :page-sizes="[5, 10, 20, 50]"
        :layout="narrow ? 'total, prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
        :pager-count="narrow ? 5 : 7"
        @current-change="loadExams"
        @size-change="handleSizeChange"
      />
    </section>

    <el-dialog :model-value="!!details" :title="assessmentLabel+'详情'" width="min(520px,92vw)" @close="details=null">
      <el-descriptions v-if="details" :column="1" border>
        <el-descriptions-item :label="assessmentLabel+'名称'">{{ details.title }}</el-descriptions-item>
        <el-descriptions-item label="教学班">{{ classScope?.className }}</el-descriptions-item>
        <el-descriptions-item label="题卷">{{ details.paperName || assessmentLabel+'卷' }} #{{ details.paperId }}</el-descriptions-item>
        <el-descriptions-item :label="isHomework?'开放时间':'开始时间'">{{ showTime(details.startTime) }}</el-descriptions-item>
        <el-descriptions-item :label="isHomework?'截止时间':'结束时间'">{{ showTime(details.endTime) }}</el-descriptions-item>
        <el-descriptions-item v-if="!isHomework" label="考试规则">限时 {{ details.durationMinutes }} 分钟，允许切屏 {{ details.maxScreenSwitches }} 次，{{ details.disableClipboard?'禁用':'允许' }}复制粘贴</el-descriptions-item>
        <el-descriptions-item v-if="details.description" label="说明">{{ details.description }}</el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button @click="details=null">关闭</el-button>
        <el-button v-if="details && !isHomework && details.status===3" @click="handleResultDetails(details)">查看成绩</el-button>
        <el-button v-if="details" type="primary" @click="handleGrading(details)">批改</el-button>
      </template>
    </el-dialog>

    <!-- Form Dialog -->
    <el-dialog v-model="dialogVisible" :title="form.id ? `编辑${assessmentLabel}` : `发布${assessmentLabel}`" width="min(760px,94vw)">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="100px">
        <div class="wizard-dialog">
          <div class="wizard-steps">
            <el-steps direction="vertical" :active="examStep" finish-status="success">
              <el-step title="发布对象" description="试卷与教学班" />
              <el-step :title="`${assessmentLabel}设置`" description="时间与说明" />
              <el-step title="确认发布" description="检查后提交" />
            </el-steps>
          </div>

          <div class="wizard-content">
            <p class="wizard-mobile-step">第 {{ examStep + 1 }} / 3 步</p>
            <template v-if="examStep === 0">
              <el-form-item :label="`${assessmentLabel}名称`" prop="title">
                <el-input v-model="form.title" />
              </el-form-item>
              <el-form-item :label="isHomework ? '作业题卷' : '试卷'" prop="paperId">
                <el-select v-model="form.paperId" :placeholder="isHomework ? '请选择作业题卷' : '请选择试卷'">
                  <el-option v-for="paper in papers" :key="paper.id" :label="paper.title" :value="paper.id" />
                </el-select>
              </el-form-item>
              <el-form-item label="教学班" prop="classId">
                <el-select v-model="form.classId" :disabled="!!classScope" placeholder="请选择教学班">
                  <el-option v-for="cls in classList" :key="cls.id" :label="cls.className" :value="cls.id" />
                </el-select>
              </el-form-item>
            </template>

            <template v-else-if="examStep === 1">
              <el-form-item :label="isHomework ? '作答限时(分)' : '考试时长(分)'" prop="durationMinutes">
                <el-input-number v-model="form.durationMinutes" :min="1" />
              </el-form-item>
              <el-form-item :label="isHomework ? '开放时间' : '开始时间'" prop="startTime">
                <el-date-picker v-model="form.startTime" type="datetime" :placeholder="isHomework ? '选择开放时间' : '选择开始时间'" />
              </el-form-item>
              <el-form-item v-if="isHomework" label="截止时间" prop="endTime">
                <el-date-picker v-model="form.endTime" type="datetime" placeholder="选择截止时间" />
              </el-form-item>
              <el-form-item :label="`${assessmentLabel}说明`">
                <el-input v-model="form.description" type="textarea" :rows="3" />
              </el-form-item>
              <el-form-item v-if="!isHomework" label="发布通知">
                <div class="notice-option">
                  <el-checkbox v-model="form.publishNotice">同时向教学班发布考试通知</el-checkbox>
                  <span>通知将包含考试名称、开始时间、结束时间和作答时长。</span>
                </div>
              </el-form-item>
              <template v-if="!isHomework">
                <el-form-item label="切屏上限" prop="maxScreenSwitches">
                  <el-input-number v-model="form.maxScreenSwitches" :min="0" :max="99" />
                  <span class="field-hint">超过该次数自动判作弊，成绩记为 -1</span>
                </el-form-item>
                <el-form-item label="禁用剪贴板">
                  <el-switch v-model="form.disableClipboard" />
                </el-form-item>
              </template>
              <el-form-item label="状态">
                <el-text>到达{{ isHomework ? '开放' : '开始' }}时间后自动开始</el-text>
              </el-form-item>
            </template>

            <template v-else>
              <el-descriptions :column="2" border>
                <el-descriptions-item :label="`${assessmentLabel}名称`">{{ form.title || '-' }}</el-descriptions-item>
                <el-descriptions-item :label="isHomework ? '作业题卷' : '试卷'">{{ selectedPaperTitle }}</el-descriptions-item>
                <el-descriptions-item label="教学班">{{ selectedClassName }}</el-descriptions-item>
                <el-descriptions-item :label="isHomework ? '作答限时' : '考试时长'">{{ form.durationMinutes }} 分钟</el-descriptions-item>
                <el-descriptions-item :label="isHomework ? '开放时间' : '开始时间'">{{ form.startTime ? new Date(form.startTime).toLocaleString() : '-' }}</el-descriptions-item>
                <el-descriptions-item :label="isHomework ? '截止时间' : '结束时间'">{{ formEndTime ? formEndTime.toLocaleString() : '-' }}</el-descriptions-item>
                <el-descriptions-item v-if="!isHomework" label="切屏上限">{{ form.maxScreenSwitches }} 次</el-descriptions-item>
                <el-descriptions-item v-if="!isHomework" label="剪贴板">{{ form.disableClipboard ? '禁用' : '允许' }}</el-descriptions-item>
                <el-descriptions-item label="状态">到达{{ isHomework ? '开放' : '开始' }}时间后自动开始</el-descriptions-item>
                <el-descriptions-item v-if="!isHomework" label="同步通知">{{ form.publishNotice ? '是' : '否' }}</el-descriptions-item>
                <el-descriptions-item :label="`${assessmentLabel}说明`">{{ form.description || '-' }}</el-descriptions-item>
              </el-descriptions>
            </template>
          </div>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button v-if="examStep > 0" @click="examStep -= 1">上一步</el-button>
        <el-button v-if="examStep < 2" type="primary" @click="nextExamStep">下一步</el-button>
        <el-button v-else type="primary" :loading="submitLoading" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>

  </div>
</template>

<script setup>
import TeacherOwner from '@/components/teaching/TeacherOwner.vue'
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import { useConfirm } from '@/composables/useConfirm'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import AssessmentTabs from '@/components/teaching/AssessmentTabs.vue'
import DraftTasks from '@/components/assessment/DraftTasks.vue'
import { classEntry, showTime, wizardPath } from '@/components/assessment/wizard'
import { useAssessmentScope } from '@/composables/useAssessmentScope'
import { useTeachingContext } from '@/composables/useTeachingContext'
import { readTeachingPages } from '@/composables/teachingContext'
import RowActions from '@/components/ui/RowActions.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { ROW_SHEET_COLUMN_WIDTH, useNarrowScreen } from '@/composables/useNarrowScreen'
import { exportImportData } from '@/api/imports'
import { getTeachingClasses } from '@/api/teachingClass'
import { currentUserId, formatLocalDateTime, getRecords, getTotal, normalizeStatus, paginateRecords, requireSuccess, scopedTeacherParams } from '@/utils/apiHelpers'
import request from '@/utils/request'

const props = defineProps({inClassKind: String})
const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const { confirmDelete } = useConfirm()
const formRef = ref(null)
const narrow = useNarrowScreen()

const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  exams.value = []
  pagination.total = 0
})
const submitLoading = ref(false)
const mutating = ref(false)
const exporting = ref(false)
const exams = ref([])
const papers = ref([])
const classList = ref([])
const context = useTeachingContext()
const requestedClassId = computed(() => props.inClassKind ? route.params.classId : route.query.classId)
const classScope = computed(() => {
  if (!userStore.isTeacher || !context.ready || context.invalidLink ||
    String(searchForm.classId) !== requestedClassId.value || searchForm.classId !== context.classId) return null
  return context.teachingClass
})
function changeScope(id) {
  if (!userStore.isTeacher) return handleSearch()
  exams.value = []
  const selected = classList.value.find(row => row.id === id)
  router.replace({query:selected ? {courseId:selected.courseId, classId:selected.id} : {}})
}

const searchForm = reactive({
  keyword: '',
  classId: null
})

const pagination = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const dialogVisible = ref(false)
const details = ref(null)
const examStep = ref(0)
let lifecycleRefreshTimer = null

const form = reactive({
  id: null,
  paperId: null,
  classId: null,
  teacherId: currentUserId(userStore),
  title: '',
  description: '',
  startTime: null,
  endTime: null,
  durationMinutes: 60,
  maxScreenSwitches: 3,
  disableClipboard: false,
  status: 1,
  publishNotice: false
})

const assessmentType = computed(() => props.inClassKind || route.meta.assessmentType || 'EXAM')
const assessmentLabel = computed(() => assessmentType.value === 'HOMEWORK' ? '作业' : '考试')
const isHomework = computed(() => assessmentType.value === 'HOMEWORK')
const assessmentApi = computed(() => isHomework.value ? '/api/homeworks' : '/api/exams')
const paperApi = computed(() => isHomework.value ? '/api/homework-papers' : '/api/papers')

const rules = {
  title: [{ required: true, message: '请输入名称', trigger: 'blur' }],
  paperId: [{ required: true, message: '请选择试卷或作业题卷', trigger: 'change' }],
  classId: [{ required: true, message: '请选择教学班', trigger: 'change' }],
  durationMinutes: [{ required: true, message: '请输入时长', trigger: 'blur' }],
  startTime: [{ required: true, message: '请选择开始或开放时间', trigger: 'change' }],
  endTime: [{ required: true, message: '请选择截止时间', trigger: 'change' }]
}

// ---- 状态映射 ----
// 前端: 0=未开始, 1=进行中, 2=已结束
// 后端: DRAFT(0), PUBLISHED(1), CLOSED(3)
const STATUS_TO_ENUM = { 0: 'DRAFT', 1: 'PUBLISHED', 2: 'CLOSED', 3: 'RESULTS_SUBMITTED' }
const ENUM_TO_STATUS = { DRAFT: 0, PUBLISHED: 1, CLOSED: 2, RESULTS_SUBMITTED: 3 }

// ---- 响应适配：将后端 ExamResponseDTO 映射为前端表格行 ----
const mapExamForDisplay = (e) => ({
  id: e.id,
  title: e.name || e.title || '',
  classId: e.classId,
  teacherId: e.teacherId,
  teacherName: e.teacherName,
  paperId: e.paperId,
  paperName: e.paperName,
  description: e.description,
  durationMinutes: e.durationMinutes,
  startTime: e.startTime,
  endTime: e.endTime,
  maxScreenSwitches: e.maxScreenSwitches ?? 3,
  disableClipboard: Boolean(e.disableClipboard),
  status: normalizeStatus(e.status, ENUM_TO_STATUS, 0)
})

const formEndTime = computed(() => {
  if (isHomework.value) {
    if (!form.endTime) return null
    const deadline = new Date(form.endTime)
    return Number.isNaN(deadline.getTime()) ? null : deadline
  }
  if (!form.startTime || !form.durationMinutes) return null
  return new Date(new Date(form.startTime).getTime() + Number(form.durationMinutes) * 60 * 1000)
})

const isExamStarted = (exam) => exam.status !== 0 && new Date() >= new Date(exam.startTime)
const isExamEnded = (exam) => exam.status === 2 || exam.status === 3 || new Date() >= new Date(exam.endTime)

// ---- 响应适配：将后端 PaperResponseDTO 映射为前端下拉选项 ----
const mapPaperForOption = (p) => ({
  id: p.id,
  title: p.name || p.title || '',
  teacherId: p.teacherId,
  status: normalizeStatus(p.status, { DRAFT: 0, PUBLISHED: 1, ARCHIVED: 2 }, 0)
})

const selectedPaperTitle = computed(() => {
  return papers.value.find(paper => paper.id === form.paperId)?.title || '-'
})

const selectedClassName = computed(() => {
  return classList.value.find(cls => cls.id === form.classId)?.className || '-'
})

const targetId = ref(null)
const targetUnavailable = ref(false)
let locateOnLoad = false
const rowClass = ({row}) => row.id === targetId.value ? 'work-target' : ''
function clearTarget() {
  locateOnLoad = false
  targetId.value = null
  targetUnavailable.value = false
  if (route.query.sessionId != null) {
    router.replace({query:{...route.query,sessionId:undefined}})
  }
}

const handleSearch = () => {
  clearTarget()
  pagination.pageNum = 1
  loadExams()
}

const handleSizeChange = () => {
  pagination.pageNum = 1
  loadExams()
}

const handleReset = () => {
  clearTarget()
  searchForm.keyword = ''
  if (!userStore.isTeacher) searchForm.classId = null
  pagination.pageNum = 1
  loadExams()
}

const loadExams = () => guarded(async (isCurrent) => {
  if (userStore.isTeacher && !classScope.value) return
  const params = scopedTeacherParams(userStore)
  if (searchForm.keyword && searchForm.keyword.trim()) {
    params.keyword = searchForm.keyword.trim()
  }
  if (searchForm.classId) {
    params.classId = searchForm.classId
  }
  const res = requireSuccess(await request.get(assessmentApi.value, { params }))
  if (!isCurrent()) return
  const records = getRecords(res.data).map(mapExamForDisplay)
    .filter(row => !userStore.isTeacher || Number(row.classId) === classScope.value?.id)
  // Resolve once, after validating the teaching scope. A refresh must not undo manual paging.
  if (route.query.sessionId != null) {
    const {sessionId} = route.query
    const classId = requestedClassId.value
    const index = userStore.isTeacher && searchForm.classId && String(searchForm.classId) === classId &&
      typeof sessionId === 'string' && /^[1-9]\d*$/.test(sessionId)
      ? records.findIndex(row => String(row.id) === sessionId && String(row.classId) === classId) : -1
    targetUnavailable.value = index < 0
    targetId.value = records[index]?.id ?? null
    if (locateOnLoad && index >= 0) pagination.pageNum = Math.floor(index / pagination.pageSize) + 1
    locateOnLoad = false
  }
  pagination.pageNum = Math.min(pagination.pageNum, Math.max(1, Math.ceil(records.length / pagination.pageSize)))
  exams.value = paginateRecords(records, pagination.pageNum, pagination.pageSize)
  pagination.total = getTotal(records)
})

let paperRequest = 0
const loadPapers = async () => {
  const run = ++paperRequest
  papers.value = []
  try {
    const params = scopedTeacherParams(userStore)
    if (classScope.value) params.courseId = classScope.value.courseId
    const res = await request.get(paperApi.value, { params })
    if (run !== paperRequest) return
    if (res.code === '200' && res.data) {
      const data = res.data
      papers.value = getRecords(data)
        .filter(p => !userStore.isTeacher || (Number(p.courseId) === classScope.value?.courseId &&
          (p.teacherId == null || Number(p.teacherId) === Number(userStore.userId)) &&
          (!p.snapshotStatus || p.snapshotStatus === 'FROZEN') && (!p.assessmentType || p.assessmentType === assessmentType.value)))
        .map(mapPaperForOption).filter(paper => paper.status === 1)
    } else {
      papers.value = []
    }
  } catch (e) {
    if (run === paperRequest) papers.value = []
  }
}

const loadClasses = async () => {
  try {
    classList.value = await readTeachingPages(getTeachingClasses, scopedTeacherParams(userStore))
  } catch (e) {
    classList.value = []
  }
}

const handleExport = async (format) => {
  exporting.value = true
  try {
    const params = scopedTeacherParams(userStore, { format })
    if (searchForm.keyword && searchForm.keyword.trim()) {
      params.keyword = searchForm.keyword.trim()
    }
    if (searchForm.classId) {
      params.classId = searchForm.classId
    }
    const label = assessmentLabel.value
    const blob = await exportImportData(isHomework.value ? 'homework-sessions' : 'exams', params)
    downloadBlob(blob, `${label}_${new Date().toISOString().slice(0, 10)}.${format}`)
    ElMessage.success('导出成功')
  } catch (e) {
    // 全局已提示
  } finally {
    exporting.value = false
  }
}

const downloadBlob = (blob, fileName) => {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

const useWizard = computed(() => userStore.isTeacher && import.meta.env.VITE_ASSESSMENT_WIZARD !== 'false')
const handleCreate = () => {
  if (props.inClassKind && !classScope.value) return
  if (useWizard.value) {
    const selected = classScope.value
    return router.push(classEntry(wizardPath(assessmentType.value),selected?.courseId,selected?.id))
  }
  if (!papers.value || papers.value.length === 0) {
    ElMessage.warning(isHomework.value
      ? '暂无已发布的作业题卷，请先创建并发布作业题卷'
      : '暂无已发布的试卷，请先创建并发布试卷')
    return
  }
  if (!classList.value || classList.value.length === 0) {
    ElMessage.warning(`暂无教学班，请先创建教学班后再发布${assessmentLabel.value}`)
    return
  }
  Object.assign(form, {
    id: null,
    paperId: null,
    classId: classScope.value?.id || null,
    teacherId: currentUserId(userStore),
    title: '',
    description: '',
    startTime: null,
    endTime: null,
    durationMinutes: 60,
    maxScreenSwitches: 3,
    disableClipboard: false,
    status: 1,
    publishNotice: false
  })
  examStep.value = 0
  dialogVisible.value = true
}

const handleEdit = async (row) => {
  if (row.status !== 0) {
    ElMessage.warning(`已发布或已结束的${assessmentLabel.value}不能直接修改`)
    return
  }
  try {
    if (useWizard.value) await loadPapers()
    const res = await request.get(`${assessmentApi.value}/${row.id}`)
    if (res.code === '200' && res.data) {
      const data = res.data
      if (userStore.isTeacher && Number(data.classId)!==classScope.value?.id) return
      Object.assign(form, {
        id: data.id,
        paperId: data.paperId,
        classId: data.classId,
        teacherId: data.teacherId || currentUserId(userStore),
        title: data.name || '',
        description: data.description || '',
        startTime: data.startTime ? new Date(data.startTime) : null,
        endTime: data.endTime ? new Date(data.endTime) : null,
        durationMinutes: data.durationMinutes ?? 60,
        maxScreenSwitches: data.maxScreenSwitches ?? 3,
        disableClipboard: Boolean(data.disableClipboard),
        status: normalizeStatus(data.status, ENUM_TO_STATUS, 0),
        publishNotice: false
      })
      examStep.value = 0
      dialogVisible.value = true
    }
  } catch (e) {
    // 全局已提示
  }
}

const validateExamTarget = () => {
  if (classScope.value && (form.classId !== classScope.value.id || !papers.value.some(row=>row.id===form.paperId))) {
    ElMessage.warning('请核对本班和当前课程可用的题卷')
    return false
  }
  if (!form.title) {
    ElMessage.warning(`请输入${assessmentLabel.value}名称`)
    return false
  }
  if (!form.paperId) {
    ElMessage.warning(isHomework.value ? '请选择作业题卷' : '请选择试卷')
    return false
  }
  if (!form.classId) {
    ElMessage.warning('请选择教学班')
    return false
  }
  return true
}

const validateExamSchedule = () => {
  if (!form.durationMinutes) {
    ElMessage.warning(isHomework.value ? '请输入作答限时' : '请输入考试时长')
    return false
  }
  if (!form.startTime) {
    ElMessage.warning(isHomework.value ? '请选择开放时间' : '请选择开始时间')
    return false
  }
  if (isHomework.value && !form.endTime) {
    ElMessage.warning('请选择截止时间')
    return false
  }
  if (!formEndTime.value || formEndTime.value <= new Date(form.startTime)) {
    ElMessage.warning(isHomework.value ? '截止时间必须晚于开放时间' : '结束时间必须晚于开始时间')
    return false
  }
  if (!form.id && form.startTime < new Date()) {
    ElMessage.warning(`${isHomework.value ? '开放' : '开始'}时间不能早于当前时间`)
    return false
  }
  return true
}

const nextExamStep = async () => {
  if (examStep.value === 0) {
    try {
      await formRef.value.validateField(['title', 'paperId', 'classId'])
    } catch (e) {
      return
    }
    examStep.value = 1
    return
  }

  try {
    await formRef.value.validateField(isHomework.value
      ? ['durationMinutes', 'startTime', 'endTime']
      : ['durationMinutes', 'startTime'])
  } catch (e) {
    return
  }
  if (validateExamSchedule()) {
    examStep.value = 2
  }
}

// ---- 请求适配：将前端表单数据转换为 ExamRequestDTO ----
const buildRequestDTO = () => {
  const selectedPaper = papers.value.find(paper => paper.id === form.paperId)
  return {
    name: form.title,
    classId: form.classId ? Number(form.classId) : null,
    teacherId: Number(selectedPaper?.teacherId || form.teacherId || currentUserId(userStore)),
    paperId: form.paperId ? Number(form.paperId) : null,
    description: form.description || '',
    startTime: formatLocalDateTime(form.startTime),
    endTime: formatLocalDateTime(formEndTime.value),
    durationMinutes: form.durationMinutes || 60,
    maxScreenSwitches: isHomework.value ? 3 : Number(form.maxScreenSwitches ?? 3),
    disableClipboard: isHomework.value ? false : Boolean(form.disableClipboard),
    status: STATUS_TO_ENUM[form.status] || 'DRAFT',
    publishNotice: !isHomework.value && Boolean(form.publishNotice),
  }
}

const handleSubmit = async () => {
  if (submitLoading.value) return
  if (!validateExamTarget() || !validateExamSchedule()) {
    return
  }

  const data = buildRequestDTO()

  submitLoading.value = true
  try {
    let res
    if (form.id) {
      res = await request.put(`${assessmentApi.value}/${form.id}`, data)
    } else {
      res = await request.post(assessmentApi.value, data)
    }

    if (res.code === '200') {
      ElMessage.success(`${assessmentLabel.value}保存成功${data.publishNotice ? '，通知已同步发布' : ''}`)
      dialogVisible.value = false
      loadExams()
    } else {
      ElMessage.error(res.message || '保存失败')
    }
  } catch (e) {
    const errorMsg = e.response?.data?.message ||
                     e.response?.data?.msg ||
                     e.message ||
                     '保存失败'
    ElMessage.error(errorMsg)
  } finally {
    submitLoading.value = false
  }
}

const className = row => classList.value.find(item=>Number(item.id)===Number(row.classId))?.className || (row.classId ? '教学班 #' + row.classId : '未选班')
const sessionStatus = row => row.status===0 ? '未开始' : !isHomework.value && row.status===3 ? '成绩已提交'
  : isExamEnded(row) ? '已结束' : isExamStarted(row) ? '进行中' : '未开始'
const submitted = ref({})
const counting = ref({})
const countLabel = row => submitted.value[row.id] == null ? '查看人数' : submitted.value[row.id] + ' 人'
let scopeVersion = 0
async function readCount(row) {
  if (!isHomework.value || !row.id || counting.value[row.id]) return
  const version = scopeVersion
  counting.value[row.id] = true
  try {
    const {data} = requireSuccess(await request.get('/api/homework-submissions', {params:{homeworkId:row.id}}))
    if (scopeVersion !== version) return
    const students = getRecords(data).filter(item =>
      Number(item.homeworkId ?? item.examId ?? row.id) === Number(row.id) &&
      normalizeStatus(item.status,{IN_PROGRESS:0,SUBMITTED:1,PENDING_MANUAL_REVIEW:1,GRADED:2},0) >= 1)
    submitted.value[row.id] = new Set(students.map(item=>item.studentId ?? item.id)).size
  } catch {
    if (scopeVersion === version) {
      delete submitted.value[row.id]
      ElMessage.warning('提交人数未加载，请重试')
    }
  } finally {
    if (scopeVersion === version) counting.value[row.id] = false
  }
}
async function changeSession(row, action, consequence, perform, success) {
  if (mutating.value || (userStore.isTeacher && Number(row.classId)!==classScope.value?.id)) return
  const version = scopeVersion
  mutating.value = true
  try {
    const confirmed = await confirmDelete(className(row) + ' · 「' + row.title + '」。' + consequence, {
      title:action + assessmentLabel.value, confirmButtonText:action, closeOnClickModal:false,
    })
    if (!confirmed || scopeVersion !== version) return
    requireSuccess(await perform())
    if (scopeVersion !== version) return
    ElMessage.success(success)
    await loadExams()
  } catch {
    // Request failures are shown by the shared interceptor.
  } finally { mutating.value = false }
}
const handleDelete = row => changeSession(row,'确认删除','删除后该场次将不可用。', () => request.delete(assessmentApi.value+'/'+row.id),'删除成功')

const openSession = (row, path) => {
  const selected = classScope.value
  if (userStore.isTeacher && Number(row.classId) !== selected?.id) return
  router.push(classEntry(path,selected?.courseId,selected?.id))
}
const handleGrading = row => openSession(row,isHomework.value
  ? `/homework/${row.id}/submissions` : `/exams/${row.id}/grading`)

const handleSubmitResults = row => changeSession(row,'确认提交','提交后将更新考试成绩和统计结果。',
  () => request.post('/api/exams/'+row.id+'/results/submit'),'成绩已提交')
const handleResultDetails = row => openSession(row,'/exams/'+row.id+'/results')
const handleEnd = row => changeSession(row,'提前结束','学生将不能继续作答，结束后无法恢复。',
  () => request.post(assessmentApi.value+'/'+row.id+'/close'),assessmentLabel.value+'已结束')

onMounted(() => {
  if (props.inClassKind) classList.value = [context.teachingClass]
  else loadClasses()
  lifecycleRefreshTimer = setInterval(loadExams, 15000)
})

function loadScope(classId) {
  scopeVersion++
  paperRequest++
  submitted.value = {}
  counting.value = {}
  searchForm.keyword = ''
  details.value = null
  dialogVisible.value = false
  locateOnLoad = route.query.sessionId != null
  targetId.value = null
  targetUnavailable.value = false
  exams.value = []
  searchForm.classId = classId
  pagination.pageNum = 1
  if (!useWizard.value && (!userStore.isTeacher || classId)) loadPapers()
  loadExams()
}
if (props.inClassKind) loadScope(context.classId)
else useAssessmentScope(['ExamList', 'HomeworkList'], 'classId', loadScope)

onUnmounted(() => {
  scopeVersion++
  paperRequest++
  clearInterval(lifecycleRefreshTimer)
})
</script>

<style scoped>
.exam-list { gap:14px; }
.filter-panel,.table-panel,.embedded .draft-tasks { padding:0; box-shadow:none; border:none; border-radius:0; }
.filter-panel { background:transparent; }
.filter-panel .el-form { display:flex; flex-wrap:wrap; align-items:center; gap:10px; }
.filter-panel .el-input,.filter-panel .el-select { width:min(100%,270px); }
.filter-panel a { color:var(--accent); overflow-wrap:anywhere; }
.table-panel strong { color:var(--text-strong); font-weight:600; }
.table-panel small { display:block; font-size:13px; color:var(--text-subtle); }
.table-panel :deep(td.el-table__cell) { padding-block:9px; }
.table-panel :deep(.row-actions) { gap:12px; }
@media(max-width:720px) {
  .filter-panel .el-form { display:grid; grid-template-columns:minmax(0,1fr) auto; gap:6px; }
  .filter-panel .el-input,.filter-panel .el-select { width:100%; }
  .filter-panel a,.filter-panel .el-select { grid-column:1/-1; }
  .filter-panel :deep(.el-select__wrapper),.filter-panel :deep(.el-input__wrapper) { min-height:44px; font-size:16px; }
  .el-button { min-height:44px; padding-inline:7px; }
  .publication-actions { width:100%; justify-content:space-between; }
}
.embedded {min-width:0}
.class-publication,.publication-actions {display:flex;flex-wrap:wrap;align-items:center;gap:10px}
.class-publication {justify-content:space-between}
.class-publication h2 {font-size:var(--text-xl);color:var(--text-strong);margin:0}

.publication-actions .el-button {margin:0}
:deep(.el-table .work-target td.el-table__cell) {
  background: var(--surface-accent) !important;
  color: var(--accent);
  font-weight: 600;
}
:deep(.work-target td:first-child) {box-shadow:inset 4px 0 var(--accent)}
.wizard-dialog {
  display: flex;
  gap: var(--space-6);
  min-height: 300px;
}

.wizard-steps {
  flex: 0 0 170px;
  padding: var(--space-2) var(--space-2) var(--space-2) 0;
  border-right: 1px solid var(--line-subtle);
}

.wizard-content {
  flex: 1;
  min-width: 0;
}

.wizard-mobile-step {
  display: none;
  margin: 0 0 var(--space-3);
  color: var(--text-subtle);
  font-size: var(--text-sm);
}

.field-hint {
  margin: 0 0 0 var(--space-3);
  font-size: var(--text-sm);
}

.notice-option {
  display: flex;
  flex-direction: column;
  color: var(--text-subtle);
  line-height: 1.5;
}

@media (max-width: 720px) {
  .embedded {padding-bottom:64px}
  .embedded .el-pagination {padding-right:64px}
  .wizard-dialog {
    min-height: 0;
  }

  .wizard-steps {
    display: none;
  }

  .wizard-mobile-step {
    display: block;
  }

  .field-hint {
    margin: var(--space-1) 0 0;
  }
}
</style>
