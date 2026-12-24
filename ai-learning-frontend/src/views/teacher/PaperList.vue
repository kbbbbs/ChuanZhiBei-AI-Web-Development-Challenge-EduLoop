<template>
  <div class="paper-list workspace-page">
    <PageHeader :title="paperLabel + '管理'">
      <template #actions>
        <el-dropdown trigger="click" placement="bottom-end">
          <el-button :loading="exporting">更多<el-icon><ArrowDown /></el-icon></el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item @click="importDialogVisible = true">导入</el-dropdown-item>
              <el-dropdown-item :disabled="exporting" @click="handleExport('xlsx')">导出 Excel</el-dropdown-item>
              <el-dropdown-item :disabled="exporting" @click="handleExport('csv')">导出 CSV</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button type="primary" @click="handleCreate">创建{{ paperLabel }}</el-button>
      </template>
    </PageHeader>

    <AssessmentTabs v-if="userStore.isAdmin" />
    <section class="filter-panel" :aria-label="`筛选${paperLabel}`">
      <el-form :model="searchForm" @submit.prevent="handleSearch">
        <el-form-item label="课程">
          <el-select v-model="searchForm.courseId" aria-label="课程" placeholder="全部课程" clearable>
            <el-option v-for="course in courses" :key="course.id" :label="course.title" :value="course.id" />
          </el-select>
        </el-form-item>
        <el-form-item :label="`${paperLabel}名称`">
          <el-input v-model="searchForm.keyword" :aria-label="`${paperLabel}名称`" :placeholder="`请输入${paperLabel}名称`" clearable />
        </el-form-item>
        <div class="filter-actions">
          <el-button plain type="primary" native-type="submit">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </div>
      </el-form>
    </section>

    <ErrorNotice
      v-if="loadFailed"
      :title="`${paperLabel}列表未加载`"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadPapers"
    />

    <section v-else class="table-panel" :aria-label="`${paperLabel}列表`">
      <el-table :data="papers" row-key="id" v-loading="loading">
        <el-table-column prop="title" :label="`${paperLabel}名称`" min-width="124">
          <template #default="{ row }">
            <span class="paper-name">{{ row.title }}</span>
            <small class="paper-meta">
              <span>#{{ row.id }}<template v-if="row.sourcePaperId"> · 源自 #{{ row.sourcePaperId }}</template></span>
              <span v-if="row.courseId">{{ courseTitle(row.courseId) }}</span>
            </small>
            <small v-if="narrow" class="paper-meta">
              <span>{{ row.totalScore }} 分</span>
              <span>{{ row.duration }} 分钟</span>
              <span :class="stateClass(row)" :title="row.snapshotMessage">{{ stateLabel(row) }}</span>
            </small>
            <TeacherOwner v-if="narrow && userStore.isAdmin" :row="row" inline />
          </template>
        </el-table-column>
        <el-table-column v-if="userStore.isAdmin && !narrow" label="所属教师" width="98">
          <template #default="{ row }"><TeacherOwner :row="row" /></template>
        </el-table-column>
        <el-table-column v-if="!narrow" prop="totalScore" label="总分" width="68" align="right" />
        <el-table-column v-if="!narrow" prop="duration" label="时长" width="92" align="right">
          <template #default="{ row }">{{ row.duration }} 分钟</template>
        </el-table-column>
        <el-table-column v-if="!narrow" label="状态" width="78" align="center">
          <template #default="{ row }">
            <span :class="stateClass(row)" :title="row.snapshotMessage">{{ stateLabel(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" :width="narrow ? 72 : 218" align="right">
          <template #default="{ row }">
            <RowActions :label="row.title || `${paperLabel} ${row.id}`">
              <template v-if="editable(row)">
                <el-button :link="!narrow" :type="narrow ? 'default' : 'primary'" @click="handleEdit(row)">编辑</el-button>
                <el-button :link="!narrow" type="primary" :disabled="submitLoading" @click="handleEnable(row)">启用</el-button>
              </template>
              <el-button v-else :link="!narrow" type="primary" @click="viewPaper(row)">查看</el-button>
              <el-button v-if="row.snapshotStatus !== 'REVIEW_REQUIRED' && row.status !== 2" :link="!narrow" :type="narrow ? 'default' : 'primary'" :disabled="copying" @click="handleCopy(row)">另存新版</el-button>
              <el-button v-if="row.snapshotStatus === 'FROZEN'" :link="!narrow" :type="narrow ? 'default' : 'primary'" :disabled="exporting" @click="handleExport('xlsx', row)">导出本卷</el-button>
              <el-button v-if="editable(row)" :link="!narrow" type="danger" :disabled="deleteLoading" @click="handleDelete(row)">删除</el-button>
            </RowActions>
          </template>
        </el-table-column>
        <template #empty>
          <AppEmpty v-if="!loading && !scopeBlocked" :description="emptyText">
            <el-button v-if="appliedKeyword" @click="clearKeyword">清除关键词</el-button>
          </AppEmpty>
        </template>
      </el-table>

      <el-pagination
        v-if="pagination.total > pagination.pageSize || pagination.pageSize !== 10"
        v-model:current-page="pagination.pageNum"
        v-model:page-size="pagination.pageSize"
        :total="pagination.total"
        :page-sizes="[5, 10, 20, 50]"
        :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
        :pager-count="narrow ? 5 : 7"
        @current-change="loadPapers"
        @size-change="handleSizeChange"
      />
    </section>

    <!-- Form Dialog -->
    <el-dialog v-model="viewOpen" :title="paperLabel+' #'+(viewed?.id || '')" width="min(680px,96vw)">
      <template v-if="viewed">
        <h3>{{ viewed.name }}</h3>
        <p>{{ viewed.description }}</p>
        <p v-if="viewed.snapshotStatus==='REVIEW_REQUIRED'" role="alert">{{ viewed.snapshotMessage || '原卷内容待核对，暂不可复用。' }}</p>
        <ol v-else class="paper-snapshot">
          <li v-for="item in viewed.paperQuestions" :key="item.id">{{ item.questionContent }} <strong>（{{ item.score }} 分）</strong></li>
        </ol>
      </template>
    </el-dialog>
    <el-dialog v-model="dialogVisible" :title="form.id ? `编辑${paperLabel}` : `创建${paperLabel}`" width="980px"
      :show-close="!submitLoading" :close-on-click-modal="!submitLoading" :close-on-press-escape="!submitLoading">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="110px">
        <div class="wizard-dialog">
          <div class="wizard-steps">
            <el-steps direction="vertical" :active="paperStep" finish-status="success">
              <el-step title="基本信息" :description="`课程与${paperLabel}设置`" />
              <el-step title="选择题目" description="从题库组卷" />
              <el-step title="确认保存" description="检查后提交" />
            </el-steps>
          </div>

          <div class="wizard-content">
            <p class="wizard-mobile-step">第 {{ paperStep + 1 }} / 3 步</p>
            <template v-if="paperStep === 0">
              <el-form-item :label="`${paperLabel}名称`" prop="title">
                <el-input v-model="form.title" />
              </el-form-item>
              <el-form-item label="课程" prop="courseId">
                <el-select v-model="form.courseId" placeholder="请选择课程" @change="handleCourseChange">
                  <el-option v-for="course in courses" :key="course.id" :label="course.title" :value="course.id" />
                </el-select>
              </el-form-item>
              <el-form-item :label="`${paperLabel}说明`">
                <el-input v-model="form.description" type="textarea" :rows="2" />
              </el-form-item>
              <el-form-item :label="isHomeworkPaper ? '作答限时(分)' : '考试时长(分)'">
                <el-input-number v-model="form.duration" :min="10" />
              </el-form-item>
              <el-form-item label="状态">
                <el-radio-group v-model="form.status">
                  <el-radio :value="0">草稿</el-radio>
                  <el-radio :value="1">启用</el-radio>
                </el-radio-group>
              </el-form-item>
            </template>

            <template v-else-if="paperStep === 1">
              <div class="question-pool">
                <div class="pool-side">
                  <div class="pool-title">题库</div>
                  <el-select v-model="questionTypeFilter" placeholder="筛选题型" aria-label="筛选题型" class="question-filter">
                    <el-option label="全部" value="" />
                    <el-option label="单选题" value="single_choice" />
                    <el-option label="多选题" value="multiple_choice" />
                    <el-option label="判断题" value="true_false" />
                    <el-option label="填空题" value="fill_blank" />
                    <el-option label="简答题" value="short_answer" />
                    <el-option label="文件上传题" value="file_upload" />
                  </el-select>
                  <el-table :data="filteredQuestions" size="small" :max-height="narrow ? 190 : 300" @row-click="addQuestionToPaper">
                    <el-table-column prop="questionText" label="题目" min-width="180" show-overflow-tooltip />
                    <el-table-column label="类型" width="80">
                      <template #default="{ row }">
                        {{ getTypeShort(row.questionType) }}
                      </template>
                    </el-table-column>
                    <template #empty>
                      <AppEmpty description="请先选择课程或题库为空" />
                    </template>
                  </el-table>
                </div>

                <div class="pool-side">
                  <div class="pool-title">
                    已选 {{ form.selectedQuestions.length }} 题 · {{ totalScore }} 分
                    <el-button size="small" :disabled="!form.courseId" @click="openCustomQuestionDialog">
                      添加自定义题目
                    </el-button>
                  </div>
                  <el-table :data="form.selectedQuestions" size="small" :max-height="narrow ? 240 : 350">
                    <el-table-column label="题目" min-width="88">
                      <template #default="{ row }">
                        <span class="selected-question">{{ row.questionText }}</span>
                        <small class="paper-meta">{{ getTypeShort(row.questionType) }}</small>
                        <div v-if="narrow" class="mobile-score">
                          <label>分值
                            <el-input-number v-model="row.score" :min="0.01" :precision="2" :step="1" controls-position="right" />
                          </label>
                          <el-button link type="danger" @click="removeQuestion(row)">移除</el-button>
                        </div>
                      </template>
                    </el-table-column>
                    <el-table-column v-if="!narrow" label="分值" width="132">
                      <template #default="{ row }">
                        <el-input-number v-model="row.score" aria-label="分值" :min="0.01" :precision="2" :step="1" controls-position="right" />
                      </template>
                    </el-table-column>
                    <el-table-column v-if="!narrow" label="操作" width="68">
                      <template #default="{ row }">
                        <el-button size="small" type="danger" @click="removeQuestion(row)">移除</el-button>
                      </template>
                    </el-table-column>
                    <template #empty>
                      <AppEmpty :description="`点击题库中的题目添加到${paperLabel}`" />
                    </template>
                  </el-table>
                </div>
              </div>
            </template>

            <template v-else>
              <el-descriptions :column="narrow ? 1 : 2" border>
                <el-descriptions-item :label="`${paperLabel}名称`">{{ form.title || '-' }}</el-descriptions-item>
                <el-descriptions-item label="课程">{{ selectedCourseTitle }}</el-descriptions-item>
                <el-descriptions-item label="时长">{{ form.duration }} 分钟</el-descriptions-item>
                <el-descriptions-item label="状态">{{ form.status === 1 ? '启用' : '草稿' }}</el-descriptions-item>
                <el-descriptions-item label="题目数量">{{ form.selectedQuestions.length }}</el-descriptions-item>
                <el-descriptions-item label="总分">{{ totalScore }}</el-descriptions-item>
                <el-descriptions-item :label="`${paperLabel}说明`" :span="2">{{ form.description || '-' }}</el-descriptions-item>
              </el-descriptions>
            </template>
          </div>
        </div>
      </el-form>
      <template #footer>
        <el-button :disabled="submitLoading" @click="dialogVisible = false">取消</el-button>
        <el-button v-if="paperStep > 0" :disabled="submitLoading" @click="paperStep -= 1">上一步</el-button>
        <el-button v-if="paperStep < 2" type="primary" @click="nextPaperStep">下一步</el-button>
        <el-button v-else type="primary" :loading="submitLoading" @click="handleSubmit">{{ form.status === 1 ? '保存并启用' : '保存' }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="customQuestionDialogVisible" title="添加自定义题目" width="760px" append-to-body>
      <el-form ref="customQuestionFormRef" :model="customQuestion" :rules="customQuestionRules" label-position="top">
        <el-form-item label="题目类型" prop="questionType">
          <el-select v-model="customQuestion.questionType" @change="handleCustomQuestionTypeChange">
            <el-option label="单选题" value="single_choice" />
            <el-option label="多选题" value="multiple_choice" />
            <el-option label="判断题" value="true_false" />
            <el-option label="填空题" value="fill_blank" />
            <el-option label="简答题" value="short_answer" />
            <el-option label="文件上传题" value="file_upload" />
          </el-select>
        </el-form-item>
        <el-form-item label="题目内容" prop="questionText">
          <el-input v-model="customQuestion.questionText" type="textarea" :rows="3" />
        </el-form-item>
        <el-form-item v-if="hasCustomQuestionOptions" label="选项">
          <div v-for="(option, index) in customQuestion.options" :key="index" class="option-row">
            <el-input v-model="option.text" :placeholder="`选项${String.fromCharCode(65 + index)}`" />
            <el-button size="small" type="danger" @click="removeCustomQuestionOption(index)">删除</el-button>
          </div>
          <el-button size="small" @click="addCustomQuestionOption">添加选项</el-button>
        </el-form-item>
        <el-form-item v-if="['single_choice', 'true_false'].includes(customQuestion.questionType)" label="正确答案" prop="correctAnswer" required>
          <el-select v-model="customQuestion.correctAnswer" placeholder="请选择正确答案">
            <el-option v-for="(option, index) in customQuestion.options" :key="index" :label="option.text" :value="index" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="customQuestion.questionType === 'multiple_choice'" label="正确答案" prop="correctAnswers" required>
          <el-checkbox-group v-model="customQuestion.correctAnswers">
            <el-checkbox v-for="(option, index) in customQuestion.options" :key="index" :value="index">{{ option.text }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item v-if="customQuestion.questionType === 'fill_blank'" label="正确答案" prop="referenceAnswer" required>
          <el-input v-model="customQuestion.referenceAnswer" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item v-if="customQuestion.questionType === 'short_answer'" label="参考答案">
          <el-input v-model="customQuestion.referenceAnswer" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="知识点">
          <el-input v-model="customQuestion.knowledgePoint" />
        </el-form-item>
        <el-form-item label="解析">
          <el-input v-model="customQuestion.explanation" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="难度" prop="difficulty">
          <el-select v-model="customQuestion.difficulty">
            <el-option label="简单" value="easy" />
            <el-option label="中等" value="medium" />
            <el-option label="困难" value="hard" />
          </el-select>
        </el-form-item>
        <el-form-item label="本卷分值" prop="score">
          <el-input-number v-model="customQuestion.score" :min="0.01" :precision="2" :step="1" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="customQuestionDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="addCustomQuestionToPaper">添加到{{ paperLabel }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="confirmationOpen" :title="confirmation?.enable ? '启用' + paperLabel : '组卷检查'"
      width="480px" append-to-body :close-on-click-modal="false" :show-close="!submitLoading" :close-on-press-escape="!submitLoading">
      <div v-if="confirmation?.enable" class="enable-summary">
        <strong>{{ confirmation.title }}<template v-if="confirmation.id"> #{{ confirmation.id }}</template></strong>
        <p>{{ courseTitle(confirmation.courseId) }} · {{ confirmation.score }} 分</p>
        <p>启用后，题目和分值将固定。如需修改，请另存新版。</p>
      </div>
      <ul v-if="confirmation?.warnings.length" class="preflight-warning-list">
        <li v-for="(warning, i) in confirmation.warnings" :key="i">{{ formatPreflightWarning(warning) }}</li>
      </ul>
      <template #footer>
        <el-button :disabled="submitLoading" @click="confirmationOpen = false">{{ confirmation?.enable ? '取消' : '返回修改' }}</el-button>
        <el-button :type="confirmation?.enable ? 'primary' : 'warning'" :loading="submitLoading" @click="confirmPaper">
          {{ confirmation?.enable ? '确认启用' : '忽略问题并保存' }}
        </el-button>
      </template>
    </el-dialog>

    <ImportDialog
      :key="importType"
      v-model="importDialogVisible"
      :type="importType"
      :title="`${paperLabel}导入`"
      :courses="courses"
      @imported="loadPapers"
    />
  </div>
</template>

<script setup>
import TeacherOwner from '@/components/teaching/TeacherOwner.vue'
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { ArrowDown } from '@element-plus/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import { useConfirm } from '@/composables/useConfirm'
import AppEmpty from '@/components/AppEmpty.vue'
import ImportDialog from '@/components/ImportDialog.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import AssessmentTabs from '@/components/teaching/AssessmentTabs.vue'
import { useAssessmentScope } from '@/composables/useAssessmentScope'
import { readTeachingPages } from '@/composables/teachingContext'
import RowActions from '@/components/ui/RowActions.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { useNarrowScreen } from '@/composables/useNarrowScreen'
import { exportImportData } from '@/api/imports'
import { getCourses } from '@/utils/course'
import { currentUserId, enumName, getRecords, getTotal, normalizeStatus, paginateRecords, requireSuccess, scopedTeacherParams } from '@/utils/apiHelpers'
import request from '@/utils/request'

const userStore = useUserStore()
const route = useRoute()
const router = useRouter()
const { confirmDelete } = useConfirm()
const formRef = ref(null)
const customQuestionFormRef = ref(null)
const narrow = useNarrowScreen()

const { loading, loadFailed, guarded, reset } = useGuardedLoad(() => {
  papers.value = []
  pagination.total = 0
})
const submitLoading = ref(false)
const deleteLoading = ref(false)
const exporting = ref(false)
const papers = ref([])
const courses = ref([])
const questionBank = ref([])
const questionTypeFilter = ref('')

const searchForm = reactive({
  keyword: '',
  courseId: null
})

const pagination = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const dialogVisible = ref(false)
const importDialogVisible = ref(false)
const paperStep = ref(0)
const customQuestionDialogVisible = ref(false)
const confirmationOpen = ref(false)
const confirmation = ref(null)
const appliedKeyword = ref('')
const scopeBlocked = ref(false)
let scopeVersion = 0
let detailRequest = 0
let bankRequest = 0
let customQuestionSequence = 0

const isHomeworkPaper = computed(() => route.meta.assessmentType === 'HOMEWORK')
const paperLabel = computed(() => isHomeworkPaper.value ? '作业卷' : '考试卷')
const importType = computed(() => isHomeworkPaper.value ? 'homework-papers' : 'papers')
const paperApi = computed(() => isHomeworkPaper.value ? '/api/homework-papers' : '/api/papers')
const emptyText = computed(() => appliedKeyword.value
  ? '没有符合筛选条件的' + paperLabel.value
  : (searchForm.courseId ? '本课程暂无' : '暂无') + paperLabel.value)
const courseTitle = id => courses.value.find(course => course.id === id)?.title || (id ? '课程 #' + id : '未关联课程')
const editable = row => row.status === 0 && !['FROZEN', 'REVIEW_REQUIRED'].includes(row.snapshotStatus)
const stateLabel = row => row.snapshotStatus === 'REVIEW_REQUIRED' ? '待核对'
  : row.status === 2 ? '已归档' : editable(row) ? '草稿' : '启用'
const stateClass = row => row.snapshotStatus === 'REVIEW_REQUIRED' ? 'needs-review'
  : row.status === 1 ? 'enabled' : 'inactive'

const form = reactive({
  id: null,
  courseId: null,
  teacherId: currentUserId(userStore),
  title: '',
  description: '',
  duration: 60,
  totalScore: 0,
  status: 0,
  selectedQuestions: []
})

const customQuestion = reactive({
  questionType: 'single_choice',
  questionText: '',
  options: [{ text: '' }, { text: '' }],
  correctAnswer: null,
  correctAnswers: [],
  referenceAnswer: '',
  knowledgePoint: '',
  explanation: '',
  difficulty: 'medium',
  score: 5
})

const rules = {
  title: [{ required: true, message: '请输入名称', trigger: 'blur' }],
  courseId: [{ required: true, message: '请选择课程', trigger: 'change' }]
}

const customQuestionRules = {
  questionType: [{ required: true, message: '请选择题目类型', trigger: 'change' }],
  questionText: [{ required: true, message: '请输入题目内容', trigger: 'blur' }],
  difficulty: [{ required: true, message: '请选择难度', trigger: 'change' }],
  score: [{ required: true, message: '请输入本卷分值', trigger: 'blur' }]
}

// ---- 类型映射 ----
const TYPE_TO_ENUM = {
  single_choice: 'SINGLE_CHOICE',
  multiple_choice: 'MULTIPLE_CHOICE',
  true_false: 'TRUE_FALSE',
  fill_blank: 'FILL_BLANK',
  short_answer: 'SHORT_ANSWER',
  file_upload: 'FILE_UPLOAD'
}
const ENUM_TO_TYPE = Object.fromEntries(
  Object.entries(TYPE_TO_ENUM).map(([k, v]) => [v, k])
)

const DIFFICULTY_TO_ENUM = {
  easy: 'EASY',
  medium: 'MEDIUM',
  hard: 'HARD'
}

// ---- 状态映射 ----
const STATUS_TO_ENUM = { 0: 'DRAFT', 1: 'PUBLISHED' }
const ENUM_TO_STATUS = { DRAFT: 0, PUBLISHED: 1, ARCHIVED: 2 }

const filteredQuestions = computed(() => {
  if (!questionTypeFilter.value) return questionBank.value
  return questionBank.value.filter(q => q.questionType === questionTypeFilter.value)
})

const hasCustomQuestionOptions = computed(() => ['single_choice', 'multiple_choice', 'true_false'].includes(customQuestion.questionType))

const totalScore = computed(() => {
  return form.selectedQuestions.reduce((sum, q) => sum + (Number(q.score) || 0), 0)
})

const selectedCourseTitle = computed(() => {
  return courses.value.find(course => course.id === form.courseId)?.title || '-'
})

const getTypeShort = (type) => {
  const map = {
    single_choice: '单选',
    multiple_choice: '多选',
    true_false: '判断',
    fill_blank: '填空',
    short_answer: '简答',
    file_upload: '文件'
  }
  return map[type] || type || '-'
}

// ---- 响应适配：将后端 PaperResponseDTO 映射为前端表格行 ----
const mapPaperForDisplay = (p) => ({
  id: p.id,
  sourcePaperId: p.sourcePaperId,
  snapshotStatus: p.snapshotStatus,
  snapshotMessage: p.snapshotMessage,
  title: p.name || p.title || '',
  totalScore: p.totalScore,
  duration: p.durationMinutes ?? p.duration ?? 0,
  status: normalizeStatus(p.status, ENUM_TO_STATUS, 0),
  teacherId: p.teacherId,
  teacherName: p.teacherName,
  courseId: p.courseId
})

// ---- 响应适配：将后端 QuestionResponseDTO 映射为题库行 ----
const mapQuestionForBank = (q) => ({
  id: q.id,
  questionText: q.content || q.title || '',
  questionType: ENUM_TO_TYPE[enumName(q.type)] || 'short_answer'
})

// ---- 数据加载 ----
const loadPapers = () => guarded(async (isCurrent) => {
  if (scopeBlocked.value || (userStore.isTeacher && route.query.courseId != null && !searchForm.courseId)) return
  const params = scopedTeacherParams(userStore)
  if (searchForm.keyword && searchForm.keyword.trim()) {
    params.keyword = searchForm.keyword.trim()
  }
  if (searchForm.courseId) {
    params.courseId = searchForm.courseId
  }
  const res = requireSuccess(await request.get(paperApi.value, { params }))
  if (!isCurrent()) return
  const records = getRecords(res.data).map(mapPaperForDisplay)
  appliedKeyword.value = params.keyword || ''
  pagination.total = getTotal(records)
  pagination.pageNum = Math.min(pagination.pageNum, Math.max(1, Math.ceil(pagination.total / pagination.pageSize)))
  papers.value = paginateRecords(records, pagination.pageNum, pagination.pageSize)
})

const handleSearch = () => {
  if (userStore.isTeacher && String(searchForm.courseId || '') !== (route.query.courseId || '')) {
    return router.replace({query:{courseId:searchForm.courseId || undefined}})
  }
  pagination.pageNum = 1
  loadPapers()
}

const handleSizeChange = () => {
  pagination.pageNum = 1
  loadPapers()
}

const handleReset = () => {
  searchForm.courseId = null
  clearKeyword()
}

const clearKeyword = () => {
  searchForm.keyword = ''
  handleSearch()
}

const loadCourses = async () => {
  try {
    courses.value = await readTeachingPages(getCourses, scopedTeacherParams(userStore))
  } catch (e) {
    courses.value = []
  }
}

const handleExport = async (format, row) => {
  if (exporting.value || scopeBlocked.value) return
  const scope = scopeVersion
  exporting.value = true
  try {
    const params = scopedTeacherParams(userStore, { format })
    if (searchForm.keyword && searchForm.keyword.trim()) {
      params.keyword = searchForm.keyword.trim()
    }
    if (searchForm.courseId) {
      params.courseId = searchForm.courseId
    }
    if (row) Object.assign(params, {paperId:row.id,courseId:row.courseId,keyword:undefined})
    const blob = await exportImportData(importType.value, params)
    if (scope !== scopeVersion) return
    downloadBlob(blob, `${paperLabel.value}_${new Date().toISOString().slice(0, 10)}.${format}`)
    ElMessage.success('导出成功')
  } catch (e) {
    if (scope === scopeVersion) ElMessage.error('导出失败，请稍后重试')
  } finally {
    if (scope === scopeVersion) exporting.value = false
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

const handleCourseChange = async (courseId, resetSelected = true) => {
  const current = ++bankRequest
  questionBank.value = []
  if (resetSelected) {
    form.selectedQuestions = []
    questionTypeFilter.value = ''
  }
  if (!courseId) return
  try {
    const res = await request.get('/api/questions', {
      params: { courseId, page: 0, size: 200 }
    })
    if (current !== bankRequest) return
    if (res.code === '200' && res.data) {
      const pageData = res.data
      questionBank.value = getRecords(pageData).map(mapQuestionForBank)
      const questionsById = new Map(questionBank.value.map(question => [question.id, question]))
      form.selectedQuestions.forEach(question => {
        const bankQuestion = questionsById.get(question.id)
        if (bankQuestion && !question.sourcePaperQuestionId) {
          question.questionText = bankQuestion.questionText
          question.questionType = bankQuestion.questionType
        }
      })
    }
  } catch (e) {
    // The previous course's questions were cleared before this request.
  }
}

const addQuestionToPaper = (row) => {
  if (!form.selectedQuestions.find(q => q.id === row.id)) {
    form.selectedQuestions.push({
      ...row,
      selectionKey: `question-${row.id}`,
      score: null
    })
  }
}

const removeQuestion = (row) => {
  const idx = form.selectedQuestions.findIndex(q => q.selectionKey === row.selectionKey)
  if (idx > -1) {
    form.selectedQuestions.splice(idx, 1)
  }
}

const resetCustomQuestion = () => {
  Object.assign(customQuestion, {
    questionType: 'single_choice',
    questionText: '',
    options: [{ text: '' }, { text: '' }],
    correctAnswer: null,
    correctAnswers: [],
    referenceAnswer: '',
    knowledgePoint: '',
    explanation: '',
    difficulty: 'medium',
    score: 5
  })
  customQuestionFormRef.value?.clearValidate()
}

const openCustomQuestionDialog = () => {
  resetCustomQuestion()
  customQuestionDialogVisible.value = true
}

const handleCustomQuestionTypeChange = () => {
  if (customQuestion.questionType === 'true_false') {
    customQuestion.options = [{ text: '正确' }, { text: '错误' }]
  } else if (['single_choice', 'multiple_choice'].includes(customQuestion.questionType)) {
    customQuestion.options = [{ text: '' }, { text: '' }]
  } else {
    customQuestion.options = []
  }
  customQuestion.correctAnswer = null
  customQuestion.correctAnswers = []
}

const addCustomQuestionOption = () => {
  customQuestion.options.push({ text: '' })
}

const removeCustomQuestionOption = (index) => {
  customQuestion.options.splice(index, 1)
}

const buildInlineQuestion = () => {
  const type = customQuestion.questionType
  const options = hasCustomQuestionOptions.value
    ? customQuestion.options
      .filter(option => option.text?.trim())
      .map((option, index) => ({
        optionKey: String.fromCharCode(65 + index),
        optionContent: option.text.trim(),
        sortOrder: index + 1
      }))
    : []

  let answers
  if (type === 'single_choice' || type === 'true_false') {
    if (customQuestion.correctAnswer === null || customQuestion.correctAnswer === undefined) {
      return null
    }
    answers = [{
      answerContent: String.fromCharCode(65 + customQuestion.correctAnswer),
      sortOrder: 1
    }]
  } else if (type === 'multiple_choice') {
    if (customQuestion.correctAnswers.length < 2) {
      return null
    }
    answers = customQuestion.correctAnswers.map((index, answerIndex) => ({
      answerContent: String.fromCharCode(65 + index),
      sortOrder: answerIndex + 1
    }))
  } else if (type === 'fill_blank') {
    if (!customQuestion.referenceAnswer.trim()) {
      return null
    }
    answers = [{
      answerContent: customQuestion.referenceAnswer.trim(),
      sortOrder: 1
    }]
  } else if (type === 'short_answer') {
    answers = [{
      answerContent: customQuestion.referenceAnswer.trim() || '暂无参考答案',
      sortOrder: 1
    }]
  } else {
    answers = []
  }

  if (hasCustomQuestionOptions.value && options.length < 2) {
    return null
  }

  return {
    type: TYPE_TO_ENUM[type],
    content: customQuestion.questionText.trim(),
    difficulty: DIFFICULTY_TO_ENUM[customQuestion.difficulty],
    knowledgePoint: customQuestion.knowledgePoint.trim(),
    analysis: customQuestion.explanation.trim(),
    status: 'ACTIVE',
    options,
    answers
  }
}

const addCustomQuestionToPaper = async () => {
  try {
    await customQuestionFormRef.value.validate()
  } catch (e) {
    return
  }

  const inlineQuestion = buildInlineQuestion()
  if (!inlineQuestion) {
    ElMessage.warning('请补全题目必填信息')
    return
  }

  customQuestionSequence += 1
  form.selectedQuestions.push({
    selectionKey: `custom-${customQuestionSequence}`,
    questionText: customQuestion.questionText.trim(),
    questionType: customQuestion.questionType,
    score: Number(customQuestion.score),
    inlineQuestion
  })
  customQuestionDialogVisible.value = false
}

const handleCreate = async () => {
  const current = ++detailRequest
  if (!courses.value || courses.value.length === 0) {
    await loadCourses()
  }
  if (current !== detailRequest) return
  if (!courses.value || courses.value.length === 0) {
    ElMessage.warning(`暂无课程数据，请先创建课程后再来创建${paperLabel.value}`)
    return
  }
  Object.assign(form, {
    id: null,
    courseId: searchForm.courseId,
    teacherId: currentUserId(userStore),
    title: '',
    description: '',
    duration: 60,
    totalScore: 0,
    status: 0,
    selectedQuestions: []
  })
  await handleCourseChange(form.courseId)
  if (current !== detailRequest) return
  paperStep.value = 0
  dialogVisible.value = true
}

const handleEdit = async (row, copied = null) => {
  if (!editable(row)) {
    ElMessage.warning(`已启用${paperLabel.value}不能直接修改，请另存新版`)
    return
  }
  const current = ++detailRequest
  try {
    const res = copied ? {code:'200',data:copied} : await request.get(`${paperApi.value}/${row.id}`)
    if (current !== detailRequest) return
    if (res.code === '200' && res.data) {
      const data = res.data
      if (!editable(mapPaperForDisplay(data))) {
        ElMessage.warning('该卷已不可编辑，请重新查看')
        loadPapers()
        return
      }
      Object.assign(form, {
        id: data.id,
        courseId: data.courseId,
        teacherId: data.teacherId || currentUserId(userStore),
        title: data.name || '',
        description: data.description || '',
        duration: data.durationMinutes ?? 60,
        totalScore: data.totalScore ?? 0,
        status: normalizeStatus(data.status, ENUM_TO_STATUS, 0),
        selectedQuestions: (data.paperQuestions || []).map(pq => ({
          id: pq.questionId,
          selectionKey: `question-${pq.questionId}`,
          paperQuestionId: pq.id,
          sourcePaperQuestionId: pq.sourcePaperQuestionId,
          requiredAnswer: pq.requiredAnswer,
          questionText: pq.questionContent || '',
          questionType: ENUM_TO_TYPE[enumName(pq.questionType)] || '',
          score: pq.score
        }))
      })
      questionTypeFilter.value = ''
      await handleCourseChange(data.courseId, false)
      if (current !== detailRequest) return
      paperStep.value = 0
      dialogVisible.value = true
    }
  } catch (e) {
    // 全局已提示
  }
}

const validatePaperBasics = () => {
  if (!form.title) {
    ElMessage.warning(`请输入${paperLabel.value}名称`)
    return false
  }
  if (!form.courseId) {
    ElMessage.warning('请选择课程')
    return false
  }
  return true
}

const nextPaperStep = async () => {
  if (paperStep.value === 0) {
    try {
      await formRef.value.validateField(['title', 'courseId'])
    } catch (e) {
      return
    }
    paperStep.value = 1
    return
  }

  if (form.selectedQuestions.length === 0) {
    ElMessage.warning('请至少选择一道题目')
    return
  }
  paperStep.value = 2
}

const validateComposition = () => {
  if (form.selectedQuestions.length === 0) {
    ElMessage.warning('请至少选择一道题目')
    return false
  }
  if (form.selectedQuestions.some(question => !Number.isFinite(Number(question.score)) || Number(question.score) <= 0)) {
    ElMessage.warning('请为每道题设置大于 0 的分值')
    return false
  }
  return true
}

// ---- 请求适配：将前端表单数据转换为 PaperRequestDTO ----
const buildRequestDTO = (ignoreWarnings = false) => {
  const selectedCourse = courses.value.find(course => course.id === form.courseId)
  return {
    name: form.title,
    courseId: form.courseId ? Number(form.courseId) : null,
    teacherId: Number(selectedCourse?.teacherId || form.teacherId || currentUserId(userStore)),
    description: form.description || '',
    durationMinutes: form.duration,
    status: STATUS_TO_ENUM[form.status] || 'DRAFT',
    ignoreWarnings,
    questions: form.selectedQuestions.map((question, index) => ({
      ...(question.inlineQuestion ? { inlineQuestion: question.inlineQuestion } : { questionId: question.id }),
      sourcePaperQuestionId: question.sourcePaperQuestionId || undefined,
      sortOrder: index + 1,
      score: Number(question.score),
      requiredAnswer: question.requiredAnswer ?? true
    }))
  }
}

const extractPreflightWarnings = (payload) => {
  const diagnostics = payload?.data || payload || {}
  const warnings = diagnostics.warnings || diagnostics.warningCodes || []
  if (warnings.length > 0) {
    return { warnings, diagnostics }
  }

  const derivedWarnings = []
  if (diagnostics.totalScore !== undefined && Number(diagnostics.totalScore) !== 100) {
    derivedWarnings.push({ code: 'TOTAL_NOT_100', totalScore: diagnostics.totalScore })
  }
  if (Array.isArray(diagnostics.missingTypes) && diagnostics.missingTypes.length > 0) {
    derivedWarnings.push({ code: 'MISSING_TYPES', missingTypes: diagnostics.missingTypes })
  }
  return { warnings: derivedWarnings, diagnostics }
}

const formatPreflightWarning = (warning) => {
  if (typeof warning === 'object' && warning.message) return warning.message
  const code = typeof warning === 'string' ? warning : warning.code
  if (code === 'TOTAL_NOT_100') {
    const score = warning.totalScore ?? confirmation.value?.diagnostics?.totalScore ?? totalScore.value
    return `${paperLabel.value}总分为 ${score} 分，不是 100 分`
  }
  if (code === 'MISSING_TYPES') {
    const missingTypes = warning.missingTypes || confirmation.value?.diagnostics?.missingTypes || []
    const labels = missingTypes.map(type => getTypeShort(ENUM_TO_TYPE[enumName(type)] || type))
    return `缺少题型：${labels.join('、') || '未指定'}`
  }
  return String(code || '存在需要确认的组卷问题')
}

function showConfirmation(details) {
  confirmation.value = details
  confirmationOpen.value = true
}

function handleEnable(row) {
  if (!editable(row) || submitLoading.value) return
  showConfirmation({
    api: paperApi.value, id: row.id, title: row.title, courseId: row.courseId,
    score: row.totalScore, enable: true, warnings: []
  })
}

const errorMessage = (error, fallback) => {
  const responseData = error?.response?.data
  const data = responseData?.data || responseData
  return data?.msg || data?.message || responseData?.msg || responseData?.message || error?.message || fallback
}

async function handleSubmit() {
  if (submitLoading.value || !validatePaperBasics() || !validateComposition()) return
  // Bind preflight and save to the same request, even if the user navigates away.
  const scope = scopeVersion
  const data = buildRequestDTO()
  const details = {
    api: paperApi.value, id: form.id, title: data.name, courseId: data.courseId,
    score: totalScore.value, enable: data.status === 'PUBLISHED', data
  }
  submitLoading.value = true
  try {
    const response = await request.post(details.api + '/preflight', data, { silent: true })
    if (scope !== scopeVersion) return
    const { warnings, diagnostics } = extractPreflightWarnings(response)
    if (response?.code !== '200' && !warnings.length) throw new Error(response?.msg || '组卷检查失败')
    if (details.enable || warnings.length) {
      showConfirmation({ ...details, warnings, diagnostics })
      return
    }
    await savePaper(details, scope)
  } catch (error) {
    if (scope !== scopeVersion) return
    const { warnings, diagnostics } = extractPreflightWarnings(error?.response?.data)
    if (warnings.length) showConfirmation({ ...details, warnings, diagnostics })
    else ElMessage.error(errorMessage(error, '组卷检查失败，请稍后重试'))
  } finally {
    if (scope === scopeVersion) submitLoading.value = false
  }
}

async function confirmPaper() {
  if (!confirmationOpen.value || !confirmation.value || submitLoading.value) return
  const scope = scopeVersion
  const details = confirmation.value
  submitLoading.value = true
  try {
    await savePaper(details, scope)
  } finally {
    if (scope === scopeVersion) submitLoading.value = false
  }
}

async function savePaper(details, scope) {
  const { api, id, data, warnings = [] } = details
  try {
    let result
    if (data) {
      const payload = { ...data, ignoreWarnings: warnings.length > 0 }
      result = id
        ? await request.put(api + '/' + id, payload, { silent: true })
        : await request.post(api, payload, { silent: true })
    } else {
      result = await request.post(api + '/' + id + '/publish', undefined, { silent: true })
    }
    if (scope !== scopeVersion) return
    requireSuccess(result)
    confirmationOpen.value = false
    dialogVisible.value = false
    ElMessage.success(details.enable ? paperLabel.value + '已启用' : '保存成功')
    await loadPapers()
  } catch (error) {
    if (scope !== scopeVersion) return
    ElMessage.error(errorMessage(error, details.enable ? '启用失败，请稍后重试' : '保存失败，请稍后重试'))
  }
}

const handleDelete = async (row) => {
  if (!editable(row) || deleteLoading.value) return
  const scope = scopeVersion
  try {
    const confirmed = await confirmDelete(`确认删除${paperLabel.value}「${row.title}」？`)
    if (!confirmed || scope !== scopeVersion) return
    deleteLoading.value = true
    const res = await request.delete(`${paperApi.value}/${row.id}`)
    if (scope === scopeVersion && res.code === '200') {
      ElMessage.success('删除成功')
      loadPapers()
    }
  } catch (e) {
    // 全局已提示
  } finally {
    if (scope === scopeVersion) deleteLoading.value = false
  }
}

const viewed = ref(null)
const viewOpen = ref(false)
const copying = ref(false)
async function viewPaper(row) {
  const current = ++detailRequest
  try {
    const res = requireSuccess(await request.get(paperApi.value + '/' + row.id))
    if (current !== detailRequest) return
    viewed.value = res.data
    viewOpen.value = true
  } catch (error) {
    // 全局已提示
  }
}

async function handleCopy(row) {
  if (copying.value) return
  copying.value = true
  const scope = scopeVersion
  const current = ++detailRequest
  try {
    const { data } = requireSuccess(await request.post(paperApi.value + '/' + row.id + '/copy'))
    if (scope !== scopeVersion) return
    ElMessage.success('已另存为草稿 #' + data.id + '，原卷保持不变')
    await loadPapers()
    if (current === detailRequest) await handleEdit(mapPaperForDisplay(data), data)
  } catch (error) {
    if (scope === scopeVersion) ElMessage.error(errorMessage(error, '另存失败，请刷新卷库后重试'))
  } finally {
    if (scope === scopeVersion) copying.value = false
  }
}

function invalidatePending() {
  scopeVersion++
  detailRequest++
  bankRequest++
}

onMounted(loadCourses)
onBeforeUnmount(invalidatePending)
let previousLibrary = paperApi.value
useAssessmentScope(['PaperList', 'HomeworkPaperList'], 'courseId', (courseId, blocked) => {
  invalidatePending()
  reset()
  if (previousLibrary !== paperApi.value) {
    searchForm.keyword = ''
    appliedKeyword.value = ''
    previousLibrary = paperApi.value
  }
  viewOpen.value = false
  dialogVisible.value = false
  customQuestionDialogVisible.value = false
  confirmationOpen.value = false
  confirmation.value = null
  importDialogVisible.value = false
  submitLoading.value = deleteLoading.value = exporting.value = copying.value = false
  papers.value = []
  pagination.total = 0
  pagination.pageNum = 1
  scopeBlocked.value = Boolean(blocked)
  searchForm.courseId = courseId
  if (!blocked) loadPapers()
})
</script>

<style scoped>
.paper-list {
  gap: var(--space-4);
}
.paper-list :deep(.workspace-page-header h1) { font-size: var(--list-title); }
.paper-list :deep(.header-copy) { flex-basis: auto; }
.paper-list .filter-panel, .paper-list .table-panel {
  padding: 0;
  border: 0;
  border-radius: 0;
  box-shadow: none;
}
.filter-panel .el-form {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.4fr) auto;
  gap: var(--space-4);
  align-items: center;
}
.filter-panel .el-form-item { margin: 0; min-width: 0; }
.filter-actions { display: flex; gap: 8px; }
.filter-actions .el-button + .el-button { margin-left: 0; }
.table-panel :deep(.el-table td.el-table__cell) { padding-block: 6px; }
.table-panel :deep(.el-table__empty-text) { width: 100%; line-height: 1.6; }
.table-panel :deep(.row-actions) { justify-content: flex-end; align-items: center; gap: 10px; }
.table-panel :deep(.row-actions .el-button) { min-height: 34px; margin: 0; padding-inline: 2px; }
.paper-name { display: block; color: var(--text-strong); font-weight: 500; overflow-wrap: anywhere; }
.paper-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0 12px;
  font-size: var(--list-meta);
  line-height: 19px;
  color: var(--text-subtle);
  overflow-wrap: anywhere;
}
.enabled { color: var(--positive); }
.needs-review, .preflight-warning-list { color: var(--caution); }
.inactive { color: var(--text-subtle); }
.enable-summary { overflow-wrap: anywhere; line-height: 1.65; }
.enable-summary strong { color: var(--text-strong); font-size: var(--list-body); }
.enable-summary p { margin: var(--space-2) 0 0; }
.enable-summary p:first-of-type { color: var(--text-subtle); }
.paper-snapshot li { white-space:pre-line; overflow-wrap:anywhere; margin-bottom:14px; }
.question-pool {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-5);
}

.pool-side {
  min-width: 0;
}
.pool-side :deep(.el-input-number) { width: 100%; }
.selected-question { overflow-wrap: anywhere; }
.mobile-score, .mobile-score label { display: flex; align-items: center; gap: 8px; }
.mobile-score { justify-content: space-between; }
.mobile-score :deep(.el-input-number) { width: 132px; }
.mobile-score .el-button { min-width: 44px; min-height: 44px; }

.pool-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
  color: var(--text-strong);
  font-weight: 600;
}

.question-filter {
  width: 100%;
  margin-bottom: 10px;
}

.wizard-dialog {
  display: flex;
  gap: var(--space-6);
  min-height: 420px;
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

.option-row {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
  width: 100%;
}

.preflight-warning-list {
  margin: 16px 0 0;
  padding-left: 24px;
  line-height: 1.8;
}

@media (max-width: 860px) {
  .table-panel :deep(.cell) { padding-inline: 5px; }
  .wizard-dialog {
    min-height: 0;
  }

  .wizard-steps {
    display: none;
  }

  .wizard-mobile-step {
    display: block;
  }

  .question-pool {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 720px) {
  .paper-list { gap: 14px; }
  .paper-list :deep(.workspace-page-header h1) { font-size: 22px; }
  .paper-list :deep(.workspace-page-header) { gap: 10px; }
  .paper-list :deep(.header-actions) { gap: 6px; }
  .paper-list :deep(.header-actions .el-button) { padding-inline: 8px; min-height: 40px; }
  .filter-panel .el-form { grid-template-columns: minmax(0, 1fr) auto; gap: 10px; }
  .filter-panel .el-form-item:first-child { grid-column: 1 / -1; }
  .filter-panel :deep(.el-form-item__label) { display: none; }
  .filter-panel :deep(.el-select__wrapper), .filter-panel :deep(.el-input__wrapper) { min-height: 40px; }
  .filter-actions .el-button { padding-inline: 8px; min-height: 40px; }
  .table-panel :deep(.cell) { padding-inline: 2px; }
  .table-panel :deep(.el-table td.el-table__cell) { padding-block: 10px; }
  .table-panel :deep(.el-pagination) { padding-inline: 0; }
  .table-panel :deep(.el-button[aria-haspopup="dialog"]) { min-height: 44px; min-width: 60px; font-size: 14px; }
  .paper-meta { gap: 0 8px; margin-top: 2px; }
  .pool-side :deep(.el-table td.el-table__cell) { min-height: 44px; padding-block: 10px; }
  .pool-title .el-button { min-height: 36px; }
  .paper-list :deep(.el-dialog__footer .el-button) { padding-inline: 9px; min-height: 40px; }
}
</style>
