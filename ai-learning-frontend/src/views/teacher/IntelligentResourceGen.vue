<template>
  <div class="preparation-page workspace-page">
    <PageHeader
      eyebrow="AI 备课"
      title="智能备课工作台"
      description="先生成草稿、逐阶段审核，最后一次性写入课程、课时与题库。"
    >
      <template #actions>
        <el-select v-model="selectedDraftId" class="draft-select" clearable filterable :disabled="contextBusy" aria-label="继续最近的备课草稿" placeholder="继续最近的备课草稿" @change="resumeDraft">
          <el-option
            v-for="draft in recentDrafts"
            :key="draft.id"
            :label="`${draft.title} · ${stageLabel(draft.currentStage)}`"
            :value="draft.id"
          />
        </el-select>
        <el-button :icon="Refresh" :loading="draftsLoading" @click="loadRecentDrafts">刷新</el-button>
        <el-button :disabled="contextBusy" @click="startNewDraft">新备课</el-button>
      </template>
    </PageHeader>

    <p v-if="contextBusy" class="context-lock-note" role="status">正在提交当前草稿，完成前不能切换草稿或新建备课。</p>
    <p v-if="draftEditable && draftSave.label.value" class="draft-save-status" :class="`is-${draftSave.state.value}`" data-testid="draft-save-status" role="status">{{ draftSave.label.value }}</p>

    <ErrorNotice
      v-if="visibleWriteError"
      :title="visibleWriteError.title"
      :message="visibleWriteError.message"
    >
      <template #actions><el-button size="small" @click="writeError = null">知道了</el-button></template>
    </ErrorNotice>
    <ErrorNotice
      v-if="draftsFailed"
      title="备课草稿列表未加载"
      :message="recentDrafts.length ? '下拉列表显示的是上次读取的草稿，当前编辑内容不受影响。' : '这不代表没有草稿，当前编辑内容不受影响。'"
      retry-label="重新加载"
      :busy="draftsLoading"
      @retry="loadRecentDrafts"
    />
    <ErrorNotice
      v-if="projectFailed"
      title="备课草稿未读取"
      message="当前页面内容已保留，没有被替换。"
      retry-label="重新读取"
      :busy="projectLoading"
      @retry="retryProject"
    />

    <el-alert
      v-if="project?.generationStatus === 'FAILED'"
      :title="project.errorMessage || '生成失败，可保留当前草稿并重试本阶段'"
      type="error"
      show-icon
      :closable="false"
    />

    <section class="content-panel workspace-card" aria-label="备课流程">
      <el-steps :active="activeStep" finish-status="success" align-center class="stage-steps">
        <el-step title="课程与资料" description="确定生成依据" />
        <el-step title="章节骨架" description="审核课程结构" />
        <el-step title="课时 Markdown" description="审核教学正文" />
        <el-step title="章节题目" description="审核题库内容" />
        <el-step title="发布草稿" description="事务化写入" />
      </el-steps>

      <div v-if="isGenerating" class="generation-banner" role="status">
        <div>
          <strong>{{ generatingLabel }}</strong>
          <span>可以离开页面，生成进度会保存在草稿中。</span>
        </div>
        <el-progress :percentage="project?.progress || 0" :stroke-width="10" />
      </div>

      <section v-if="activeStep === 0" class="stage-panel config-stage">
        <div class="section-title">
          <div><span>STEP 01</span><h3>定义新课程</h3></div>
          <p>课程仅在最终发布时创建，当前填写内容都保存在智能备课草稿中。</p>
        </div>

        <ErrorNotice
          v-if="categoriesFailed"
          class="stage-notice"
          title="课程分类未加载"
          :message="config.categoryId ? '已选分类保持不变，可以继续生成。' : '课程分类是必填项，加载成功后才能生成。当前填写内容已保留。'"
          retry-label="重新加载"
          :busy="categoriesLoading"
          @retry="loadCategories"
        />

        <el-form ref="configFormRef" :model="config" :rules="configRules" label-position="top">
          <div class="form-grid">
            <el-form-item label="课程名称" prop="title">
              <el-input v-model="config.title" maxlength="200" show-word-limit placeholder="例如：数据结构与算法基础" />
            </el-form-item>
            <el-form-item label="课程分类" prop="categoryId">
              <el-select v-model="config.categoryId" filterable :loading="categoriesLoading" placeholder="选择课程分类">
                <el-option v-for="item in categories" :key="item.id" :label="item.name" :value="item.id" />
              </el-select>
              <p v-if="categoriesEmpty" class="field-hint">暂无课程分类，请先在分类管理中创建。</p>
            </el-form-item>
            <el-form-item label="目标对象" prop="audience">
              <el-input v-model="config.audience" placeholder="例如：计算机专业大二本科生" />
            </el-form-item>
            <el-form-item label="课程难度">
              <el-select v-model="config.difficulty">
                <el-option label="初级" value="beginner" />
                <el-option label="中级" value="intermediate" />
                <el-option label="高级" value="advanced" />
              </el-select>
            </el-form-item>
            <el-form-item label="总学时">
              <el-input-number v-model="config.totalHours" :min="1" :max="1000" />
            </el-form-item>
            <el-form-item label="期望章节数">
              <el-input-number v-model="config.chapterCount" :min="1" :max="20" />
            </el-form-item>
            <el-form-item label="每章课时数">
              <el-input-number v-model="config.lessonsPerChapter" :min="1" :max="10" />
            </el-form-item>
            <el-form-item label="每章题目数">
              <el-input-number v-model="config.questionConfig.countPerChapter" :min="1" :max="20" />
            </el-form-item>
          </div>
          <el-form-item label="课程简介">
            <el-input v-model="config.description" type="textarea" :rows="2" placeholder="课程定位与主要内容" />
          </el-form-item>
          <el-form-item label="教学目标">
            <el-input v-model="config.teachingGoals" type="textarea" :rows="3" placeholder="学生完成课程后应掌握的知识与能力" />
          </el-form-item>
          <el-form-item label="备课补充要求">
            <el-input v-model="config.extraInstructions" type="textarea" :rows="3" placeholder="例如：案例驱动，包含代码示例与课堂活动" />
          </el-form-item>

          <div class="subsection">
            <div class="subsection-heading"><h4>题目生成设置</h4><span>题目将在课时完成后按章节生成</span></div>
            <el-form-item label="题型">
              <el-checkbox-group v-model="config.questionConfig.types">
                <el-checkbox v-for="item in questionTypes" :key="item.value" :label="item.value">{{ item.label }}</el-checkbox>
              </el-checkbox-group>
            </el-form-item>
            <div class="form-grid two-columns">
              <el-form-item label="默认难度">
                <el-select v-model="config.questionConfig.difficulty">
                  <el-option label="简单" value="EASY" /><el-option label="中等" value="MEDIUM" /><el-option label="困难" value="HARD" />
                </el-select>
              </el-form-item>
              <el-form-item label="题目补充要求">
                <el-input v-model="config.questionConfig.instructions" placeholder="例如：侧重理解与综合应用" />
              </el-form-item>
            </div>
          </div>

          <div class="subsection source-section">
            <div class="subsection-heading"><h4>参考资料与知识库</h4><span>均为可选；不提供资料时按表单信息生成</span></div>
            <ErrorNotice
              v-if="knowledgeBasesFailed"
              class="stage-notice"
              title="知识库列表未加载"
              message="知识库是可选项，可以不选直接生成；已选的知识库不会被清除。"
              retry-label="重新加载"
              :busy="knowledgeBasesLoading"
              @retry="loadKnowledgeBases"
            />
            <el-form-item label="已有知识库">
              <el-select v-model="config.knowledgeBaseIds" multiple filterable collapse-tags :loading="knowledgeBasesLoading" placeholder="选择一个或多个已有知识库">
                <el-option v-for="kb in knowledgeBases" :key="kb.id" :label="kb.name || kb.title || kb.id" :value="String(kb.id)" />
              </el-select>
            </el-form-item>
            <el-upload
              :auto-upload="false"
              :file-list="uploadFileList"
              :on-change="handleUploadChange"
              :on-remove="handleUploadRemove"
              multiple
              accept=".pdf,.ppt,.pptx,.doc,.docx,.txt,.md"
            >
              <el-button :icon="Upload">选择教材或课件</el-button>
              <template #tip><div class="el-upload__tip">首次上传时会自动创建本备课项目的专属知识库。</div></template>
            </el-upload>
            <div v-if="project?.sourceFiles?.length" class="source-status-list" data-testid="source-status-list" aria-live="polite">
              <p v-if="waitingForSources" class="source-wait">资料处理中，有可用内容后会自动生成章节骨架，可以留在本页等待。</p>
              <div v-for="file in project.sourceFiles" :key="file.knowledgeId || file.name">
                <span>{{ file.name }}</span>
                <el-tag size="small" :type="sourceStatus(file).type">{{ sourceStatus(file).label }}</el-tag>
                <small v-if="file.availability === 'FAILED' && file.errorMessage" class="source-error">{{ file.errorMessage }}</small>
              </div>
              <div class="source-links">
                <el-button size="small" link type="primary" @click="refreshProject">刷新状态</el-button>
                <el-button v-if="project.ownedKnowledgeBaseId && project.sourceFiles.some(file => ['FAILED', 'PARTIAL'].includes(file.availability))" size="small" link type="primary" @click="router.push({ path: '/teacher-knowledge-base', query: { kbId: project.ownedKnowledgeBaseId } })">到知识库补处理</el-button>
              </div>
            </div>
          </div>
        </el-form>

        <div class="stage-actions">
          <el-button type="primary" size="large" :loading="submitting" :disabled="isGenerating || categoryUnavailable" @click="saveConfigAndGenerateOutline">
            <el-icon><Lightning /></el-icon> 保存并生成章节骨架
          </el-button>
        </div>
      </section>

      <section v-else-if="activeStep === 1" class="stage-panel">
        <div class="section-title inline-title">
          <div><span>STEP 02</span><h3>审核章节与课时骨架</h3></div>
          <el-button :icon="Plus" @click="addChapter">添加章节</el-button>
        </div>
        <div v-if="outline.chapters.length" class="outline-list">
          <el-card v-for="(chapter, chapterIndex) in outline.chapters" :key="chapter.chapterKey" class="chapter-card" shadow="never">
            <div class="chapter-editor">
              <span class="order-badge">{{ chapterIndex + 1 }}</span>
              <el-input v-model="chapter.title" class="chapter-title-input" placeholder="章节名称" />
              <el-button text type="danger" :icon="Delete" @click="removeChapter(chapterIndex)">删除章节</el-button>
            </div>
            <el-input v-model="chapter.description" type="textarea" :rows="2" placeholder="章节说明" />
            <div class="lesson-skeleton-list">
              <div v-for="(lesson, lessonIndex) in chapter.lessons" :key="lesson.lessonKey" class="lesson-skeleton">
                <span>{{ chapterIndex + 1 }}.{{ lessonIndex + 1 }}</span>
                <el-input v-model="lesson.title" placeholder="课时名称" />
                <el-input v-model="lesson.objectives" placeholder="课时目标" />
                <el-input-number v-model="lesson.durationMinutes" :min="10" :max="240" />
                <el-button text type="danger" :icon="Delete" @click="removeLesson(chapter, lessonIndex)" />
              </div>
              <el-button text type="primary" :icon="Plus" @click="addLesson(chapter)">添加课时</el-button>
            </div>
          </el-card>
        </div>
        <el-empty v-else description="尚未生成章节骨架" />
        <div class="stage-actions between-actions">
          <el-button @click="activeStep = 0">返回配置</el-button>
          <div><el-button :loading="regenerating" :disabled="submitting" @click="retryOutline">重新生成</el-button><el-button type="primary" :loading="submitting" :disabled="regenerating" @click="approveOutlineAndGenerateLessons">确认骨架并生成课时</el-button></div>
        </div>
      </section>

      <section v-else-if="activeStep === 2" class="stage-panel lesson-stage">
        <div class="section-title"><div><span>STEP 03</span><h3>审核课时 Markdown</h3></div><p>逐课时检查正文；所有课时均需保留有效内容。</p></div>
        <el-tabs v-if="lessons.length" v-model="activeLessonKey" tab-position="left" class="lesson-tabs">
          <el-tab-pane v-for="lesson in lessons" :key="lesson.lessonKey" :name="lesson.lessonKey" :label="lesson.title">
            <div class="lesson-editor-heading">
              <el-input v-model="lesson.title" placeholder="课时名称" />
              <el-tag>{{ lesson.durationMinutes || 45 }} 分钟</el-tag>
            </div>
            <MdEditor v-model="lesson.contentMd" language="zh-CN" :theme="resolvedTheme" :toolbars-exclude="['github']" class="markdown-editor" />
          </el-tab-pane>
        </el-tabs>
        <el-empty v-else description="尚未生成课时内容" />
        <div class="stage-actions between-actions">
          <el-button @click="activeStep = 1">返回骨架</el-button>
          <div><el-button :loading="regenerating" :disabled="submitting" @click="retryLessons">重新生成全部课时</el-button><el-button type="primary" :loading="submitting" :disabled="regenerating" @click="approveLessonsAndGenerateQuestions">确认课时并生成题目</el-button></div>
        </div>
      </section>

      <section v-else-if="activeStep === 3" class="stage-panel">
        <div class="section-title"><div><span>STEP 04</span><h3>审核章节题目</h3></div><p>题目最终统一关联新课程，章节分组只用于本次审核。</p></div>
        <el-collapse v-if="questionGroups.length" v-model="openQuestionGroups">
          <el-collapse-item v-for="group in questionGroups" :key="group.chapterKey" :name="group.chapterKey">
            <template #title><strong>{{ group.chapterTitle }}</strong><el-tag size="small" class="question-count">{{ group.questions.length }} 题</el-tag></template>
            <el-table :data="group.questions" stripe>
              <el-table-column prop="type" label="题型" width="130"><template #default="{ row }">{{ typeLabel(row.type) }}</template></el-table-column>
              <el-table-column prop="content" label="题干" min-width="320" show-overflow-tooltip />
              <el-table-column prop="difficulty" label="难度" width="90" />
              <el-table-column prop="knowledgePoint" label="知识点" width="160" show-overflow-tooltip />
              <el-table-column label="操作" :width="narrow ? ROW_SHEET_COLUMN_WIDTH : 150" fixed="right">
                <template #default="{ row, $index }">
                  <RowActions :label="row.content || `第 ${$index + 1} 题`">
                    <el-button size="small" @click="editQuestion(group, row)">编辑</el-button>
                    <el-button size="small" type="danger" @click="group.questions.splice($index, 1)">删除</el-button>
                  </RowActions>
                </template>
              </el-table-column>
            </el-table>
            <el-button text type="primary" :icon="Plus" @click="addQuestion(group)">添加题目</el-button>
          </el-collapse-item>
        </el-collapse>
        <el-empty v-else description="尚未生成题目" />
        <div class="stage-actions between-actions">
          <el-button @click="activeStep = 2">返回课时</el-button>
          <div><el-button :loading="regenerating" :disabled="submitting" @click="retryQuestions">重新生成全部章节题目</el-button><el-button type="primary" :loading="submitting" :disabled="regenerating" @click="approveQuestions">确认题目并进入发布</el-button></div>
        </div>
      </section>

      <section v-else class="stage-panel publish-stage">
        <div v-if="project?.projectStatus !== 'PUBLISHED'" class="publish-summary">
          <el-icon><Check /></el-icon>
          <h3>备课内容已审核完成</h3>
          <p>发布时将一次创建课程草稿、章节、Markdown 课时和题库题目。任一项失败都会全部回滚。</p>
          <div class="summary-grid">
            <div><strong>{{ outline.chapters.length }}</strong><span>章节</span></div>
            <div><strong>{{ lessons.length }}</strong><span>课时</span></div>
            <div><strong>{{ totalQuestions }}</strong><span>题目</span></div>
            <div><strong>草稿</strong><span>课程状态</span></div>
          </div>
          <el-button type="primary" size="large" :loading="publishing" @click="publishCourse">发布到课程管理</el-button>
        </div>
        <el-result v-else icon="success" title="课程草稿已发布" :sub-title="`课程 ID：${project.publishedCourseId}`">
          <template #extra><el-button type="primary" @click="openPublishedCourse">查看课程详情</el-button><el-button :disabled="contextBusy" @click="startNewDraft">继续新备课</el-button></template>
        </el-result>
      </section>
    </section>

    <el-dialog v-model="questionDialogVisible" :title="editingQuestionIsNew ? '添加题目' : '编辑题目'" width="760px">
      <el-form v-if="editingQuestion" label-position="top">
        <div class="form-grid two-columns">
          <el-form-item label="题型"><el-select v-model="editingQuestion.type" @change="resetQuestionShape"><el-option v-for="item in questionTypes" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
          <el-form-item label="难度"><el-select v-model="editingQuestion.difficulty"><el-option label="简单" value="EASY" /><el-option label="中等" value="MEDIUM" /><el-option label="困难" value="HARD" /></el-select></el-form-item>
        </div>
        <el-form-item label="题干"><el-input v-model="editingQuestion.content" type="textarea" :rows="3" maxlength="500" show-word-limit /></el-form-item>
        <el-form-item label="知识点"><el-input v-model="editingQuestion.knowledgePoint" maxlength="200" /></el-form-item>
        <el-form-item v-if="isChoiceQuestion(editingQuestion.type)" label="选项">
          <div class="option-editor"><div v-for="(option, index) in editingQuestion.options" :key="index"><el-input v-model="option.optionKey" class="option-key" /><el-input v-model="option.optionContent" /><el-button text type="danger" :icon="Delete" @click="editingQuestion.options.splice(index, 1)" /></div><el-button text type="primary" :icon="Plus" @click="addOption">添加选项</el-button></div>
        </el-form-item>
        <el-form-item label="答案"><el-input v-model="editingAnswerText" type="textarea" :rows="2" :placeholder="editingQuestion.type === 'MULTIPLE_CHOICE' ? '每行一个正确选项，例如 A' : '输入答案；选择题填写选项字母'" /></el-form-item>
        <el-form-item label="解析"><el-input v-model="editingQuestion.analysis" type="textarea" :rows="3" maxlength="1000" show-word-limit /></el-form-item>
      </el-form>
      <template #footer><el-button @click="questionDialogVisible = false">取消</el-button><el-button type="primary" @click="saveQuestionEdit">保存题目</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useAutosave } from '@/composables/useAutosave'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, Delete, Lightning, Plus, Refresh, Upload } from '@element-plus/icons-vue'
