<template>
  <div class="course-form workspace-page workspace-page--narrow">
    <PageHeader v-if="!creationStep"
      eyebrow="课程与班级"
      :title="isEdit ? '编辑信息' : '新建课程'"
      :description="isEdit ? '修改课程名称、分类、简介和封面等基本信息。' : '先保存课程信息，再上传资料并准备课程内容。'"
    />

    <el-steps v-if="!isEdit" :active="0" align-center class="course-steps">
      <el-step title="基本信息" /><el-step title="课程资料" /><el-step title="课程内容" />
    </el-steps>
    <p v-if="!isEdit" class="field-hint" role="status">填写内容自动暂存，课程以草稿保存。</p>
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
      <el-form :model="form" :rules="rules" :disabled="formLocked || submitLoading" ref="formRef" label-position="top" @submit.prevent>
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

      </el-form>

      <div class="form-actions">
        <el-button :loading="submitLoading" :disabled="submitLoading" @click="handleExit">退出</el-button>
        <el-button type="primary" :loading="submitLoading" :disabled="!canSubmit" @click="handleSubmit(false)">{{ isEdit && !creationStep ? '保存基本信息' : '下一步' }}</el-button>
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
import { getCourseById, addCourse, updateCourse, getCategories } from '@/utils/course'
import { currentUserId, requireSuccess } from '@/utils/apiHelpers'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const formRef = ref(null)
const props = defineProps({ courseId: Number, creationStep: Boolean })
const emit = defineEmits(['saved'])
const returnPath = computed(() => {
  const destination = String(route.query.returnTo || '')
  return /^\/courses(?:\/drafts)?(?:\?.*)?$/.test(destination) ? destination : '/courses'
})

const editingId = computed(() => {
  const id = Number(props.courseId || route.query.id)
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
let savedBasicFields = ''
const formLocked = computed(() => isEdit.value && loadedCourseId.value !== editingId.value)
const canSubmit = computed(() => (isEdit.value ? !formLocked.value : !categoriesFailed.value))
const submitLoading = ref(false)
const categories = ref([])
const categoriesEmpty = computed(() => !categoriesLoading.value && !categoriesFailed.value && !categories.value.length)
const draftStorageKey = `eduloop:course-create:${currentUserId(userStore)}`
const creationKey = ref(crypto.randomUUID())
function restoreCreateDraft() {
  try {
    const saved = JSON.parse(localStorage.getItem(draftStorageKey) || 'null')
    if (saved?.form) Object.assign(form, saved.form, { status: 2, publishNotice: false })
    if (saved?.creationKey) creationKey.value = saved.creationKey
  } catch { /* A new draft remains usable if browser storage is unavailable. */ }
}
function persistCreateDraft() {
  if (isEdit.value) return
  try { localStorage.setItem(draftStorageKey, JSON.stringify({ form: { ...form }, creationKey: creationKey.value })) } catch { /* Keep the current form available. */ }
}

const defaultForm = () => ({
  title: '',
  categoryId: null,
  teacherId: currentUserId(userStore),
  difficulty: 'beginner',
  description: '',
  coverUrl: '',
  status: 2,
  publishNotice: false
})

const form = reactive({
  ...defaultForm()
})

function basicFields() {
  return {
    title: form.title, categoryId: form.categoryId, teacherId: form.teacherId,
    difficulty: form.difficulty, description: form.description, coverUrl: form.coverUrl,
  }
}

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
  savedBasicFields = JSON.stringify(basicFields())
  loadedCourseId.value = id
})

const retryCourse = () => loadCourse(editingId.value)

const handleSubmit = async (exitAfterSave = false, notifyParent = true) => {
  if (submitLoading.value) return false
  submitLoading.value = true
  try {
    try {
      await formRef.value.validate()
    } catch {
      return false
    }

    // Checked after validation, which awaits, so a route change cannot redirect this save.
    if (!canSubmit.value) return false
    const courseId = editingId.value
    const fields = basicFields()
    const data = courseId ? fields : { ...fields, status: 2, publishNotice: false, creationKey: creationKey.value }
    const res = requireSuccess(await (courseId ? updateCourse(courseId, data) : addCourse(data)))

    if (courseId) {
      savedBasicFields = JSON.stringify(fields)
      ElMessage.success('基本信息已保存')
      if (!notifyParent) return true
      if (props.creationStep) emit('saved', { exit: exitAfterSave })
      else router.push(returnPath.value)
    } else {
      const id = Number(res.data?.id || res.data?.courseId)
      if (!id) throw new Error('课程保存结果缺少课程编号，请重试')
      try { localStorage.removeItem(draftStorageKey) } catch { /* Storage unavailable. */ }
      ElMessage.success('课程草稿已保存')
      router.replace(exitAfterSave ? '/courses/drafts' : { path: `/courses/${id}`, query: { setup: 'materials' } })
    }
    return true
  } catch (e) {
    ElMessage.error(e.message || '课程保存失败，填写内容已保留，可重试')
    return false
  } finally {
    submitLoading.value = false
  }
}

function saveForNavigation() {
  if (formLocked.value || submitLoading.value) return false
  if (JSON.stringify(basicFields()) === savedBasicFields) return true
  return handleSubmit(false, false)
}

defineExpose({ saveForNavigation })

const handleExit = async () => {
  if (isEdit.value && !props.creationStep) return router.push(returnPath.value)
  if (!isEdit.value && (!form.title.trim() || !form.categoryId || !form.difficulty)) {
    persistCreateDraft()
    return router.push('/courses/drafts')
  }
  await handleSubmit(true)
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
    if (id) loadCourse(id)
    else restoreCreateDraft()
  },
  { immediate: true }
)

watch(form, persistCreateDraft, { deep: true })

</script>

<style scoped>
.course-form { padding-bottom: 96px; }
.course-steps { margin: 12px 0 24px; }
.field-pair {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-4);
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
