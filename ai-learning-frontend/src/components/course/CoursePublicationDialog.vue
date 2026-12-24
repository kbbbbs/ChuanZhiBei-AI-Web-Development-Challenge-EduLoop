<template>
  <el-dialog :model-value="modelValue" :title="administrative ? '调整教学班' : published ? '调整开放范围' : '发布课程'" width="min(720px, 95vw)" :close-on-click-modal="!saving" :close-on-press-escape="!saving" :show-close="!saving" @update:model-value="emit('update:modelValue', $event)">
    <p class="course-title">{{ courseTitle }}</p>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <div v-loading="loading" class="publication-classes">
      <el-table v-if="classes.length" :data="classes" row-key="id">
        <el-table-column label="选择" width="60" fixed="left">
          <template #default="{ row }"><el-checkbox :model-value="selectedIds.includes(row.id)" :aria-label="`选择${row.className}`" :disabled="loading || saving || stale" @change="selectClass(row.id, $event)" /></template>
        </el-table-column>
        <el-table-column prop="className" label="教学班" min-width="140" />
        <el-table-column prop="semester" label="学期" min-width="130" />
        <el-table-column prop="studentCount" label="学生人数" width="100" />
      </el-table>
      <el-empty v-else-if="!loading && !error" :description="administrative ? '本课程还没有教学班，请先在教学班管理中创建' : '本课程还没有教学班。教学班由管理员创建，请联系管理员为本课程开设教学班后再发布'" />
    </div>
    <div v-if="loaded" class="scope-summary" aria-live="polite">
      <strong>已选 {{ selectedIds.length }} 个教学班</strong>
      <span v-if="added.length">新增{{ names(added) }}</span>
      <span v-if="removed.length" class="removal">移除{{ names(removed) }}</span>
      <p>{{ administrative || published ? '调整开放范围不改变教学内容版本。' : '发布后，所选班级可以进入课程。' }}{{ removed.length ? '移除的班级将失去本课程的访问权限。' : '' }}</p>
    </div>
    <template #footer>
      <el-button :disabled="saving" @click="emit('update:modelValue', false)">取消</el-button>
      <el-button v-if="error" :loading="loading" :disabled="saving" @click="load(true)">重新加载</el-button>
      <el-button type="primary" :loading="saving" :disabled="loading || !loaded || stale || (!administrative && !selectedIds.length)" @click="save">{{ administrative ? '保存开放范围' : published ? '保存开放范围' : '确认发布' }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { getCoursePublication, publishCourse, updateCoursePublication } from '@/utils/course'
import { requireSuccess } from '@/utils/apiHelpers'

const props = defineProps({
  modelValue: Boolean,
  courseId: Number,
  courseTitle: { type: String, default: '' },
  administrative: Boolean,
  published: Boolean,
})
const emit = defineEmits(['update:modelValue', 'saved'])
const classes = ref([]), selectedIds = ref([]), workflowVersion = ref(null)
const loading = ref(false), saving = ref(false), loaded = ref(false), stale = ref(false), error = ref('')
const initialIds = ref([])
const added = computed(() => selectedIds.value.filter(id => !initialIds.value.includes(id)))
const removed = computed(() => initialIds.value.filter(id => !selectedIds.value.includes(id)))
const names = ids => ids.map(id => classes.value.find(row => row.id === id)?.className || '教学班 #' + id).join('、')
let readRun = 0

watch(() => [props.modelValue, props.courseId], ([open]) => {
  readRun += 1
  if (!open) return
  classes.value = []
  selectedIds.value = []
  initialIds.value = []
  workflowVersion.value = null
  loaded.value = false
  stale.value = false
  error.value = ''
  load()
})

async function load(keepSelection = false) {
  const run = ++readRun
  const id = props.courseId
  loading.value = true
  error.value = ''
  try {
    const response = requireSuccess(await getCoursePublication(id))
    if (run !== readRun || !props.modelValue || id !== props.courseId) return
    const { classes: options, classIds, courseId } = response.data
    if (!Array.isArray(options) || !Array.isArray(classIds) || (courseId != null && courseId !== id)) {
      throw Error('无法核对课程和开放范围，请重新加载。')
    }
    // A concurrent edit can add other classes. Reapply only this user's changes.
    const candidates = new Set(options.map(item => item.id))
    const next = new Set(classIds)
    if (keepSelection && loaded.value) {
      for (const value of added.value) if (candidates.has(value)) next.add(value)
      for (const value of removed.value) next.delete(value)
    }
    classes.value = options
    initialIds.value = [...classIds]
    selectedIds.value = [...next]
    workflowVersion.value = response.data.workflowVersion
    loaded.value = true
    stale.value = false
  } catch (problem) {
    if (run === readRun) {
      stale.value = true
      error.value = problem.message || '教学班未加载，请重试'
    }
  } finally {
    if (run === readRun) loading.value = false
  }
}

function selectClass(id, selected) {
  selectedIds.value = selected ? [...selectedIds.value, id] : selectedIds.value.filter(value => value !== id)
}

async function save() {
  if (saving.value || loading.value || stale.value || !loaded.value || (!props.administrative && !selectedIds.value.length)) return
  saving.value = true
  error.value = ''
  try {
    const operation = props.administrative ? updateCoursePublication : publishCourse
    const response = await operation(props.courseId, { classIds: [...selectedIds.value].sort((a, b) => a - b), workflowVersion: workflowVersion.value })
    if (String(response?.code) === '409') stale.value = true
    requireSuccess(response)
    ElMessage.success(props.administrative ? '教学班开放范围已保存' : props.published ? '发布范围已保存' : '课程已发布')
    emit('update:modelValue', false)
    emit('saved')
  } catch (problem) {
    if (problem.response?.status === 409) stale.value = true
    error.value = stale.value ? '开放范围已变化。请重新加载，核对合并后的班级再保存。' : problem.message || '保存失败，已保留选择，请重试'
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.publication-classes { min-height: 100px; margin-top: 16px; }
.course-title { font-size: 16px; font-weight: 600; color: var(--text-strong); margin: 0; overflow-wrap: anywhere; }
.scope-summary { display:flex; flex-wrap:wrap; gap:6px 16px; margin-top:14px; color: var(--text-body); overflow-wrap:anywhere; }
.scope-summary p { width:100%; margin:0; color:var(--text-subtle); line-height:1.6; }
.removal { color:var(--el-color-danger); }
</style>