import { MdEditor } from 'md-editor-v3'
import 'md-editor-v3/lib/style.css'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import RowActions from '@/components/ui/RowActions.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { ROW_SHEET_COLUMN_WIDTH, useNarrowScreen } from '@/composables/useNarrowScreen'
import { useTheme } from '@/composables/useTheme'
import { requireSuccess } from '@/utils/apiHelpers'
import { getCategories } from '@/utils/course.js'
import { listKnowledgeBases } from '@/api/knowledgeBase.js'
import {
  createPreparation, generatePreparationLessons, generatePreparationOutline, generatePreparationQuestions,
  getPreparation, listPreparations, publishPreparation, savePreparationLessons, savePreparationOutline,
  savePreparationQuestions, updatePreparationConfig, uploadPreparationSources
} from '@/api/preparation.js'

const router = useRouter()
const narrow = useNarrowScreen()
const { resolvedTheme } = useTheme()
const configFormRef = ref()
const activeStep = ref(0)
const project = ref(null)
const REVIEW_STAGES = ['OUTLINE_REVIEW', 'LESSON_REVIEW', 'QUESTION_REVIEW']
// Edits in a review stage are saved as the draft of that stage, separately from moving to the next stage.
const draftEditable = computed(() => !!project.value?.id && project.value.projectStatus === 'DRAFT'
  && project.value.generationStatus !== 'RUNNING' && REVIEW_STAGES.includes(project.value.currentStage))
