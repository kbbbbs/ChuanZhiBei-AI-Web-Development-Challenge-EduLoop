<template>
  <div class="learning-analysis workspace-page">
    <PageHeader title="智能学情分析" />
    <section class="report-settings" aria-label="报告设置">
      <el-form label-position="top" class="report-form" @submit.prevent="generate">
        <el-form-item label="课程">
          <el-select v-model="form.courseId" aria-label="课程" placeholder="选择课程" filterable @change="chooseCourse">
            <el-option v-for="course in courses" :key="course.id" :value="course.id" :label="course.title" />
          </el-select>
        </el-form-item>
        <el-form-item label="报告模板">
          <el-select v-model="form.templateId" aria-label="报告模板">
            <el-option v-for="template in templates" :key="template.id" :value="template.id" :label="template.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标字数">
          <el-input-number v-model="form.targetWords" :min="300" :max="5000" :step="100" aria-label="目标字数" />
        </el-form-item>
        <el-form-item class="generate-action">
          <el-button type="primary" :loading="submitting" :disabled="!form.courseId || generating || loadingReport" @click="generate">一键生成学情报告</el-button>
        </el-form-item>
      </el-form>
      <div class="template-actions">
        <el-button text @click="downloadTemplate">下载所选模板</el-button>
        <el-button text :loading="uploading" @click="fileInput.click()">上传 Word 模板</el-button>
        <span>.docx 文件，最大 5 MB</span>
        <input ref="fileInput" type="file" accept=".docx" hidden @change="uploadTemplate" />
      </div>
      <p v-if="templateFields" class="template-fields">模板章节 {{ templateFields }}</p>
    </section>

    <section v-if="user.isTeacher" class="report-scope" aria-label="统计范围">
      <p>统计本课程所有班级已截止的作业和考试。互动课件作答单独统计。</p>
      <router-link v-if="form.courseId && courses.some(item => item.id === form.courseId)"
        :to="{path:'/teaching-classes',query:{courseId:form.courseId}}">
        前往教学班<span aria-hidden="true"> →</span>
      </router-link>
    </section>
    <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <el-card id="report" v-if="current" v-loading="loadingReport">
      <template #header>
        <div class="report-heading">
          <div>
            <strong>{{ current.courseTitle }}学情分析报告</strong>
            <p>{{ formatTime(current.createdAt) }} · {{ statusLabel(current.status) }}<template v-if="current.wordCount"> · {{ current.wordCount }} 字</template></p>
            <p v-if="current.snapshot">全课程 · {{ reportClasses.length }} 个教学班 · {{ current.snapshot.assessments?.length || 0 }} 个场次</p>
          </div>
          <div class="report-actions">
            <el-button :disabled="current.status !== 'SUCCESS'" @click="copyReport">复制正文</el-button>
            <el-button :disabled="current.status !== 'SUCCESS'" @click="downloadReport('word')">导出 Word</el-button>
            <el-button :disabled="current.status !== 'SUCCESS' || !current.snapshot" @click="downloadReport('csv')">导出 CSV</el-button>
          </div>
        </div>
      </template>
      <el-alert v-if="generating" title="报告正在生成，完成后会自动显示。可以稍后从历史报告查看。" type="info" :closable="false" show-icon />
      <div v-else-if="current.status === 'FAILED'" class="failure">
        <el-alert :title="current.errorMessage || '报告生成失败，请重试'" type="error" :closable="false" show-icon />
        <el-button @click="retryReport">重新生成</el-button>
      </div>
      <template v-else>
        <div v-if="current.status === 'SUCCESS' && current.snapshot" class="review-scope">
          <label>答卷范围
            <select v-model="reviewClass" aria-label="答卷教学班">
              <option value="">全部教学班</option>
              <option v-for="group in reportClasses" :key="group.id" :value="String(group.id)">{{ group.name }}</option>
            </select>
          </label>
          <el-button type="primary" plain @click="inspect(reviewClass || undefined)">核对历史答卷</el-button>
        </div>
        <ReportOverview v-if="current.status === 'SUCCESS' && current.snapshot" :snapshot="current.snapshot"
          @inspect="inspect" />
        <article class="report-body">{{ current.content }}</article>
      </template>

    </el-card>
    <AppEmpty v-else-if="!loadingReport && !error" :description="form.courseId ? '尚无可显示的报告。可点击「一键生成学情报告」，或切换课程查看历史。' : '选择课程查看已有报告。需要新报告时再点击生成。'" />

    <el-card v-if="form.courseId">
      <template #header><div class="history-heading">
        <strong>历史报告</strong>
        <label>生成日期 <input v-model="historyDay" type="date" aria-label="报告生成日期"></label>
        <el-button text @click="loadHistory">刷新</el-button>
      </div></template>
      <el-table :data="historyRows" :empty-text="historyDay ? '该日期没有报告' : '该课程暂无历史报告'">
        <el-table-column label="生成时间" min-width="180"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column>
        <el-table-column label="状态"><template #default="{ row }">{{ statusLabel(row.status) }}</template></el-table-column>
        <el-table-column prop="targetWords" label="目标字数" />
        <el-table-column label="实际字数"><template #default="{ row }">{{ row.status === 'SUCCESS' ? row.wordCount : '—' }}</template></el-table-column>
        <el-table-column label="操作" width="78" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="selectHistory(row.id)">查看</el-button></template></el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import request from '@/utils/request'
