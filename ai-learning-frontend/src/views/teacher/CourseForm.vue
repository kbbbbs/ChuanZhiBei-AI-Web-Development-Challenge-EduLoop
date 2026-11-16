<template>
  <div class="course-form workspace-page workspace-page--narrow">
    <PageHeader
      eyebrow="课程与班级"
      :title="isEdit ? '编辑课程' : '新建课程'"
      :description="isEdit ? '修改课程信息。章节和课时在课程详情中维护。' : '填写基本信息；上传课件时会按标题自动生成章节和课时。'"
    />

    <ErrorNotice
      v-if="loadFailed"
      title="课程详情未加载"
      message="为避免用空白内容覆盖原课程，编辑和保存已暂停。"
      retry-label="重新加载"
      :busy="loading"
      @retry="retryCourse"
    />
    <ErrorNotice
      v-if="categoriesFailed"
      title="课程分类未加载"
      :message="isEdit ? '可以保留现有分类继续保存；需要更换分类时请重试。' : '分类是必填项，加载成功后才能提交。'"
      retry-label="重新加载"
      :busy="categoriesLoading"
      @retry="loadCategories"
    />

    <section v-loading="loading" class="content-panel" aria-label="课程信息">
      <el-form :model="form" :rules="rules" :disabled="formLocked" ref="formRef" label-position="top" @submit.prevent>
        <el-form-item label="课程名称" prop="title">
          <el-input v-model="form.title" placeholder="请输入课程名称" />
        </el-form-item>

        <div class="field-pair">
          <el-form-item label="课程分类" prop="categoryId">
            <el-select v-model="form.categoryId" :loading="categoriesLoading" placeholder="请选择分类">
              <el-option v-for="cat in categories" :key="cat.id" :label="cat.name" :value="cat.id" />
            </el-select>
            <p v-if="categoriesEmpty" class="field-hint">暂无课程分类，请先在分类管理中创建。</p>
          </el-form-item>

          <el-form-item label="难度" prop="difficulty">
            <el-select v-model="form.difficulty" placeholder="请选择难度">
              <el-option label="入门" value="beginner" />
              <el-option label="基础" value="intermediate" />
              <el-option label="进阶" value="advanced" />
            </el-select>
          </el-form-item>
        </div>

        <el-form-item label="课程简介" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="4" placeholder="请输入课程简介" />
        </el-form-item>

        <el-form-item label="课程封面">
          <el-input v-model="form.coverUrl" placeholder="请输入封面URL" />
        </el-form-item>

        <el-form-item v-if="!isEdit" label="导入课件">
          <el-upload
            ref="uploadRef"
            :auto-upload="false"
            multiple
            :limit="10"
            accept=".ppt,.pptx,.pdf"
            :on-change="handleFileChange"
            :on-remove="handleFileRemove"
            :on-exceed="handleFileExceed"
            :file-list="fileList"
          >
            <template #trigger>
              <el-button>选择文件</el-button>
            </template>
            <template #tip>
              <div class="el-upload__tip">可选，上传 PPT/PPTX/PDF 文件，将根据标题自动生成章节和课时。支持多选。</div>
            </template>
          </el-upload>
        </el-form-item>

        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio :label="2">草稿</el-radio>
            <el-radio :label="1">发布</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item v-if="form.status === 1" label="发布通知">
          <div class="notice-option">
            <el-checkbox v-model="form.publishNotice">同时发布一条课程通知</el-checkbox>
            <span>通知将作为全站课程通知展示给学生。</span>
          </div>
        </el-form-item>
      </el-form>

      <div class="form-actions">
        <el-button @click="handleCancel">取消</el-button>
        <el-button type="primary" :loading="submitLoading" :disabled="!canSubmit" @click="handleSubmit">提交</el-button>
      </div>
    </section>
  </div>
</template>

