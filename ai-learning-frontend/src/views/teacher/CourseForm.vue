<template>
  <div class="course-form workspace-page workspace-page--narrow">
    <PageHeader
      eyebrow="课程与班级"
      :title="isEdit ? '编辑课程' : '新建课程'"
      :description="isEdit ? '修改课程信息与发布状态。' : '先保存课程信息，再上传资料并准备课程内容。'"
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

        <el-form-item v-if="isEdit" label="状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio :label="2">草稿</el-radio>
            <el-radio :label="1">发布</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item v-if="isEdit && form.status === 1" label="发布通知">
          <div class="notice-option">
            <el-checkbox v-model="form.publishNotice">同时发布一条课程通知</el-checkbox>
            <span>通知将作为全站课程通知展示给学生。</span>
          </div>
        </el-form-item>
      </el-form>

      <div class="form-actions">
        <el-button @click="handleCancel">{{ isEdit ? '返回课程' : '返回列表' }}</el-button>
        <el-button v-if="!isEdit" :loading="submitLoading" :disabled="!canSubmit" @click="handleSubmit(true)">保存草稿并退出</el-button>
        <el-button type="primary" :loading="submitLoading" :disabled="!canSubmit" @click="handleSubmit(false)">{{ isEdit ? '保存课程设置' : '下一步，上传资料' }}</el-button>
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

const handleSubmit = async (exitAfterSave = false) => {
  if (submitLoading.value) return
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }

  // Checked after validation, which awaits, so a route change cannot redirect this save.
  if (!canSubmit.value) return
  const courseId = editingId.value
  const data = { ...form, ...(!courseId ? { status: 2, publishNotice: false, creationKey: creationKey.value } : {}) }
  let res

  submitLoading.value = true
  try {
    if (courseId) {
      res = await updateCourse(courseId, data)
    } else {
      res = await addCourse(data)
    }

    requireSuccess(res)
    if (courseId) {
      ElMessage.success(data.publishNotice ? '课程已保存，通知已发布' : '课程设置已保存')
      router.push({ path: `/courses/${courseId}`, query: { tab: 'settings' } })
    } else {
      const id = Number(res.data?.id || res.data?.courseId)
      if (!id) throw new Error('课程保存结果缺少课程编号，请重试')
      try { localStorage.removeItem(draftStorageKey) } catch { /* Storage unavailable. */ }
      ElMessage.success('课程草稿已保存')
      router.replace(exitAfterSave ? '/courses' : { path: `/courses/${id}`, query: { setup: 'materials' } })
    }
  } catch (e) {
    ElMessage.error(e.message || '课程保存失败，填写内容已保留，可重试')
  } finally {
    submitLoading.value = false
  }
}

const handleCancel = () => {
  router.push(isEdit.value ? `/courses/${editingId.value}` : '/courses')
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
.course-steps { margin: 12px 0 24px; }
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