import { getRecords, scopedTeacherParams } from '@/utils/apiHelpers'
import ReportOverview from '@/components/charts/ReportOverview.vue'
import { accessibleReport, preferredReport } from '@/utils/learningReports'
import PageHeader from '@/components/ui/PageHeader.vue'
import AppEmpty from '@/components/AppEmpty.vue'
import { listReportTemplates, uploadReportTemplate, listLearningReports, getLearningReport, createLearningReport, downloadAnalysisFile } from '@/api/learningAnalysis'

const route = useRoute()
const router = useRouter()
function inspect(classId) {
  const report = current.value
  if (!report?.snapshot) return
  const query = {courseId:report.courseId,classId}
  if (route.query.reportId===String(report.id) && String(route.query.classId)===String(classId)) {
    for (const key of ['type','assessmentId','studentId']) query[key]=route.query[key]
  }
  router.push({name:'ReportDataDetail',params:{reportId:report.id},query})
}
const user = useUserStore()
const form = reactive({ courseId: null, templateId: 'default', targetWords: 1000 })
const courses = ref([])
const templates = ref([])
const coursesReady = ref(false)
const history = ref([])
const current = ref(null)
const reviewClass = ref('')
const historyDay = ref('')
const historyRows = computed(() => historyDay.value
  ? history.value.filter(row => row.createdAt?.slice(0,10) === historyDay.value) : history.value)
const reportClasses = computed(() => {
  const snapshot = current.value?.snapshot
  const groups = new Map((snapshot?.classes || []).map(group => [group.id,group]))
  for (const item of snapshot?.assessments || []) {
    if (item.classId && !groups.has(item.classId)) groups.set(item.classId,{id:item.classId,name:item.className})
  }
  return [...groups.values()]
})
function selectHistory(id) {
  if (route.query.reportId === String(id)) return openReport(id)
  return router.replace({path:'/grade-analysis',query:{courseId:form.courseId,reportId:id},hash:'#report'})
}
const error = ref('')
const submitting = ref(false)
const uploading = ref(false)
const loadingReport = ref(false)
const fileInput = ref(null)
let timer
let selection = 0
let historyRun = 0
let stopped = false
const generating = computed(() => ['QUEUED', 'GENERATING'].includes(current.value?.status))
const sectionLabels = { course_overview: '课程与教学班概况', homework_analysis: '作业情况', exam_analysis: '考试情况', class_comparison: '教学班差异', main_findings: '主要问题', teaching_suggestions: '教学改进建议' }
const templateFields = computed(() => (templates.value.find(t => t.id === form.templateId)?.fields || []).map(f => sectionLabels[f]).filter(Boolean).join('、'))
const statusLabel = status => ({ QUEUED: '排队中', GENERATING: '生成中', SUCCESS: '已完成', FAILED: '失败' })[status] || status

function formatTime(value) { return value ? value.replace('T', ' ').slice(0, 16) : '—' }