let applyingProject = false
const waitingForSources = ref(false)
let sourceWaitTimer = null, sourceWaitRun = 0
const recentDrafts = ref([])
const selectedDraftId = ref(null)
const categories = ref([])
const knowledgeBases = ref([])
const uploadFiles = ref([])
const uploadFileList = ref([])
const outline = reactive({ courseDescription: '', chapters: [] })
const lessons = ref([])
const questionGroups = ref([])
const activeLessonKey = ref('')
const openQuestionGroups = ref([])
const submitting = ref(false)
const publishing = ref(false)
const regenerating = ref(false)
const writeError = ref(null)
let pollTimer = null
let pollRun = 0
let lastShownGenerationErrorKey = ''
let lastProjectReadId = null
// Changes whenever the page moves to another draft, so A -> B -> A does not look unchanged.
let editingContext = 0

// Read failures here only add a notice: none of them may touch the draft being edited.
const { loading: categoriesLoading, loadFailed: categoriesFailed, guarded: guardedCategories } = useGuardedLoad()
const { loading: knowledgeBasesLoading, loadFailed: knowledgeBasesFailed, guarded: guardedKnowledgeBases } = useGuardedLoad()
const { loading: draftsLoading, loadFailed: draftsFailed, guarded: guardedDrafts } = useGuardedLoad()
const {
  loading: projectLoading,
  loadFailed: projectFailed,
  guarded: guardedProject,
  reset: resetProjectRead,
} = useGuardedLoad()

