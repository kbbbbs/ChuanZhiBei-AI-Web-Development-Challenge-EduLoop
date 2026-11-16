<template>
  <section class="course-setup" v-loading="loading">
    <el-steps :active="stepIndex" align-center data-testid="course-creation-steps">
      <el-step title="基本信息" /><el-step title="课程资料" /><el-step title="课程内容" />
    </el-steps>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon>
      <el-button link @click="load">重新加载进度</el-button>
    </el-alert>
    <template v-if="workflow">
      <CourseForm v-if="workflow.setupStage === 'BASIC'" :course-id="courseId" creation-step @saved="basicSaved" />
      <template v-else-if="workflow.setupStage === 'MATERIALS'">
        <TeacherKnowledgeBase :key="courseId" :course-id="courseId" workspace-tab="documents" embedded />
        <div class="setup-actions">
          <el-button :disabled="saving" @click="setStep('BASIC')">返回基本信息</el-button>
          <el-button :disabled="saving" @click="exitDraft">保存草稿并退出</el-button>
          <el-button type="primary" :loading="saving" @click="setStep('CONTENT')">下一步，准备课程内容</el-button>
        </div>
      </template>
      <template v-else>
        <div v-if="!workflow.contentMode" class="content-choices">
          <el-button type="primary" :disabled="saving" @click="selectMode('AI')">一键生成课程内容</el-button>
          <el-button :disabled="saving" @click="openImport">按课件页面组织课程</el-button>
          <el-button :disabled="saving" @click="selectMode('MANUAL')">手动维护</el-button>
        </div>
        <IntelligentResourceGen
          v-else-if="workflow.contentMode === 'AI'"
          ref="preparationRef"
          :course-id="courseId"
          :initial-project-id="workflow.preparationId"
          creation-mode
          embedded
          @project-change="projectChanged"
          @materials="setStep('MATERIALS')"
        />
        <el-result v-else-if="workflow.contentMode === 'IMPORT'" icon="success" title="课件内容已组织完成" sub-title="完成创建后，可在课程详情中维护章节与课时。" />
        <p v-else class="manual-note">完成创建后，可在课程详情中手动添加章节和课时。</p>
        <div class="setup-actions">
          <el-button :disabled="saving" @click="setStep('MATERIALS')">返回课程资料</el-button>
          <el-button v-if="workflow.contentMode" :disabled="saving" @click="selectMode(null)">更换准备方式</el-button>
          <el-button :disabled="saving" @click="exitDraft">保存草稿并退出</el-button>
          <el-button v-if="canComplete" type="primary" :loading="saving" @click="finishSetup">完成创建</el-button>
        </div>
      </template>
    </template>

    <el-dialog v-model="importVisible" title="按课件页面组织课程" width="min(660px, 95vw)" :close-on-click-modal="!importing" :close-on-press-escape="!importing" :show-close="!importing">
      <p>每份课件建立一个章节，每页建立一个课时。资料将追加到当前课程。</p>
      <el-alert v-if="importError" :title="importError" type="error" :closable="false" />
      <el-table :data="importFiles" v-loading="loadingFiles" @selection-change="selectedFiles = $event">
        <el-table-column type="selection" width="45" />
        <el-table-column label="已上传课件"><template #default="{row}">{{ row.title || row.file_name }}</template></el-table-column>
        <el-table-column label="页数" width="80"><template #default="{row}">{{ row.page_count || '—' }}</template></el-table-column>
      </el-table>
      <el-empty v-if="!loadingFiles && !importFiles.length && !importError" description="请先在课程资料上传 PDF 或 PPTX 课件" />
      <template #footer><el-button :disabled="importing" @click="importVisible = false">取消</el-button><el-button type="primary" :disabled="!selectedFiles.length" :loading="importing" @click="importMaterials">组织章节与课时</el-button></template>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import CourseForm from '@/views/teacher/CourseForm.vue'
import TeacherKnowledgeBase from '@/views/teacher/TeacherKnowledgeBase.vue'
import IntelligentResourceGen from '@/views/teacher/IntelligentResourceGen.vue'
import request from '@/utils/request'
import { requireSuccess } from '@/utils/apiHelpers'
import { listDocuments, ragList, unwrapRag } from '@/api/rag'

const props = defineProps({ courseId: { type: Number, required: true } })
const emit = defineEmits(['updated'])
const router = useRouter()
const workflow = ref(null), loading = ref(false), saving = ref(false), error = ref('')
const preparationRef = ref(null), aiApplied = ref(false), activeProjectId = ref(null)
const stepIndex = computed(() => ['BASIC', 'MATERIALS', 'CONTENT'].indexOf(workflow.value?.setupStage))
const canComplete = computed(() => ['MANUAL', 'IMPORT'].includes(workflow.value?.contentMode) || (workflow.value?.contentMode === 'AI' && aiApplied.value))
const importVisible = ref(false), loadingFiles = ref(false), importing = ref(false), importError = ref('')
const importFiles = ref([]), selectedFiles = ref([])
let importKey = '', projectSave = Promise.resolve(true)

