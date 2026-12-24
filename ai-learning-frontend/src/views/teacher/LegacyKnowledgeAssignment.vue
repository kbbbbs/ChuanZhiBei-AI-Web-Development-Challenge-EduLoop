<template>
  <div class="workspace-page">
    <PageHeader title="资料归属整理">
      <template #actions><el-button @click="router.push('/courses')">课程管理</el-button><el-button v-if="!user.isAdmin" @click="router.push('/courses/create')">新建课程</el-button></template>
    </PageHeader>
    <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button link @click="load">重新加载</el-button></el-alert>
    <section class="assignment-list" v-loading="loading" aria-label="待归属">
      <h2>待归属</h2>
      <p v-if="!loading && !error && !bases.length">暂无待归属资料。</p>
      <article v-for="base in bases" :key="base.id" class="assignment-row">
        <div><h3>{{ base.name }}</h3><p>{{ base.documentCount ?? base.knowledge_count ?? 0 }} 份资料</p></div>
        <el-form label-position="top">
          <el-form-item label="所属课程">
            <el-select v-model="assignments[base.id]" placeholder="选择所属课程" filterable aria-label="所属课程">
              <el-option v-for="course in courses" :key="course.id" :label="course.title" :value="Number(course.id)" />
              <el-option label="新建课程草稿承接" value="new" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="assignments[base.id] === 'new'" label="新课程名称"><el-input v-model="newTitles[base.id]" /><p>新课程暂用默认分类，可在课程设置中调整。</p></el-form-item>
          <p v-if="rowErrors[base.id]" class="error-text">{{ rowErrors[base.id] }}</p>
          <el-button type="primary" :loading="savingId === base.id" :disabled="!!savingId || !assignments[base.id] || (assignments[base.id] === 'new' && !newTitles[base.id]?.trim())" @click="preview(base)">确认归属</el-button>
        </el-form>
      </article>
    </section>
    <section v-if="completed.length" class="assignment-list" aria-label="已完成的资料归属">
      <h2>已完成<span>本次会话</span></h2>
      <article v-for="item in completed" :key="item.id" class="completed-assignment">
        <span>{{ item.name }} 已归入 {{ item.courseTitle }}</span>
        <el-button v-if="user.isAdmin" @click="router.push('/courses')">课程管理</el-button>
        <el-button v-else @click="router.push({ path: `/courses/${item.courseId}`, query: { tab: 'materials' } })">进入课程</el-button>
        <el-button :disabled="!!savingId" :loading="savingId === item.id" @click="rollback(item)">撤销刚才归属</el-button>
      </article>
    </section>
    <el-dialog v-model="previewVisible" title="确认资料归属" width="min(720px, 95vw)" :close-on-click-modal="!savingId">
      <template v-if="previewData">
        <p>将 {{ previewBase?.name }} 归入 {{ previewTarget?.title }}，共 {{ previewData.documents?.length || 0 }} 份资料。</p>
        <p v-if="previewData.copiesRequired">原资料已授权给其他课程，将为相关课程建立独立副本。</p>
        <el-table :data="previewData.documents || []" max-height="280">
          <el-table-column prop="file_name" label="原始资料" />
          <el-table-column prop="document_version" label="保留版本" width="100" />
        </el-table>
        <p>本次归属会保存恢复记录，资料后续发生修改前可以撤销。</p>
      </template>
      <el-alert v-if="previewError" :title="previewError" type="error" :closable="false" />
      <template #footer><el-button :disabled="!!savingId" @click="previewVisible = false">返回检查</el-button><el-button type="primary" :loading="!!savingId" :disabled="!previewData" @click="assign">确认归属</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import PageHeader from '@/components/ui/PageHeader.vue'
import request from '@/utils/request'
import { getRecords, requireSuccess } from '@/utils/apiHelpers'