const defaultConfig = () => ({
  title: '', categoryId: null, description: '', difficulty: 'beginner', audience: '', totalHours: 32,
  chapterCount: 6, lessonsPerChapter: 3, teachingGoals: '', extraInstructions: '', knowledgeBaseIds: [],
  questionConfig: { countPerChapter: 5, types: ['SINGLE_CHOICE', 'TRUE_FALSE', 'SHORT_ANSWER'], difficulty: 'MEDIUM', instructions: '' }
})
const config = reactive(defaultConfig())
const configRules = {
  title: [{ required: true, message: '请输入课程名称', trigger: 'blur' }],
  categoryId: [{ required: true, message: '请选择课程分类', trigger: 'change' }],
  audience: [{ required: true, message: '请输入目标对象', trigger: 'blur' }]
}
const questionTypes = [
  { label: '单选题', value: 'SINGLE_CHOICE' }, { label: '多选题', value: 'MULTIPLE_CHOICE' },
  { label: '判断题', value: 'TRUE_FALSE' }, { label: '填空题', value: 'FILL_BLANK' }, { label: '简答题', value: 'SHORT_ANSWER' }
]

const isGenerating = computed(() => project.value?.generationStatus === 'RUNNING')
const generatingLabel = computed(() => {
  const stage = project.value?.currentStage
  if (stage === 'CONFIG') return '正在设计课程骨架'
  if (stage === 'OUTLINE_REVIEW') return '正在生成课时 Markdown'
  return '正在按章节生成题目'
})
const totalQuestions = computed(() => questionGroups.value.reduce((sum, group) => sum + (group.questions?.length || 0), 0))
// A draft that already has a category can still generate; only a required, unknown choice blocks.
const categoryUnavailable = computed(() => categoriesFailed.value && !config.categoryId)
const categoriesEmpty = computed(() => !categoriesLoading.value && !categoriesFailed.value && !categories.value.length)
// While a write is out, the page stays on the draft it belongs to.
const contextBusy = computed(() => submitting.value || publishing.value || regenerating.value)
const visibleWriteError = computed(() => (
  writeError.value?.projectId === (project.value?.id ?? null) ? writeError.value : null
))

function records(data) { return Array.isArray(data) ? data : data?.records || data?.items || data?.list || [] }
function newKey(prefix) { return `${prefix}-${Date.now()}-${Math.random().toString(16).slice(2)}` }
function stageLabel(stage) {
  return ({ CONFIG: '课程配置', OUTLINE_REVIEW: '审核骨架', LESSON_REVIEW: '审核课时', QUESTION_REVIEW: '审核题目', READY_TO_PUBLISH: '待发布', PUBLISHED: '已发布' })[stage] || stage
}
function stepFromStage(stage) {
  return ({ CONFIG: 0, OUTLINE_REVIEW: 1, LESSON_REVIEW: 2, QUESTION_REVIEW: 3, READY_TO_PUBLISH: 4, PUBLISHED: 4 })[stage] ?? 0
}
function sourceStatus(file) {
  const missing = file.missingPages?.length ? ` · 第 ${file.missingPages.join('、')} 页未取得文字` : ''
  return ({
    USABLE: { label: '可用', type: 'success' },
    PARTIAL: { label: `部分可用${missing}`, type: 'warning' },
    FAILED: { label: '未取得文字，生成时不使用', type: 'danger' },
  })[file.availability] || { label: `处理中 ${file.parseProgress || 0}%`, type: 'info' }
}
function typeLabel(type) { return questionTypes.find(item => item.value === type)?.label || type }