function showError(reason) { error.value = reason?.message || '请求失败，请重试' }
function stopPolling() { clearTimeout(timer) }
async function loadHistory() {
  const courseId = form.courseId
  if (!courseId) return
  const run = ++historyRun
  try {
    const records = await listLearningReports(courseId)
    if (courseId !== form.courseId || stopped || run !== historyRun) return
    history.value = records.filter(row => Number(row.courseId) === courseId)
    return history.value
  } catch (reason) {
    if (run === historyRun && !stopped) showError(reason)
  }
}
async function openReport(id, polling = false) {
  stopPolling()
  const token = ++selection
  const courseId = form.courseId
  loadingReport.value = true
  error.value = ''
  if (!polling) {
    current.value = null
  }
  try {
    if (!/^[\w-]{1,128}$/.test(id)) throw new Error('报告链接无效，请从历史报告中重新选择。')
    const report = await getLearningReport(id, courseId)
    if (token !== selection || courseId !== form.courseId || stopped) return
    if (!accessibleReport(report, id, courseId, courses.value)) throw new Error('报告与所选课程不一致，或已失去查看权限。')
    current.value = report
    reviewClass.value = route.query.classId || ''
    if (!polling) {
      form.courseId = Number(report.courseId)
      form.templateId = report.templateId
      form.targetWords = report.targetWords
    }
    if (!history.value.some(row => row.id === id && row.status === report.status)) await loadHistory()
    if (token !== selection || stopped) return
    if (['QUEUED', 'GENERATING'].includes(report.status)) timer = setTimeout(() => openReport(id, true), 2000)
  } catch (reason) {
    if (token === selection && !stopped) {
      current.value = null
      showError(reason)
    }
  } finally { if (token === selection) loadingReport.value = false }
}
function clearSelection() {
  stopPolling()
  selection++
  historyRun++
  loadingReport.value = false
  current.value = null
  error.value = ''
  history.value = []
}
function chooseCourse(courseId) {
  historyDay.value = ''
  clearSelection()
  router.replace({ path: '/grade-analysis', query: { courseId } })
}
async function generate() {
  if (submitting.value || generating.value || loadingReport.value || !form.courseId) return
  submitting.value = true
  error.value = ''
  const courseId = form.courseId
  const token = ++selection
  stopPolling()
  try {
    const report = await createLearningReport({ ...form, requestId: crypto.randomUUID() })
    if (stopped || token !== selection || courseId !== form.courseId) return
    await selectHistory(report.id)
  } catch (reason) { if (!stopped && token === selection) showError(reason) }
  finally { submitting.value = false }
}
async function retryReport() {
  form.courseId = current.value.courseId
  form.templateId = current.value.templateId
  form.targetWords = current.value.targetWords
  await generate()
}
async function uploadTemplate(event) {
  const file = event.target.files?.[0]
  if (!file) return
  uploading.value = true
  error.value = ''
  try {
    const template = await uploadReportTemplate(file)
    templates.value = await listReportTemplates()
    form.templateId = template.id
    ElMessage.success('模板上传成功，已识别正文填写位置')
  } catch (reason) { showError(reason) }
  finally { uploading.value = false; event.target.value = '' }
}
async function downloadTemplate() {
  try { await downloadAnalysisFile(`templates/${form.templateId}/word`, '课程学情分析模板.docx') }
  catch (reason) { showError(reason) }
}
async function downloadReport(kind) {
  const report = current.value
  if (report?.status !== 'SUCCESS' || (kind === 'csv' && !report.snapshot)) return
  try { await downloadAnalysisFile(`reports/${report.id}/${kind}`, `${report.courseTitle}学情分析.${kind === 'word' ? 'docx' : 'csv'}`) }
  catch (reason) { showError(reason) }
}
async function copyReport() {
  try { await navigator.clipboard.writeText(current.value.content); ElMessage.success('已复制报告正文') }
  catch { error.value = '复制失败，请选中报告正文复制' }
}
async function loadCourses() {
  const result = []
  for (let pageNum = 1; ; pageNum++) {
    const response = await request.get('/courses', { params: scopedTeacherParams(user, { pageNum, pageSize: 100 }) })
    if (response.code !== '200') throw new Error(response.msg || '课程加载失败')
    const records = getRecords(response.data)
    result.push(...records)
    if (records.length < 100) break
  }
  courses.value = result
  coursesReady.value = true
}
async function selectRouteCourse() {
  if (!coursesReady.value || stopped || route.path !== '/grade-analysis') return
  clearSelection()
  form.courseId = null
  const explicit = route.query.courseId
  if (explicit !== undefined && (typeof explicit !== 'string' || !/^[1-9]\d*$/.test(explicit) ||
      !courses.value.some(course => Number(course.id) === Number(explicit)))) {
    error.value = '课程不存在或无权分析，请选择自己的课程。'
    return
  }
  if (explicit) form.courseId = Number(explicit)
  const id = route.query.reportId
  if (id !== undefined) {
    if (typeof id !== 'string') { error.value = '报告链接无效，请重新选择。'; return }
    return openReport(id)
  }
  if (!form.courseId) return
  const token = selection
  loadingReport.value = true
  const rows = await loadHistory()
  if (token !== selection || stopped) return
  loadingReport.value = false
  const next = preferredReport(rows || [])
  if (next) await openReport(next.id)
}
onMounted(async () => {
  listReportTemplates().then(result => { templates.value = result })
    .catch(() => { if (!stopped) ElMessage.warning('模板列表暂不可用，仍可查看已有报告。') })
  try {
    await loadCourses()
    await selectRouteCourse()
  } catch (reason) { showError(reason) }
})
watch([() => route.query.reportId, () => route.query.courseId], selectRouteCourse)
onBeforeUnmount(() => { stopped = true; selection++; stopPolling() })
</script>