async function load() {
  loading.value = true; error.value = ''
  try {
    workflow.value = requireSuccess(await request.get(`/courses/${props.courseId}/setup`)).data
    if (workflow.value.setupStage === 'COMPLETED') return router.replace('/courses')
    if (activeProjectId.value) projectSave = persistProject()
    return true
  } catch (problem) { error.value = problem.message || '创建进度未加载，请重试'; return false }
  finally { loading.value = false }
}
async function saveWorkflow(changes) {
  saving.value = true; error.value = ''
  try {
    const data = { setupStage: workflow.value.setupStage, contentMode: workflow.value.contentMode, preparationId: workflow.value.preparationId, ...changes, workflowVersion: workflow.value.workflowVersion }
    workflow.value = requireSuccess(await request.put(`/courses/${props.courseId}/setup`, data)).data
    return true
  } catch (problem) { error.value = problem.message || '创建进度未保存，请重试'; return false }
  finally { saving.value = false }
}
async function flushPreparation() {
  if (!await projectSave) return false
  if (preparationRef.value && !await preparationRef.value.flushDraft()) {
    ElMessage.warning('当前备课修改尚未保存，请完成保存后重试')
    return false
  }
  // Flushing configuration can create a preparation and queue its course association.
  return await projectSave
}
async function setStep(stage) {
  if (!await flushPreparation() || !await saveWorkflow({ setupStage: stage })) return
  await router.replace({ path: `/courses/${props.courseId}`, query: { setup: stage.toLowerCase() } })
}
async function basicSaved({ exit }) {
  if (!await load()) return
  if (exit) return exitDraft()
  await setStep('MATERIALS')
}
async function selectMode(mode) {
  if (!await flushPreparation()) return
  await saveWorkflow({ contentMode: mode })
}
function projectChanged(state) {
  aiApplied.value = state.applied
  activeProjectId.value = state.id
  projectSave = projectSave.then(persistProject)
}
async function persistProject() {
  if (Number(workflow.value.preparationId) === Number(activeProjectId.value)) return true
  return saveWorkflow({ preparationId: activeProjectId.value })
}
async function exitDraft() {
  if (!await flushPreparation()) return
  await router.push('/courses/drafts')
}
async function finishSetup() {
  if (!canComplete.value || !await flushPreparation()) return
  saving.value = true; error.value = ''
  try {
    requireSuccess(await request.post(`/courses/${props.courseId}/complete`, { workflowVersion: workflow.value.workflowVersion }))
    ElMessage.success('课程创建完成')
    await router.replace('/courses')
  } catch (problem) { error.value = problem.message || '完成创建失败，请重试' }
  finally { saving.value = false }
}
async function openImport() {
  importVisible.value = true; importError.value = ''; loadingFiles.value = true; selectedFiles.value = []
  try {
    const base = unwrapRag(await request.get(`/api/rag/courses/${props.courseId}/knowledge-base`))
    importFiles.value = ragList(await listDocuments(base.id, 1000)).filter(file => /\.(pdf|pptx)$/i.test(file.file_name || file.filename || ''))
  } catch (problem) { importError.value = problem.message || '课件列表加载失败，可返回课程资料重试' }
  finally { loadingFiles.value = false }
}
async function importMaterials() {
  if (importing.value) return
  importing.value = true; importError.value = ''
  const ids = selectedFiles.value.map(file => file.id).sort()
  const key = `eduloop:course-import:${props.courseId}:${ids.join(',')}`
  try {
    importKey = localStorage.getItem(key) || crypto.randomUUID()
    localStorage.setItem(key, importKey)
  } catch { importKey ||= crypto.randomUUID() }
  try {
    const result = requireSuccess(await request.post(`/courses/${props.courseId}/import-materials`, { documentIds: ids, requestId: importKey }))
    if (!await saveWorkflow({ contentMode: 'IMPORT' })) return
    ElMessage.success(`已添加 ${result.data?.chaptersCreated || 0} 个章节、${result.data?.lessonsCreated || 0} 个课时`)
    if (result.data?.warnings?.length) ElMessage.warning(result.data.warnings[0])
    importVisible.value = false; emit('updated')
  } catch (problem) { importError.value = problem.message || '组织课时失败，资料已保留，可以重试' }
  finally { importing.value = false }
}
onMounted(load)
</script>

<style scoped>
.course-setup { padding-bottom: 40px; }
.course-setup > .el-steps { margin: 8px 0 28px; }
.setup-actions,.content-choices { display: flex; gap: 12px; flex-wrap: wrap; }
.setup-actions { justify-content: flex-end; margin-top: 24px; }
.content-choices { margin: 28px 0 16px; }
.content-choices .el-button { margin-left: 0; min-height: 48px; }
.manual-note { color: var(--text-body); margin: 28px 0; }
</style>