function loadCategories() {
  return guardedCategories(async (isCurrent) => {
    const res = requireSuccess(await getCategories())
    if (isCurrent()) categories.value = records(res.data)
  })
}
function loadKnowledgeBases() {
  return guardedKnowledgeBases(async (isCurrent) => {
    const res = requireSuccess(await listKnowledgeBases())
    if (isCurrent()) knowledgeBases.value = records(res.data)
  })
}
function loadRecentDrafts() {
  return guardedDrafts(async (isCurrent) => {
    const res = requireSuccess(await listPreparations())
    if (isCurrent()) recentDrafts.value = records(res.data).slice(0, 20)
  })
}
function loadInitialData() {
  return Promise.all([loadCategories(), loadKnowledgeBases(), loadRecentDrafts()])
}
function readProject(id) {
  lastProjectReadId = id
  return guardedProject(async (isCurrent) => {
    const res = requireSuccess(await getPreparation(id))
    if (isCurrent()) applyProject(res.data)
  })
}
function retryProject() {
  return readProject(lastProjectReadId)
}
async function resumeDraft(id) {
  if (!id) return
  await readProject(id)
  // Keep the picker on the draft actually on screen.
  if (projectFailed.value) selectedDraftId.value = project.value?.id ?? null
}
// Called before a write. A draft read still in flight would swap the page under that write,
// so it is dropped, and the returned target stays fixed for the whole request.
function pinEditingContext() {
  resetProjectRead()
  selectedDraftId.value = project.value?.id ?? null
  writeError.value = null
  return { id: project.value?.id ?? null, context: editingContext }
}
function isSameContext(target) {
  return target.context === editingContext
}
function reportWriteFailure(title, failure) {
  // Business failures arrive as resolved responses; only a thrown error can lack an answer.
  const answer = failure?.response?.data ?? (failure instanceof Error ? null : failure)
  const outcome = answer
    ? answer.msg || answer.message || '请求失败'
    : '没有收到服务器结果，操作可能已完成，也可能没有完成，系统不会自动重试'
  writeError.value = { projectId: project.value?.id ?? null, title, message: `${outcome}。当前页面内容已保留。` }
}
function applyProject(data) {
  applyingProject = true
  if (data.id !== project.value?.id) editingContext += 1
  project.value = data
  selectedDraftId.value = data.id
  Object.assign(config, defaultConfig(), data.config || {})
  config.questionConfig = { ...defaultConfig().questionConfig, ...(data.config?.questionConfig || {}) }
  config.knowledgeBaseIds = [...(data.knowledgeBaseIds || data.config?.knowledgeBaseIds || [])]
  Object.assign(outline, { courseDescription: data.outline?.courseDescription || '', chapters: structuredClone(data.outline?.chapters || []) })
  lessons.value = structuredClone(data.lessons || [])
  questionGroups.value = structuredClone(data.questions || [])
  activeLessonKey.value = lessons.value[0]?.lessonKey || ''
  openQuestionGroups.value = questionGroups.value.map(group => group.chapterKey)
  activeStep.value = stepFromStage(data.currentStage)
  if (data.generationStatus === 'RUNNING') {
    lastShownGenerationErrorKey = ''
    schedulePoll()
  }
  nextTick(() => {
    applyingProject = false
    restoreStageDraft()
  })
}
function stageContent(stage = project.value?.currentStage) {
  if (stage === 'OUTLINE_REVIEW') return JSON.parse(JSON.stringify({ courseDescription: outline.courseDescription, chapters: outline.chapters }))
  if (stage === 'LESSON_REVIEW') return JSON.parse(JSON.stringify(lessons.value))
  if (stage === 'QUESTION_REVIEW') return JSON.parse(JSON.stringify(questionGroups.value))
  return null
}
function saveStageDraft(id, stage, content) {
  const config = { silent: true }
  if (stage === 'OUTLINE_REVIEW') return savePreparationOutline(id, content, config)
  if (stage === 'LESSON_REVIEW') return savePreparationLessons(id, content, config)
  return savePreparationQuestions(id, content, config)
}
const draftSave = useAutosave({
  key: () => draftEditable.value ? `eduloop:preparation:${project.value.id}:${project.value.currentStage}` : '',
  snapshot: () => stageContent(),
  save: async () => {
    // The stage moved on (approve or generation); the explicit step already saved its content.
    if (!draftEditable.value) return true
    const id = project.value.id, stage = project.value.currentStage
    const res = await saveStageDraft(id, stage, stageContent(stage))
    // Keep the form as typed; only the bookkeeping fields follow the server.
    if (res?.code === '200' && project.value?.id === id) project.value = { ...project.value, version: res.data?.version, updatedAt: res.data?.updatedAt }
    return res?.code === '200'
  }
})
// A local copy that differs from the server draft is newer: put it back and send it.
function restoreStageDraft() {
  if (!draftEditable.value) return
  const local = draftSave.readLocal()
  if (!local || JSON.stringify(local) === JSON.stringify(stageContent())) { draftSave.clearLocal(); return }
  applyingProject = true
  if (project.value.currentStage === 'OUTLINE_REVIEW') Object.assign(outline, { courseDescription: local.courseDescription || '', chapters: local.chapters || [] })
  else if (project.value.currentStage === 'LESSON_REVIEW') { lessons.value = local; activeLessonKey.value = local[0]?.lessonKey || '' }
  else questionGroups.value = local
  nextTick(() => { applyingProject = false; draftSave.touch() })
  ElMessage.info('已恢复上次未保存的修改')
}
watch([outline, lessons, questionGroups], () => {
  if (!applyingProject && draftEditable.value) draftSave.touch()
}, { deep: true })
const warnBeforeLeave = event => {
  if (['pending', 'saving', 'error', 'offline'].includes(draftSave.state.value)) { event.preventDefault(); event.returnValue = '' }
}
window.addEventListener('beforeunload', warnBeforeLeave)
function startNewDraft() {
  if (contextBusy.value) return
  stopPoll(); stopSourceWait(); resetProjectRead(); project.value = null; selectedDraftId.value = null; activeStep.value = 0
  editingContext += 1
  writeError.value = null
  lastShownGenerationErrorKey = ''
  Object.assign(config, defaultConfig()); Object.assign(outline, { courseDescription: '', chapters: [] })
  lessons.value = []; questionGroups.value = []; uploadFiles.value = []; uploadFileList.value = []
}
async function refreshProject() {
  if (project.value?.id) await readProject(project.value.id)
}
function schedulePoll() {
  stopPoll()
  const id = project.value?.id
  const run = pollRun
  pollTimer = window.setTimeout(async () => {
    try {
      const res = await getPreparation(id)
      // A poll already in flight must not bring back a draft the user has left.
      if (run !== pollRun) return
      if (res.code !== '200') {
        schedulePoll()
        return
      }
      applyProject(res.data)
      if (res.data.generationStatus === 'FAILED') {
        const message = res.data.errorMessage || '生成失败'
        const errorKey = `${res.data.id}:${res.data.updatedAt || ''}:${message}`
        if (errorKey !== lastShownGenerationErrorKey) {
          lastShownGenerationErrorKey = errorKey
          ElMessage.error(message)
        }
      }
    } catch { if (run === pollRun) schedulePoll() }
  }, 1600)
}
function stopPoll() { pollRun += 1; if (pollTimer) window.clearTimeout(pollTimer); pollTimer = null }
// The teacher already asked for an outline: follow material processing and start once nothing is still pending.
// Only the source list is refreshed meanwhile, so form edits on screen are never overwritten.
function waitForSourcesThenGenerate(target) {
  stopSourceWait()
  waitingForSources.value = true
  const run = ++sourceWaitRun
  const tick = async () => {
    if (run !== sourceWaitRun || !isSameContext(target)) return
    try {
      const res = await getPreparation(target.id)
      if (run !== sourceWaitRun || !isSameContext(target)) return
      if (res.code === '200') {
        project.value = { ...project.value, sourceFiles: res.data.sourceFiles, sourcesReady: res.data.sourcesReady }
        if (!res.data.sourceFiles?.some(file => file.availability === 'PROCESSING')) {
          stopSourceWait()
          if (!res.data.sourcesReady) return ElMessage.error('上传的资料都没有取得可用文字，可到知识库补处理，或移除资料后继续')
          const started = await generatePreparationOutline(target.id)
          if (started.code !== '200') return reportWriteFailure('章节骨架未开始生成', started)
          if (isSameContext(target)) { applyProject(started.data); schedulePoll() }
          return
        }
      }
    } catch { /* transient: keep following */ }
    sourceWaitTimer = window.setTimeout(tick, 3000)
  }
  sourceWaitTimer = window.setTimeout(tick, 1500)
}
function stopSourceWait() { sourceWaitRun += 1; if (sourceWaitTimer) window.clearTimeout(sourceWaitTimer); sourceWaitTimer = null; waitingForSources.value = false }