<style scoped>
.report-settings { min-width:0; }
.learning-analysis :deep(.el-card) { border-radius:8px; box-shadow:none; min-width:0; }
.learning-analysis .report-scope { padding:10px 0; background:transparent; border-top:1px solid var(--line-subtle); border-radius:0; }
.review-scope,.history-heading,.review-scope label { display:flex; gap:10px; align-items:center; flex-wrap:wrap; }
.review-scope { margin-bottom:16px; }
.review-scope label { min-width:0; }
.history-heading label { margin-left:auto; }
.review-scope select,.history-heading input { max-width:100%; min-width:0; background:var(--surface-base); color:var(--text-body); border:1px solid var(--line-default); border-radius:6px; padding:7px 10px; font:inherit; }
.review-scope select { max-width:min(220px,100%); }
#report { scroll-margin-top:16px; overflow-wrap:anywhere; }
.report-heading strong { font-size:19px; }
@media(max-width:720px) {
  .review-scope select,.history-heading input,.el-button { min-height:44px; }
  .review-scope select,.history-heading input { font-size:16px; }
  .report-form { min-width:0; }
  .report-form :deep(.el-form-item) { min-width:0; }
  .learning-analysis :deep(.el-card__body),.learning-analysis :deep(.el-card__header) { padding:14px; }
}
.learning-analysis { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--space-3); max-width: 1480px; }
 .learning-analysis :deep(.workspace-page-header) { margin-bottom: 0; }
.report-heading p { margin: 0; color: var(--text-subtle); line-height: 1.7; }
.report-form { display: grid; grid-template-columns: minmax(220px, 1.4fr) minmax(200px, 1fr) 165px auto; gap: 16px; align-items: end; }
.report-scope { display: flex; align-items: center; gap: 14px; flex-wrap: wrap; padding: 11px 18px; border-radius: var(--radius-lg); background: var(--surface-accent); }
.report-scope p { display:inline; margin: 0; font-size: 13px; line-height: 1.7; color: var(--text-body); }
.report-scope a { font-weight: 600; color: var(--accent); }
.report-scope a:hover { text-decoration: underline; }
.report-form :deep(.el-form-item) { margin-bottom: 8px; }
.report-form .el-select { width: 100%; }
.template-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.template-actions span, .template-fields { font-size: 13px; color: var(--text-subtle); line-height: 1.7; }
.template-fields { margin: 8px 0 0; }
.report-heading, .history-heading { display: flex; justify-content: space-between; align-items: center; gap: 16px; }
.report-heading p { font-size: 13px; margin-top: 6px; }
.report-actions { display: flex; flex-wrap: wrap; gap: 8px; }
.report-actions .el-button { margin-left: 0; }
.report-body { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.95; font-size: 16px; color: var(--text-body); max-width: 900px; margin: 0 auto; }
.data-panel { margin-top: 24px; }
.failure { display: grid; gap: 14px; justify-items: start; }
@media (max-width: 1000px) { .report-form { grid-template-columns: 1fr 1fr; } .report-heading { align-items: flex-start; flex-direction: column; } }
@media (max-width: 600px) { .report-form { grid-template-columns: 1fr; } }
</style>