const router = useRouter(), route = useRoute()
const loading = ref(false), error = ref(''), bases = ref([]), courses = ref([]), savingId = ref('')
const assignments = reactive({}), newTitles = reactive({}), rowErrors = reactive({})
const completed = ref([]), previewVisible = ref(false), previewData = ref(null), previewError = ref(''), previewBase = ref(null), previewTarget = ref(null)
const user = useUserStore()
// The API lists pending libraries only. Keep this tab's successful assignments
// separate from the server list and drop any that became pending again.
const receiptKey = 'course-library-assigned:' + user.userId
function storeReceipts() {
  try {
    sessionStorage.setItem(receiptKey, JSON.stringify(completed.value.map(({ id, courseId }) => ({ id, courseId }))))
  } catch { /* Assignment succeeded even if this tab disallows storage. */ }
}
async function restoreReceipts() {
  let receipts
  try { receipts = JSON.parse(sessionStorage.getItem(receiptKey) || '[]') } catch { return }
  if (!Array.isArray(receipts) || !receipts.length) return
  const result = requireSuccess(await request.get('/api/rag/knowledge-bases', { params: { scope: 'mine' } }))
  completed.value = getRecords(result.data).flatMap(base => {
    const courseId = Number(base.course_id || base.courseId)
    const course = courses.value.find(row => Number(row.id) === courseId)
    const matching = receipts.some(item => item?.id === base.id && Number(item.courseId) === courseId)
    if (!matching || !course || Number(base.owner_id) !== Number(user.userId) || bases.value.some(row => row.id === base.id)) return []
    return [{ id: base.id, name: base.name, courseId, courseTitle: course.title }]
  })
}
async function load() {
  loading.value = true; error.value = ''
  try {
    if (route.query.kbId) {
      const existing = requireSuccess(await request.get(`/api/rag/knowledge-bases/${route.query.kbId}`)).data
      const courseId = existing?.course_id || existing?.courseId
      if (courseId) {
        await router.replace(user.isAdmin ? '/courses' : { path: `/courses/${courseId}`, query: { tab: 'materials' } })
        return
      }
    }
    const [baseResponse, courseResponse] = await Promise.all([
      request.get('/api/rag/legacy-knowledge-bases'), request.get('/courses/my'),
    ])
    bases.value = getRecords(requireSuccess(baseResponse).data)
    courses.value = getRecords(requireSuccess(courseResponse).data)
    for (const base of bases.value) {
      assignments[base.id] = base.suggestedCourseId ? Number(base.suggestedCourseId) : null
      newTitles[base.id] = base.name
    }
    try { await restoreReceipts() } catch { error.value = '已完成的归属暂时无法核对，请重新加载。' }
  } catch (problem) { error.value = problem.message || '资料归属信息加载失败' }
  finally { loading.value = false }
}
async function preview(base) {
  const selected = assignments[base.id]
  const title = selected === 'new' ? newTitles[base.id]?.trim() : courses.value.find(course => Number(course.id) === selected)?.title
  const body = selected === 'new' ? { createCourseTitle: title } : { courseId: selected }
  savingId.value = base.id; rowErrors[base.id] = ''
  try {
    const result = requireSuccess(await request.post(`/api/rag/legacy-knowledge-bases/${base.id}/preview`, body))
    previewData.value = result.data; previewBase.value = base; previewTarget.value = { title, body }
    previewError.value = ''; previewVisible.value = true
  } catch (problem) { rowErrors[base.id] = problem.message || '归属预览未加载，可重试' }
  finally { savingId.value = '' }
}
async function assign() {
  const base = previewBase.value
  if (!base || savingId.value) return
  savingId.value = base.id; previewError.value = ''
  try {
    const result = requireSuccess(await request.post(`/api/rag/legacy-knowledge-bases/${base.id}/assign`, previewTarget.value.body))
    completed.value.push({ id: base.id, name: base.name, courseId: result.data.courseId, courseTitle: previewTarget.value.title })
    storeReceipts()
    bases.value = bases.value.filter(item => item.id !== base.id)
    previewVisible.value = false
    ElMessage.success('资料归属已保存')
  } catch (problem) { previewError.value = problem.message || '归属未完成，可检查后重试' }
  finally { savingId.value = '' }
}
async function rollback(item) {
  if (savingId.value) return
  savingId.value = item.id; error.value = ''
  try {
    requireSuccess(await request.post(`/api/rag/legacy-knowledge-bases/${item.id}/rollback`))
    completed.value = completed.value.filter(entry => entry.id !== item.id)
    storeReceipts()
    await load()
    ElMessage.success('已恢复原资料归属')
  } catch (problem) { error.value = problem.message || '恢复未完成，可重试' }
  finally { savingId.value = '' }
}
onMounted(load)
</script>

<style scoped>
.assignment-list { padding: 12px 16px; background:var(--surface-base); }
.assignment-list h2 { margin:0; font-size:17px; }
.assignment-list h2 span,.assignment-list p { color:var(--text-subtle); font-size:var(--list-meta); font-weight:400; }
.assignment-list h2 span { margin-left:12px; }
.completed-assignment,.assignment-row { display:flex; flex-wrap:wrap; align-items:center; gap:12px; padding:12px 0; border-top:1px solid var(--line-subtle); margin-top:8px; }
.completed-assignment span,.assignment-row > div { flex:1 1 180px; overflow-wrap:anywhere; }
.assignment-row h3 { margin:0; font-size:var(--list-body); }
.assignment-row p { margin:4px 0 0; }
.assignment-row .error-text { color:var(--el-color-danger); }
.assignment-row .el-form { display:flex; align-items:end; gap:10px; flex-wrap:wrap; flex:0 1 560px; }
.assignment-row .el-form-item { flex:1 1 180px; margin:0; max-width:100%; min-width:0; }
.assignment-row .el-select { width:100%; }
@media(max-width:640px) {
  .assignment-row .el-form { flex-basis:100%; }
  .assignment-row .el-form-item { flex-basis:100%; }
  .assignment-list :deep(.el-button),.assignment-list :deep(.el-select__wrapper) { min-height:44px; }
}
</style>