function handleUploadChange(file) {
  if (file.raw && !uploadFiles.value.some(item => item.uid === file.uid)) uploadFiles.value.push(file.raw)
  uploadFileList.value = uploadFiles.value.map((raw, index) => ({ name: raw.name, uid: index, raw }))
}
function handleUploadRemove(file) {
  uploadFiles.value = uploadFiles.value.filter(raw => raw !== file.raw && raw.name !== file.name)
  uploadFileList.value = uploadFiles.value.map((raw, index) => ({ name: raw.name, uid: index, raw }))
}
async function saveConfigAndGenerateOutline() {
  try { await configFormRef.value.validate() } catch { return }
  if (!config.questionConfig.types.length) return ElMessage.warning('请至少选择一种题型')
  pinEditingContext()
  submitting.value = true
  try {
    let res = project.value?.id ? await updatePreparationConfig(project.value.id, config) : await createPreparation(config)
    if (res.code !== '200') return
    applyProject(res.data)
    if (uploadFiles.value.length) {
      res = await uploadPreparationSources(project.value.id, uploadFiles.value)
      if (res.code !== '200') return
      applyProject(res.data); uploadFiles.value = []; uploadFileList.value = []
    }
    const target = { id: project.value.id, context: editingContext }
    if (project.value.sourceFiles?.some(file => file.availability === 'PROCESSING')) return waitForSourcesThenGenerate(target)
    res = await generatePreparationOutline(project.value.id)
    if (res.code === '200') { applyProject(res.data); schedulePoll() }
  } catch (error) {
    reportWriteFailure('配置未保存或骨架未开始生成', error)
  } finally { submitting.value = false; loadRecentDrafts() }
}
// Regeneration is always a click: a failed or unanswered request is reported, never re-sent.
async function regenerate(generate, title) {
  if (contextBusy.value) return
  const target = pinEditingContext()
  if (!target.id) return
  regenerating.value = true
  try {
    const res = await generate(target.id)
    if (res.code !== '200') reportWriteFailure(title, res)
    else if (isSameContext(target)) { applyProject(res.data); schedulePoll() }
  } catch (error) {
    reportWriteFailure(title, error)
  } finally { regenerating.value = false }
}
const retryOutline = () => regenerate(generatePreparationOutline, '课程骨架未重新生成')
const retryLessons = () => regenerate(generatePreparationLessons, '课时未重新生成')
const retryQuestions = () => regenerate(generatePreparationQuestions, '章节题目未重新生成')

