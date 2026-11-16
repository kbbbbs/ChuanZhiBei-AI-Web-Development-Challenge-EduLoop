<template>
  <section class="course-setup">
    <el-steps :active="step === 'materials' ? 1 : 2" align-center>
      <el-step title="基本信息" /><el-step title="课程资料" /><el-step title="课程内容" />
    </el-steps>
    <template v-if="step === 'materials'">
      <TeacherKnowledgeBase :key="courseId" :course-id="courseId" workspace-tab="documents" embedded />
      <div class="setup-actions">
        <el-button @click="router.push('/courses')">保存草稿并退出</el-button>
        <el-button type="primary" @click="setStep('content')">下一步，准备课程内容</el-button>
      </div>
    </template>
    <template v-else>
      <div class="content-choices">
        <el-button type="primary" @click="openPreparation">一键生成课程内容</el-button>
        <el-button @click="openImport">按课件页面组织课程</el-button>
        <el-button @click="finishSetup">暂不生成，进入课程</el-button>
      </div>
      <p class="muted">生成结果会先保存为草稿，可在课程内检查后应用。</p>
      <div class="setup-actions"><el-button @click="setStep('materials')">返回课程资料</el-button><el-button @click="router.push('/courses')">保存草稿并退出</el-button></div>
    </template>

    <el-dialog v-model="importVisible" title="按课件页面组织课程" width="min(660px, 95vw)" :close-on-click-modal="!importing">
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
import { ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import TeacherKnowledgeBase from '@/views/teacher/TeacherKnowledgeBase.vue'
import request from '@/utils/request'
import { requireSuccess } from '@/utils/apiHelpers'
import { listDocuments, ragList, unwrapRag } from '@/api/rag'

const props = defineProps({ courseId: { type: Number, required: true }, step: { type: String, default: 'materials' } })
const emit = defineEmits(['updated'])
const router = useRouter(), route = useRoute()
const importVisible = ref(false), loadingFiles = ref(false), importing = ref(false), importError = ref('')
const importFiles = ref([]), selectedFiles = ref([])
let importKey = ''
function setStep(step) { router.replace({ path: `/courses/${props.courseId}`, query: { ...route.query, setup: step } }) }
function finishSetup() { router.replace({ path: `/courses/${props.courseId}`, query: { tab: 'content' } }) }
function openPreparation() { router.replace({ path: `/courses/${props.courseId}`, query: { tab: 'preparation' } }) }
async function openImport() {
  importVisible.value = true; importError.value = ''; loadingFiles.value = true; selectedFiles.value = []
  try {
    const base = unwrapRag(await request.get(`/api/rag/courses/${props.courseId}/knowledge-base`))
    importFiles.value = ragList(await listDocuments(base.id, 1000)).filter(file => /\.(pdf|pptx)$/i.test(file.file_name || file.filename || ''))
  } catch (error) { importError.value = error.message || '课件列表加载失败，可返回课程资料重试' }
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
    ElMessage.success(`已添加 ${result.data?.chaptersCreated || 0} 个章节、${result.data?.lessonsCreated || 0} 个课时`)
    if (result.data?.warnings?.length) ElMessage.warning(result.data.warnings[0])
    importVisible.value = false; emit('updated'); finishSetup()
  } catch (error) { importError.value = error.message || '组织课时失败，资料已保留，可以重试' }
  finally { importing.value = false }
}
</script>

<style scoped>
.course-setup { padding-bottom: 96px; }
.course-setup .el-steps { margin: 8px 0 28px; }
.setup-actions,.content-choices { display: flex; gap: 12px; flex-wrap: wrap; }
.setup-actions { justify-content: flex-end; margin-top: 24px; }
.content-choices { margin: 28px 0 16px; }
.content-choices .el-button { margin-left: 0; min-height: 48px; }
.muted { color: var(--text-subtle); }
</style>
