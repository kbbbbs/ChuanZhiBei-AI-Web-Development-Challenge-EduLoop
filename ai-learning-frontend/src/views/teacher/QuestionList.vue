<template>
  <div class="question-list workspace-page">
    <PageHeader :title="bankTitle">
      <template #actions>
        <el-dropdown trigger="click">
          <el-button text :loading="exporting">导入 / 导出<el-icon><ArrowDown /></el-icon></el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item @click="importDialogVisible = true">导入题目</el-dropdown-item>
              <el-dropdown-item :disabled="exporting || scopeBlocked" @click="handleExport('xlsx')">导出 Excel</el-dropdown-item>
              <el-dropdown-item :disabled="exporting || scopeBlocked" @click="handleExport('csv')">导出 CSV</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button v-if="userStore.isTeacher" @click="chooseGenerationCourse">AI 出题</el-button>
        <el-button type="primary" @click="handleCreate">新建题目</el-button>
      </template>
    </PageHeader>

    <el-dialog v-if="userStore.isTeacher" v-model="chooseCourse" title="选择出题课程" width="min(440px, calc(100% - 32px))">
      <p>使用课程知识库生成题目，或继续核对上次生成的题目。</p>
      <el-select v-if="courses.length" v-model="pickedCourse" aria-label="出题课程" placeholder="请选择课程" filterable>
        <el-option v-for="course in courses" :key="course.id" :value="course.id" :label="course.title" />
      </el-select>
      <p v-else>暂无可选课程，请先核对课程列表。</p>
      <template #footer>
        <el-button @click="chooseCourse=false">取消</el-button>
        <el-button type="primary" :disabled="!pickedCourse" @click="openGenerator(pickedCourse)">进入出题</el-button>
      </template>
    </el-dialog>
    <LocatedQuestion v-if="userStore.isTeacher && route.query.questionId" :course-id="searchForm.courseId" />

    <section class="filter-panel" aria-label="筛选题目">
      <el-form :model="searchForm" @submit.prevent="handleSearch">
        <el-select v-model="searchForm.courseId" aria-label="课程" placeholder="全部课程" clearable>
          <el-option v-for="course in courses" :key="course.id" :label="course.title" :value="course.id" />
        </el-select>
        <el-select v-model="searchForm.questionType" aria-label="题目类型" placeholder="全部题型" clearable>
          <el-option v-for="(label, type) in typeLabels" :key="type" :label="label" :value="type" />
        </el-select>
        <el-input class="keyword" v-model="searchForm.keyword" aria-label="关键词" placeholder="请输入题目内容" clearable />
        <div class="filter-actions">
          <el-button plain type="primary" native-type="submit">查询</el-button>
          <el-button text @click="handleReset">重置</el-button>
        </div>
      </el-form>
    </section>

    <ErrorNotice
      v-if="loadFailed"
      title="题目列表未加载"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadQuestions"
    />

    <section v-else-if="!scopeBlocked" class="table-panel" aria-label="题目列表">
      <el-table :data="questions" row-key="id" v-loading="loading">
        <el-table-column v-if="!narrow" prop="id" label="题号" width="96" />
        <el-table-column prop="questionText" label="题目内容" :min-width="narrow ? 130 : 156">
          <template #default="{ row }">
            <span class="question-text">{{ row.questionText }}</span>
            <small v-if="narrow" class="row-note">{{ row.id }} · {{ row.questionType }} · {{ row.difficulty }}</small>
            <TeacherOwner v-if="narrow && userStore.isAdmin" :row="row" inline />
          </template>
        </el-table-column>
        <el-table-column v-if="userStore.isAdmin && !narrow" label="所属教师" min-width="120">
          <template #default="{row}"><TeacherOwner :row="row" /></template>
        </el-table-column>
        <el-table-column v-if="!narrow" prop="questionType" label="类型" width="104" />
        <el-table-column v-if="!narrow" prop="difficulty" label="难度" width="72" />
        <el-table-column label="操作" :width="narrow ? 114 : 128" align="right">
          <template #default="{ row }">
            <div class="question-actions">
              <el-button link type="primary" @click="handleEdit(row)">编辑</el-button>
              <el-dropdown trigger="click" placement="bottom-end">
                <el-button link :aria-label="'更多操作，题号 '+row.id">更多<el-icon><ArrowDown /></el-icon></el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item :disabled="deleteLoading" @click="handleDelete(row)">删除题目</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
        <template #empty>
          <AppEmpty v-if="!loading" :description="filtered ? '没有符合筛选条件的题目' : searchForm.courseId ? '本课程暂无题目' : '暂无题目'">
            <el-button v-if="filtered" @click="clearFilters">清空筛选</el-button>
          </AppEmpty>
        </template>
      </el-table>

      <el-pagination
        v-if="pagination.total > pagination.pageSize"
        v-model:current-page="pagination.pageNum"
        v-model:page-size="pagination.pageSize"
        :total="pagination.total"
        :page-sizes="[5, 10, 20, 50]"
        :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
        :pager-count="narrow ? 5 : 7"
        :size="narrow ? 'small' : 'default'"
        @current-change="loadQuestions"
        @size-change="handleSizeChange"
      />
    </section>

    <!-- Form Dialog -->
    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑题目' : '新建题目'" width="min(700px, calc(100% - 24px))">
      <el-form :model="form" :rules="rules" ref="formRef" label-position="top">
        <el-form-item label="课程" prop="courseId">
          <el-select v-model="form.courseId" placeholder="请选择课程">
            <el-option v-for="course in courses" :key="course.id" :label="course.title" :value="course.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="题目类型" prop="questionType">
          <el-select v-model="form.questionType" @change="handleTypeChange">
            <el-option v-for="(label, type) in typeLabels" :key="type" :label="label" :value="type" />
          </el-select>
        </el-form-item>
        <el-form-item label="题目内容" prop="questionText">
          <el-input v-model="form.questionText" type="textarea" :rows="3" />
        </el-form-item>

        <!-- Options for choice questions -->
        <el-form-item v-if="['single_choice', 'multiple_choice', 'true_false'].includes(form.questionType)" label="选项">
          <div v-for="(opt, idx) in form.options" :key="idx" class="option-row">
            <el-input v-model="opt.text" :placeholder="`选项${String.fromCharCode(65 + idx)}`" class="option-input" />
            <el-button type="danger" size="small" @click="removeOption(idx)">删除</el-button>
          </div>
          <el-button size="small" @click="addOption">添加选项</el-button>
        </el-form-item>

        <el-form-item v-if="['single_choice', 'true_false'].includes(form.questionType)" label="正确答案" prop="correctAnswer" required>
          <el-select v-model="form.correctAnswer" placeholder="请选择正确答案">
            <el-option v-for="(opt, idx) in form.options" :key="idx" :label="opt.text" :value="idx" />
          </el-select>
        </el-form-item>

        <el-form-item v-if="form.questionType === 'multiple_choice'" label="正确答案" prop="correctAnswers" required>
          <el-checkbox-group v-model="form.correctAnswers">
            <el-checkbox v-for="(opt, idx) in form.options" :key="idx" :value="idx">{{ opt.text }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>

        <el-form-item v-if="form.questionType === 'fill_blank'" label="正确答案" prop="referenceAnswer" required>
          <el-input v-model="form.referenceAnswer" type="textarea" :rows="2" />
        </el-form-item>

        <el-form-item v-if="form.questionType === 'short_answer'" label="参考答案">
          <el-input v-model="form.referenceAnswer" type="textarea" :rows="2" />
        </el-form-item>

        <el-form-item label="解析">
          <el-input v-model="form.explanation" type="textarea" :rows="2" />
        </el-form-item>

        <el-form-item label="难度" prop="difficulty">
          <el-select v-model="form.difficulty">
            <el-option label="简单" value="easy" />
            <el-option label="中等" value="medium" />
            <el-option label="困难" value="hard" />
          </el-select>
        </el-form-item>

      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>

    <ImportDialog
      v-model="importDialogVisible"
      type="questions"
      title="题库导入"
      @imported="loadQuestions"
    />
  </div>
</template>

<script setup>
import TeacherOwner from '@/components/teaching/TeacherOwner.vue'
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import LocatedQuestion from '@/components/knowledge/LocatedQuestion.vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import { useConfirm } from '@/composables/useConfirm'
import AppEmpty from '@/components/AppEmpty.vue'
import ImportDialog from '@/components/ImportDialog.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useAssessmentScope } from '@/composables/useAssessmentScope'
import { readTeachingPages } from '@/composables/teachingContext'
import { ArrowDown } from '@element-plus/icons-vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { useNarrowScreen } from '@/composables/useNarrowScreen'
import { exportImportData } from '@/api/imports'
import { getCourses } from '@/utils/course'
import { currentUserId, enumName, getRecords, getTotal, requireSuccess, scopedTeacherParams } from '@/utils/apiHelpers'
import request from '@/utils/request'

const userStore = useUserStore()
const route = useRoute()
const router = useRouter()
const chooseCourse = ref(false)
const pickedCourse = ref(null)
const { confirmDelete } = useConfirm()
const formRef = ref(null)
const narrow = useNarrowScreen()

const { loading, loadFailed, guarded, reset } = useGuardedLoad(() => {
  questions.value = []
  pagination.total = 0
})
const submitLoading = ref(false)
const deleteLoading = ref(false)
const exporting = ref(false)
const questions = ref([])
const courses = ref([])
const filtered = ref(false)
const scopeBlocked = ref(false)
const bankTitle = computed(() => {
  const active = userStore.isTeacher && courses.value.find(course => String(course.id) === route.query.courseId)
  return active?.title ? active.title + ' · 题库' : '题库管理'
})

const searchForm = reactive({
  keyword: '',
  questionType: '',
  courseId: null
})

const pagination = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const dialogVisible = ref(false)
const importDialogVisible = ref(false)

const form = reactive({
  id: null,
  courseId: null,
  teacherId: currentUserId(userStore),
  questionType: 'single_choice',
  questionText: '',
  options: [{ text: '' }, { text: '' }],
  correctAnswer: null,
  correctAnswers: [],
  referenceAnswer: '',
  explanation: '',
  difficulty: 'medium'
})

const rules = {
  courseId: [{ required: true, message: '请选择课程', trigger: 'change' }],
  questionType: [{ required: true, message: '请选择题目类型', trigger: 'change' }],
  questionText: [{ required: true, message: '请输入题目内容', trigger: 'blur' }],
  correctAnswer: [{ type: 'number', required: true, message: '请选择正确答案', trigger: 'change' }],
  correctAnswers: [{ type: 'array', required: true, min: 2, message: '多选题请至少选择两个正确答案', trigger: 'change' }],
  referenceAnswer: [{ required: true, whitespace: true, message: '请输入正确答案', trigger: 'blur' }],
  difficulty: [{ required: true, message: '请选择难度', trigger: 'change' }]
}

// ---- 类型/难度 映射 ----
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
const ENUM_TO_DIFFICULTY = Object.fromEntries(
  Object.entries(DIFFICULTY_TO_ENUM).map(([k, v]) => [v, k])
)

const typeLabels = {
  single_choice: '单选题', multiple_choice: '多选题', true_false: '判断题',
  fill_blank: '填空题', short_answer: '简答题', file_upload: '文件上传题'
}
const difficultyLabels = { easy: '简单', medium: '中等', hard: '困难' }

// ---- 响应适配：将后端 QuestionResponseDTO 映射为前端表格行 ----
const mapQuestionForDisplay = (q) => ({
  id: q.id,
  teacherId: q.teacherId,
  teacherName: q.teacherName,
  questionText: q.content || q.title || '',
  questionType: typeLabels[ENUM_TO_TYPE[enumName(q.type).toUpperCase()]] || '未标注',
  difficulty: difficultyLabels[ENUM_TO_DIFFICULTY[enumName(q.difficulty).toUpperCase()]] || '未标注'
})

// ---- 响应适配：将后端 QuestionResponseDTO 映射为前端表单数据 ----
const parseResponseToForm = (data) => {
  const type = ENUM_TO_TYPE[enumName(data.type).toUpperCase()] || 'short_answer'
  const difficulty = ENUM_TO_DIFFICULTY[enumName(data.difficulty).toUpperCase()] || 'medium'

  const formData = {
    id: data.id,
    courseId: data.courseId,
    teacherId: data.teacherId || currentUserId(userStore),
    questionType: type,
    questionText: data.content || '',
    options: [],
    correctAnswer: null,
    correctAnswers: [],
    referenceAnswer: '',
    explanation: data.analysis || '',
    difficulty: difficulty
  }

  // 解析选项
  if (data.options && data.options.length > 0) {
    formData.options = data.options.map(opt => ({ text: opt.optionContent || '' }))
  }

  // 解析答案
  if (data.answers && data.answers.length > 0) {
    if (type === 'single_choice' || type === 'true_false') {
      const key = data.answers[0].answerContent
      if (key && key.length === 1) {
        formData.correctAnswer = key.charCodeAt(0) - 65
      }
    } else if (type === 'multiple_choice') {
      formData.correctAnswers = data.answers.map(ans => {
        const key = ans.answerContent
        return key && key.length === 1 ? key.charCodeAt(0) - 65 : 0
      })
    } else {
      formData.referenceAnswer = data.answers[0].answerContent || ''
    }
  }

  return formData
}

// ---- 请求适配：将前端表单数据转换为 QuestionRequestDTO ----
const buildRequestDTO = () => {
  const type = form.questionType
  const selectedCourse = courses.value.find(course => course.id === form.courseId)
  const dto = {
    courseId: form.courseId ? Number(form.courseId) : null,
    teacherId: Number(selectedCourse?.teacherId || form.teacherId || currentUserId(userStore)),
    type: TYPE_TO_ENUM[type],
    content: form.questionText,
    difficulty: DIFFICULTY_TO_ENUM[form.difficulty],
    analysis: form.explanation || '',
    knowledgePoint: '',
    status: 'ACTIVE'
  }

  // 构建选项
  if (['single_choice', 'multiple_choice', 'true_false'].includes(type)) {
    dto.options = form.options
      .filter(opt => opt.text && opt.text.trim())
      .map((opt, idx) => ({
      optionKey: String.fromCharCode(65 + idx),
      optionContent: opt.text.trim(),
      sortOrder: idx + 1
    }))
  }

  // 构建答案
  if (type === 'single_choice' || type === 'true_false') {
    const idx = form.correctAnswer
    if (idx !== null && idx !== undefined) {
      dto.answers = [{
        answerContent: String.fromCharCode(65 + idx),
        sortOrder: 1
      }]
    }
  } else if (type === 'multiple_choice') {
    dto.answers = (form.correctAnswers || []).map((idx, i) => ({
      answerContent: String.fromCharCode(65 + idx),
      sortOrder: i + 1
    }))
  } else if (type === 'short_answer' || type === 'fill_blank') {
    dto.answers = [{
      answerContent: (form.referenceAnswer || '').trim() || '暂无参考答案',
      sortOrder: 1
    }]
  } else {
    dto.answers = []
  }

  return dto
}

// ---- 数据加载 ----
function questionParams(options) {
  const params = scopedTeacherParams(userStore, options)
  if (searchForm.questionType) params.type = TYPE_TO_ENUM[searchForm.questionType]
  if (searchForm.courseId) params.courseId = searchForm.courseId
  if (searchForm.keyword?.trim()) params.keyword = searchForm.keyword.trim()
  return params
}

const loadQuestions = () => guarded(async (isCurrent) => {
  if (scopeBlocked.value || (userStore.isTeacher && route.query.courseId != null && !searchForm.courseId)) return
  const params = questionParams({ page: pagination.pageNum - 1, size: pagination.pageSize })
  const res = requireSuccess(await request.get('/api/questions', { params }))
  if (!isCurrent()) return
  const pageData = res.data
  filtered.value = Boolean(params.keyword || params.type)
  questions.value = getRecords(pageData).map(mapQuestionForDisplay)
  pagination.total = getTotal(pageData)
  // A deletion while reviewing questions may invalidate the last page.
  const lastPage = Math.max(1, Math.ceil(pagination.total / pagination.pageSize))
  if (pagination.pageNum > lastPage) {
    pagination.pageNum = lastPage
    return loadQuestions()
  }
})

const loadCourses = async () => {
  try {
    courses.value = await readTeachingPages(getCourses, scopedTeacherParams(userStore))
  } catch (e) {
    courses.value = []
  }
}

function openGenerator(id) {
  if (!userStore.isTeacher || !id) return
  // Store the teacher's query with this history entry only, outside URLs and model requests.
  const questionBank = {
    teacher: String(userStore.userId), course: String(id),
    keyword: searchForm.keyword, questionType: searchForm.questionType,
    pageNum: searchForm.courseId === id ? pagination.pageNum : 1, pageSize: pagination.pageSize
  }
  history.replaceState({ ...history.state, questionBank }, '')
  router.push({
    name: 'CourseDetail', params: { id }, query: { tab: 'materials', generateQuestions: '1', from: 'questions' },
    state: { questionBank }
  })
}
function chooseGenerationCourse() {
  if (searchForm.courseId) return openGenerator(searchForm.courseId)
  pickedCourse.value = courses.value.length === 1 ? courses.value[0].id : null
  chooseCourse.value = true
}

const handleSearch = () => {
  if (history.state?.questionBank) history.replaceState({ ...history.state, questionBank: null }, '')
  if (userStore.isTeacher && String(searchForm.courseId || '') !== (route.query.courseId || '')) {
    return router.replace({query:{courseId:searchForm.courseId || undefined}})
  }
  pagination.pageNum = 1
  loadQuestions()
}

const handleSizeChange = () => {
  pagination.pageNum = 1
  loadQuestions()
}

const handleExport = async (format) => {
  if (exporting.value || scopeBlocked.value) return
  exporting.value = true
  try {
    const blob = await exportImportData('questions', questionParams({ format }))
    if (!blob?.size || blob.type.includes('json')) throw new Error('无效的题库文件')
    downloadBlob(blob, `题库_${new Date().toISOString().slice(0, 10)}.${format}`)
    ElMessage.success('导出成功')
  } catch {
    ElMessage.error('题目导出失败，请稍后重试')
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

const handleCreate = async () => {
  if (!courses.value || courses.value.length === 0) {
    await loadCourses()
  }
  if (!courses.value || courses.value.length === 0) {
    ElMessage.warning('暂无课程数据，请先创建课程后再来添加题目')
    return
  }
  Object.assign(form, {
    id: null,
    courseId: searchForm.courseId,
    teacherId: currentUserId(userStore),
    questionType: 'single_choice',
    questionText: '',
    options: [{ text: '' }, { text: '' }],
    correctAnswer: null,
    correctAnswers: [],
    referenceAnswer: '',
    explanation: '',
    difficulty: 'medium'
  })
  dialogVisible.value = true
}

const handleEdit = async (row) => {
  try {
    const res = await request.get(`/api/questions/${row.id}`)
    if (res.code === '200' && res.data) {
      Object.assign(form, parseResponseToForm(res.data))
      dialogVisible.value = true
    }
  } catch (e) {
    // 全局已提示
  }
}

const handleTypeChange = () => {
  if (form.questionType === 'true_false') {
    form.options = [{ text: '正确' }, { text: '错误' }]
  } else if (['single_choice', 'multiple_choice'].includes(form.questionType)) {
    form.options = [{ text: '' }, { text: '' }]
  }
  form.correctAnswer = null
  form.correctAnswers = []
}

const addOption = () => {
  form.options.push({ text: '' })
}

const removeOption = (idx) => {
  form.options.splice(idx, 1)
}

const handleSubmit = async () => {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }

  // 对选择题校验答案
  if (['single_choice', 'multiple_choice'].includes(form.questionType) &&
      form.options.filter(opt => opt.text && opt.text.trim()).length < 2) {
    ElMessage.warning('选择题至少需要两个有效选项')
    return
  }
  if (['single_choice', 'true_false'].includes(form.questionType) &&
      (form.correctAnswer === null || form.correctAnswer === undefined)) {
    ElMessage.warning('请选择正确答案')
    return
  }
  if (form.questionType === 'multiple_choice' &&
      (!form.correctAnswers || form.correctAnswers.length < 2)) {
    ElMessage.warning('多选题请至少选择两个正确答案')
    return
  }
  if (form.questionType === 'fill_blank' && !form.referenceAnswer?.trim()) {
    ElMessage.warning('请输入正确答案')
    return
  }

  const data = buildRequestDTO()

  submitLoading.value = true
  try {
    let res
    if (form.id) {
      res = await request.put(`/api/questions/${form.id}`, data)
    } else {
      res = await request.post('/api/questions', data)
    }

    if (res.code === '200') {
      ElMessage.success('保存成功')
      dialogVisible.value = false
      loadQuestions()
    }
  } catch (e) {
    // 全局已提示
  } finally {
    submitLoading.value = false
  }
}

const handleDelete = async (row) => {
  try {
    const text = row.questionText.trim()
    const preview = text.length > 48 ? text.slice(0, 48) + '…' : text
    const confirmed = await confirmDelete(
      `确认删除题号 ${row.id}${preview ? '「' + preview + '」' : ''}？删除后无法恢复。`,
      { confirmButtonText: '删除' }
    )
    if (!confirmed) return
    deleteLoading.value = true
    const res = await request.delete(`/api/questions/${row.id}`)
    if (res.code === '200') {
      ElMessage.success('删除成功')
      loadQuestions()
    }
  } catch (e) {
    // 全局已提示
  } finally {
    deleteLoading.value = false
  }
}

const handleReset = () => {
  searchForm.courseId = null
  clearFilters()
}

function clearFilters() {
  searchForm.keyword = ''
  searchForm.questionType = ''
  handleSearch()
}

onMounted(loadCourses)
useAssessmentScope(['QuestionList'], 'courseId', (courseId, blocked) => {
  reset()
  questions.value = []
  pagination.total = 0
  scopeBlocked.value = Boolean(blocked)
  if (blocked) {
    searchForm.courseId = null
    return
  }
  searchForm.courseId = courseId
  pagination.pageNum = 1
  const saved = history.state?.questionBank
  if (userStore.isTeacher && courseId && saved?.teacher === String(userStore.userId) && saved.course === String(courseId)) {
    searchForm.keyword = typeof saved.keyword === 'string' ? saved.keyword : ''
    searchForm.questionType = Object.hasOwn(TYPE_TO_ENUM, saved.questionType) ? saved.questionType : ''
    pagination.pageNum = Number.isSafeInteger(saved.pageNum) && saved.pageNum > 0 ? saved.pageNum : 1
    pagination.pageSize = [5,10,20,50].includes(saved.pageSize) ? saved.pageSize : 10
  }
  loadQuestions()
})
</script>

<style scoped>
.question-list {
  gap: var(--space-4);
}
.question-list :deep(.header-copy) { flex-basis: 260px; }
.question-list .filter-panel, .question-list .table-panel {
  border: 0;
  border-radius: 0;
  padding: 0;
  box-shadow: none;
}
.question-list .filter-panel { background: transparent; }
.filter-panel .el-form {
  display: grid;
  grid-template-columns: minmax(0, 1.3fr) minmax(140px, .8fr) minmax(0, 1.6fr) auto;
  align-items: center;
  gap: var(--space-3);
}
.filter-actions { display: flex; }
.filter-actions .el-button + .el-button { margin-left: var(--space-2); }
.question-text { color: var(--text-strong); overflow-wrap: anywhere; }
.question-actions { display: flex; align-items: center; justify-content: flex-end; gap: 12px; }
.question-actions .el-button { min-height: 32px; }
.table-panel :deep(.el-table td.el-table__cell) { padding-block: 9px; }
.table-panel :deep(.el-table__empty-text) { width: 100%; line-height: 1.6; }
@media (max-width: 840px) {
  .table-panel :deep(.cell) { padding-inline: 6px; }
}
@media (max-width: 720px) {
  .question-list { gap: 14px; }
  .question-list :deep(.workspace-page-header) { gap: 12px; }
  .question-list :deep(.header-actions) { gap: 6px; }
  .question-list :deep(.header-actions .el-button) { padding-inline: 8px; min-height: 40px; }
  .question-list :deep(.header-actions .el-dropdown) { margin-right: auto; }
  .filter-panel .el-form { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
  .filter-panel :deep(.el-select__wrapper), .filter-panel :deep(.el-input__wrapper) { min-height: 40px; }
  .filter-actions .el-button { flex: 1; min-height: 40px; padding-inline: 8px; }
  .table-panel :deep(.cell) { padding-inline: 2px; }
  .table-panel :deep(.el-pagination) { padding-inline: 0; }
  .question-actions { gap: 6px; }
  .question-actions .el-button { min-height: 40px; min-width: 40px; }
}
@media (max-width: 610px) {
  .question-list :deep(.header-actions) { flex: 1 1 100%; }
}
.option-row {
  margin-bottom: 8px;
  display: flex;
  gap: 8px;
  width: 100%;
}

.option-input {
  flex: 1;
}

</style>