function addChapter() { outline.chapters.push({ chapterKey: newKey('chapter'), title: '新章节', description: '', lessons: [{ lessonKey: newKey('lesson'), title: '新课时', objectives: '', knowledgePoints: [], durationMinutes: 45 }] }) }
function removeChapter(index) { if (outline.chapters.length <= 1) return ElMessage.warning('至少保留一个章节'); outline.chapters.splice(index, 1) }
function addLesson(chapter) { chapter.lessons.push({ lessonKey: newKey('lesson'), title: '新课时', objectives: '', knowledgePoints: [], durationMinutes: 45 }) }
function removeLesson(chapter, index) { if (chapter.lessons.length <= 1) return ElMessage.warning('每章至少保留一个课时'); chapter.lessons.splice(index, 1) }
async function approveOutlineAndGenerateLessons() {
  if (!outline.chapters.length || outline.chapters.some(chapter => !chapter.title?.trim() || !chapter.lessons?.length || chapter.lessons.some(lesson => !lesson.title?.trim()))) return ElMessage.warning('请补全章节和课时名称')
  const target = pinEditingContext()
  submitting.value = true
  try {
    let res = await savePreparationOutline(target.id, outline)
    if (res.code !== '200') return
    draftSave.clearLocal()
    res = await generatePreparationLessons(target.id)
    if (res.code === '200' && isSameContext(target)) { applyProject(res.data); schedulePoll() }
  } catch (error) {
    reportWriteFailure('骨架未保存或课时未开始生成', error)
  } finally { submitting.value = false }
}
async function approveLessonsAndGenerateQuestions() {
  if (!lessons.value.length || lessons.value.some(lesson => !lesson.contentMd?.trim())) return ElMessage.warning('请确保每个课时都有 Markdown 内容')
  const target = pinEditingContext()
  submitting.value = true
  try {
    let res = await savePreparationLessons(target.id, lessons.value)
    if (res.code !== '200') return
    draftSave.clearLocal()
    res = await generatePreparationQuestions(target.id)
    if (res.code === '200' && isSameContext(target)) { applyProject(res.data); schedulePoll() }
  } catch (error) {
    reportWriteFailure('课时未保存或题目未开始生成', error)
  } finally { submitting.value = false }
}
async function approveQuestions() {
  if (!questionGroups.value.length || questionGroups.value.some(group => !group.questions?.length)) return ElMessage.warning('每个章节至少保留一道题')
  const target = pinEditingContext()
  submitting.value = true
  try {
    const res = await savePreparationQuestions(target.id, questionGroups.value)
    if (res.code === '200') draftSave.clearLocal()
    if (res.code === '200' && isSameContext(target)) applyProject(res.data)
  } catch (error) {
    reportWriteFailure('题目未保存', error)
  } finally { submitting.value = false }
}

const questionDialogVisible = ref(false)
const editingQuestion = ref(null)
const editingQuestionGroup = ref(null)
const editingQuestionIndex = ref(-1)
const editingQuestionIsNew = ref(false)
const editingAnswerText = ref('')
function isChoiceQuestion(type) { return ['SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'TRUE_FALSE'].includes(type) }
function editQuestion(group, question) {
  editingQuestionGroup.value = group; editingQuestionIndex.value = group.questions.indexOf(question); editingQuestionIsNew.value = false; editingQuestion.value = structuredClone(question)
  editingQuestion.value.options ||= []; editingAnswerText.value = (editingQuestion.value.answers || []).map(item => item.answerContent).join('\n'); questionDialogVisible.value = true
}
function addQuestion(group) {
  editingQuestionGroup.value = group; editingQuestionIndex.value = -1; editingQuestionIsNew.value = true
  editingQuestion.value = { content: '', type: 'SHORT_ANSWER', difficulty: 'MEDIUM', knowledgePoint: group.chapterTitle, analysis: '', options: [], answers: [] }
  editingAnswerText.value = ''; questionDialogVisible.value = true
}
function resetQuestionShape(type) {
  if (type === 'TRUE_FALSE') editingQuestion.value.options = [{ optionKey: 'A', optionContent: '正确', sortOrder: 1 }, { optionKey: 'B', optionContent: '错误', sortOrder: 2 }]
  else if (['SINGLE_CHOICE', 'MULTIPLE_CHOICE'].includes(type) && !editingQuestion.value.options.length) editingQuestion.value.options = ['A', 'B', 'C', 'D'].map((key, index) => ({ optionKey: key, optionContent: '', sortOrder: index + 1 }))
  else if (!isChoiceQuestion(type)) editingQuestion.value.options = []
}
function addOption() { const index = editingQuestion.value.options.length; editingQuestion.value.options.push({ optionKey: String.fromCharCode(65 + index), optionContent: '', sortOrder: index + 1 }) }
function saveQuestionEdit() {
  const question = editingQuestion.value
  if (!question.content?.trim()) return ElMessage.warning('请输入题干')
  const answers = editingAnswerText.value.split(/\r?\n|,/).map(item => item.trim()).filter(Boolean).map((answerContent, index) => ({ answerContent, sortOrder: index + 1 }))
  if (!answers.length) return ElMessage.warning('请输入答案')
  question.answers = answers
  question.options = isChoiceQuestion(question.type) ? (question.options || []).filter(item => item.optionContent?.trim()).map((item, index) => ({ ...item, sortOrder: index + 1 })) : []
  if (isChoiceQuestion(question.type) && question.options.length < 2) return ElMessage.warning('选择题至少需要两个选项')
  if (editingQuestionIsNew.value) editingQuestionGroup.value.questions.push(question)
  else if (editingQuestionIndex.value >= 0) editingQuestionGroup.value.questions.splice(editingQuestionIndex.value, 1, question)
  questionDialogVisible.value = false
}

async function publishCourse() {
  if (contextBusy.value) return
  const target = pinEditingContext()
  if (!target.id) return
  publishing.value = true
  try {
    const res = await publishPreparation(target.id)
    if (res.code !== '200') {
      reportWriteFailure('课程草稿未发布', res)
      return
    }
    ElMessage.success(`课程草稿已发布：${res.data.chaptersCreated}章 / ${res.data.lessonsCreated}课时 / ${res.data.questionsCreated}题`)
    // This result belongs to the target draft, so it may only change the page if that is still shown.
    if (!isSameContext(target)) return
    // Recorded before the re-read: if that fails, the publish button must not invite a second publish.
    project.value = { ...project.value, projectStatus: 'PUBLISHED', publishedCourseId: res.data.courseId ?? project.value.publishedCourseId }
    await readProject(target.id)
  } catch (error) {
    reportWriteFailure('课程草稿发布结果未确认', error)
  } finally { publishing.value = false }
}
function openPublishedCourse() { router.push(`/courses/${project.value.publishedCourseId}`) }

onMounted(loadInitialData)
onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', warnBeforeLeave)
  stopPoll()
  stopSourceWait()
  editingContext += 1
})
</script>