<script setup>
import { computed, ref, reactive, onMounted, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { getCourseById, addCourse, addCourseWithOutline, updateCourse, getCategories } from '@/utils/course'
import { currentUserId, requireSuccess } from '@/utils/apiHelpers'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const formRef = ref(null)
const uploadRef = ref(null)

const editingId = computed(() => {
  const id = Number(route.query.id)
  return Number.isFinite(id) && id > 0 ? id : null
})
const isEdit = computed(() => editingId.value !== null)
const { loading, loadFailed, guarded, reset: resetCourseLoad } = useGuardedLoad()
const {
  loading: categoriesLoading,
  loadFailed: categoriesFailed,
  guarded: guardedCategories,
} = useGuardedLoad()
// The course whose saved data is in the form. An update sends every field, so saving
// anything else would overwrite that course with the blank defaults.
const loadedCourseId = ref(null)
const formLocked = computed(() => isEdit.value && loadedCourseId.value !== editingId.value)
const canSubmit = computed(() => (isEdit.value ? !formLocked.value : !categoriesFailed.value))
const submitLoading = ref(false)
const categories = ref([])
const categoriesEmpty = computed(() => !categoriesLoading.value && !categoriesFailed.value && !categories.value.length)
const selectedFiles = ref([])
const fileList = ref([])

const defaultForm = () => ({
  title: '',
  categoryId: null,
  teacherId: currentUserId(userStore),
  difficulty: 'beginner',
  description: '',
  coverUrl: '',
  status: 1,
  publishNotice: false
})

const form = reactive({
  ...defaultForm()
})

const rules = {
  title: [{ required: true, message: '请输入课程名称', trigger: 'blur' }],
  categoryId: [{ required: true, message: '请选择分类', trigger: 'change' }],
  difficulty: [{ required: true, message: '请选择难度', trigger: 'change' }],
}

const loadCategories = () => guardedCategories(async (isCurrent) => {
  const res = requireSuccess(await getCategories())
  if (isCurrent()) categories.value = Array.isArray(res.data) ? res.data : []
})

const loadCourse = (id) => guarded(async (isCurrent) => {
  const res = requireSuccess(await getCourseById(id))
  if (!isCurrent()) return
  const course = res.data
  if (!course || typeof course !== 'object' || Array.isArray(course) || String(course.id ?? id) !== String(id)) {
    throw new Error('课程详情无效')
  }
  Object.assign(form, course)
  loadedCourseId.value = id
})

const retryCourse = () => loadCourse(editingId.value)

const handleSubmit = async () => {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }

  // Checked after validation, which awaits, so a route change cannot redirect this save.
  if (!canSubmit.value) return
  const courseId = editingId.value
  const data = { ...form }
  let res

  submitLoading.value = true
  try {
    if (courseId) {
      res = await updateCourse(courseId, data)
    } else if (selectedFiles.value.length) {
      res = await addCourseWithOutline(data, selectedFiles.value)
    } else {
      res = await addCourse(data)
    }

    if (res.code === '200') {
      const result = res.data || {}
      const noticeSuffix = data.publishNotice ? '，通知已同步发布' : ''
      if (!courseId && selectedFiles.value.length) {
        const chaptersCreated = result.chaptersCreated || 0
        const lessonsCreated = result.lessonsCreated || 0
        const warnings = Array.isArray(result.warnings) ? result.warnings.filter(Boolean) : []
        ElMessage.success(`创建成功，已生成 ${chaptersCreated} 个章节 / ${lessonsCreated} 个课时${noticeSuffix}`)
        if (warnings.length) {
          ElMessage.warning(warnings[0])
        }
        router.push(`/courses/${result.courseId || ''}`)
      } else {
        ElMessage.success(`${courseId ? '修改成功' : '创建成功'}${noticeSuffix}`)
        router.push('/courses')
      }
    }
  } catch (e) {
    // 全局已提示
  } finally {
    submitLoading.value = false
  }
}

const handleCancel = () => {
  router.back()
}

const handleFileChange = (uploadFile) => {
  const raw = uploadFile?.raw
  if (raw) {
    selectedFiles.value.push(raw)
    fileList.value = [...selectedFiles.value].map((f, i) => ({ name: f.name, uid: i }))
  }
}

const handleFileRemove = (uploadFile) => {
  const idx = selectedFiles.value.findIndex(f => f.name === (uploadFile?.name || ''))
  if (idx >= 0) selectedFiles.value.splice(idx, 1)
  fileList.value = [...selectedFiles.value].map((f, i) => ({ name: f.name, uid: i }))
}

const handleFileExceed = () => {
  ElMessage.warning('最多上传 10 个文件')
}

onMounted(() => {
  loadCategories()
})

watch(
  editingId,
  (id) => {
    resetCourseLoad()
    loadedCourseId.value = null
    formRef.value?.clearValidate?.()
    Object.assign(form, defaultForm())
    selectedFiles.value = []
    fileList.value = []
    uploadRef.value?.clearFiles?.()

    if (id) loadCourse(id)
  },
  { immediate: true }
)

watch(
  () => form.status,
  (status) => {
    if (status !== 1) {
      form.publishNotice = false
    }
  }
)
</script>

<style scoped>
.field-pair {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-4);
}

.notice-option {
  display: flex;
  flex-direction: column;
  color: var(--text-subtle);
  line-height: 1.5;
}

.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
  padding-top: var(--space-4);
  border-top: 1px solid var(--line-subtle);
}

.form-actions .el-button + .el-button {
  margin-left: 0;
}

@media (max-width: 560px) {
  .field-pair {
    grid-template-columns: minmax(0, 1fr);
    gap: 0;
  }
}
</style>