<style scoped>
.draft-select { width: min(280px, 100%); }
.context-lock-note { margin: 0; color: var(--text-subtle); font-size: var(--text-sm); }
.stage-panel { margin-top: var(--space-6); min-height: 480px; }
.stage-notice { margin-bottom: var(--space-4); }
.section-title { display: flex; justify-content: space-between; align-items: flex-end; flex-wrap: wrap; gap: var(--space-4); margin-bottom: var(--space-5); }
.section-title span { color: var(--accent); font-size: var(--text-xs); font-weight: 650; }
.section-title h3 { margin: var(--space-1) 0 0; font-size: var(--text-xl); }
.section-title p { margin: 0; color: var(--text-subtle); }
.inline-title { align-items: center; }
.form-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0 var(--space-4); }
.form-grid.two-columns { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.subsection { margin-top: var(--space-4); padding: var(--space-5); border: 1px solid var(--line-subtle); border-radius: var(--radius-lg); background: var(--surface-canvas); }
.subsection-heading { display: flex; align-items: baseline; flex-wrap: wrap; gap: var(--space-2) var(--space-3); margin-bottom: var(--space-4); }
.subsection-heading h4 { margin: 0; font-size: var(--text-lg); }
.subsection-heading span { color: var(--text-subtle); font-size: var(--text-sm); }
.source-status-list { margin-top: var(--space-3); padding: var(--space-3); background: var(--surface-base); border: 1px solid var(--line-subtle); border-radius: var(--radius-md); }
.source-wait { margin: 0 0 var(--space-2); color: var(--text-subtle); font-size: var(--text-sm); }
.source-error { flex-basis: 100%; color: var(--critical); }
.source-status-list > div { display: flex; justify-content: space-between; flex-wrap: wrap; gap: var(--space-2); margin-bottom: var(--space-2); overflow-wrap: anywhere; }
.draft-save-status { margin: 0 0 var(--space-3); color: var(--text-subtle); font-size: var(--text-xs); }
.draft-save-status.is-error, .draft-save-status.is-offline { color: var(--caution); }
.stage-actions { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: var(--space-2); padding: var(--space-6) 0 var(--space-2); }
.between-actions { justify-content: space-between; }
.between-actions > div { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.between-actions :deep(.el-button + .el-button) { margin-left: 0; }
.generation-banner { display: grid; grid-template-columns: minmax(250px, .7fr) 1.3fr; align-items: center; gap: var(--space-6); margin-top: var(--space-5); padding: var(--space-4) var(--space-5); background: var(--surface-accent); border: 1px solid var(--line-accent); border-radius: var(--radius-lg); }
.generation-banner strong, .generation-banner span { display: block; }
.generation-banner strong { color: var(--text-strong); }
.generation-banner span { margin-top: 2px; color: var(--text-body); font-size: var(--text-sm); }
.outline-list { display: grid; gap: var(--space-3); }
.chapter-editor { display: flex; flex-wrap: wrap; gap: var(--space-3); align-items: center; margin-bottom: var(--space-3); }
.chapter-title-input { flex: 1 1 220px; max-width: 520px; }
.order-badge { flex: 0 0 auto; width: 32px; height: 32px; display: grid; place-items: center; color: #fff; background: var(--accent-solid); border-radius: var(--radius-md); font-weight: 650; }
.lesson-skeleton-list { margin-top: var(--space-3); padding-left: 44px; }
.lesson-skeleton { display: grid; grid-template-columns: 55px minmax(0, 1fr) minmax(0, 1.3fr) 130px 40px; gap: var(--space-2); align-items: center; margin-bottom: var(--space-2); color: var(--text-subtle); }
.lesson-tabs { min-height: 590px; }
.lesson-tabs :deep(.el-tabs__header) { width: 230px; }
.lesson-tabs :deep(.el-tabs__content) { min-width: 0; }
.lesson-editor-heading { display: flex; gap: var(--space-3); align-items: center; margin-bottom: var(--space-3); }
.markdown-editor { height: 560px; }
.question-count { margin-left: var(--space-2); }
.publish-stage { display: grid; place-items: center; }
.publish-summary { max-width: 760px; text-align: center; }
.publish-summary > .el-icon { font-size: 56px; color: var(--positive); }
.publish-summary h3 { font-size: var(--text-2xl); margin: var(--space-3) 0 var(--space-2); }
.publish-summary p { color: var(--text-subtle); line-height: 1.7; }
.summary-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-3); margin: var(--space-6) 0; }
.summary-grid div { padding: var(--space-5) var(--space-3); background: var(--surface-canvas); border: 1px solid var(--line-subtle); border-radius: var(--radius-lg); }
.summary-grid strong, .summary-grid span { display: block; }
.summary-grid strong { color: var(--text-strong); font-size: var(--text-2xl); font-weight: 650; }
.summary-grid span { margin-top: 2px; color: var(--text-subtle); }
.option-editor { width: 100%; }
.option-editor > div { display: flex; gap: var(--space-2); margin-bottom: var(--space-2); }
.option-key { flex: 0 0 70px; width: 70px; }
@media (max-width: 1100px) {
  .form-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .lesson-skeleton { grid-template-columns: 45px minmax(0, 1fr) minmax(0, 1fr); }
  .lesson-skeleton > :nth-child(n+4) { grid-column: auto; }
}
@media (max-width: 860px) {
  .stage-steps :deep(.el-step__description) { display: none; }
  .stage-steps :deep(.el-step__title) { font-size: var(--text-xs); line-height: 1.4; }
}
@media (max-width: 720px) {
  .form-grid, .form-grid.two-columns { grid-template-columns: minmax(0, 1fr); }
  .generation-banner { grid-template-columns: minmax(0, 1fr); gap: var(--space-3); }
  .summary-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .lesson-skeleton-list { padding-left: 0; }
  .lesson-skeleton { grid-template-columns: minmax(0, 1fr); }
  .lesson-tabs :deep(.el-tabs__header) { width: 120px; }
  .draft-select { width: 100%; }
}
</style>
