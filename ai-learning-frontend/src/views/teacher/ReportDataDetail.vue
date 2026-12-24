<template>
  <div class="report-detail">
    <header>
      <div>
        <h1>报告数据详情</h1>
        <small v-if="report">{{ report.courseTitle }} · 报告 {{ report.id }}<template v-if="report.createdAt"> · {{ report.createdAt.replace('T',' ').slice(0,16) }}</template></small>
      </div>
      <router-link v-if="error" to="/grade-analysis">返回学情分析</router-link>
      <router-link v-else :to="back">返回原报告</router-link>
    </header>
    <p v-if="loading" role="status">正在读取报告…</p>
    <p v-else-if="error || invalid" role="alert">{{ error || '所选班级、场次或学生不可用，请返回原报告重新选择。' }}</p>
    <template v-else-if="report">
      <section class="scope" aria-label="报告范围">
        <label>教学班
          <select aria-label="报告教学班" :value="classId" @change="selectClass($event.target.value)">
            <option value="">全部教学班</option>
            <option v-for="item in classes" :key="item.id" :value="item.id">{{ item.name }}</option>
          </select>
        </label>
        <label>评测场次
          <select aria-label="报告场次" :value="key(selected)" :disabled="!rows.length" @change="selectSession($event.target.value)">
            <option v-for="item in rows" :key="key(item)" :value="key(item)">{{ item.className }} · {{ item.type==='EXAM'?'考试':'作业' }} · {{ item.title }}</option>
          </select>
        </label>
      </section>
      <p v-if="selected" class="current-session">{{ selected.className }} · {{ selected.type==='EXAM'?'考试':'作业' }} · {{ selected.title }} · {{ selected.students?.length ?? 0 }} 人</p>
      <LearningAnalysisData :snapshot="snapshot" :selected="selected"/>
      <ReportAnswer :report="report" :assessment="reviewable" :student-id="studentId" @select="selectStudent"/>
    </template>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/store/user'
import { getCourses } from '@/utils/course'
import { scopedTeacherParams } from '@/utils/apiHelpers'
import { readTeachingPages } from '@/composables/teachingContext'
import { getLearningReport } from '@/api/learningAnalysis'
import { accessibleReport, reviewableAssessments } from '@/utils/learningReports'
import ReportAnswer from '@/components/charts/ReportAnswer.vue'
import LearningAnalysisData from '@/components/charts/LearningAnalysisData.vue'

const route = useRoute(), router = useRouter(), user = useUserStore()
const report = ref(null), loading = ref(false), error = ref('')
const key = row => row ? row.type+'_'+row.id : ''
const back = computed(() => ({path:'/grade-analysis',query:{...(invalid.value?{courseId:route.query.courseId}:route.query),
  reportId:route.params.reportId},hash:'#report'}))
const classId = computed(() => route.query.classId ?? '')
const all = computed(() => report.value?.snapshot?.assessments || [])
const classes = computed(() => {
  const groups = new Map((report.value?.snapshot?.classes || []).map(group=>[group.id,group]))
  // Older snapshots may identify a class only on the assessment.
  for (const item of all.value) if (item.classId && !groups.has(item.classId)) groups.set(item.classId,{id:item.classId,name:item.className})
  return [...groups.values()]
})
const inClass = id => classId.value==='' || String(id)===classId.value
const rows = computed(() => all.value.filter(item=>inClass(item.classId) && ['EXAM','HOMEWORK'].includes(item.type)))
const snapshot = computed(() => ({...report.value.snapshot,classes:classes.value.filter(item=>inClass(item.id)),assessments:rows.value}))
const explicit = computed(() => route.query.assessmentId!==undefined || route.query.type!==undefined)
const selected = computed(() => {
  if (explicit.value) return rows.value.find(item=>item.type===route.query.type && String(item.id)===route.query.assessmentId)
  const latest = reviewableAssessments(rows.value).at(-1)
  return latest ? rows.value.find(item=>key(item)===latest.key) : rows.value.at(-1)
})
const reviewable = computed(() => selected.value ? reviewableAssessments([selected.value])[0] : undefined)
const studentId = computed(() => {
  const students = reviewable.value?.students || []
  const chosen = route.query.studentId===undefined ? students[0] : students.find(s=>String(s.studentId)===route.query.studentId)
  return chosen ? Number(chosen.studentId) : undefined
})
const invalid = computed(() => route.query.classId!==undefined && !classes.value.some(row=>String(row.id)===classId.value) ||
  explicit.value && !selected.value || route.query.studentId!==undefined && (!explicit.value || !studentId.value))
function selectClass(value) {
  router.replace({query:{courseId:route.query.courseId,classId:value||undefined}})
}
function selectSession(value) {
  const row = rows.value.find(item=>key(item)===value)
  if (row) router.replace({query:{...route.query,type:row.type,assessmentId:row.id,studentId:undefined}})
}
function selectStudent(id) {
  router.replace({query:{...route.query,type:selected.value.type,assessmentId:selected.value.id,studentId:id}})
}
watch([()=>route.params.reportId,()=>route.query.courseId],async ([id,course],_,onCleanup)=>{
  let current = true
  onCleanup(()=>{current=false})
  report.value = null
  loading.value = true
  error.value = ''
  try {
    if (typeof id!=='string'||!/^[\w-]{1,128}$/.test(id)||typeof course!=='string'||!/^\d+$/.test(course)) throw Error()
    const courses = await readTeachingPages(getCourses,scopedTeacherParams(user,{box:'all'}),()=>current)
    if (!current || !courses.some(c=>String(c.id)===course)) throw Error()
    const data = await getLearningReport(id,Number(course))
    if (!current) return
    if (!data?.snapshot || data.status!=='SUCCESS'||!accessibleReport(data,id,course,courses)) throw Error()
    report.value = data
  } catch {
    if(current)error.value='报告不可用，请核对课程、报告编号及查看权限。'
  } finally {
    if(current)loading.value=false
  }
},{immediate:true})
</script>

<style scoped>
.report-detail {display:grid;gap:14px;min-width:0;grid-template-columns:minmax(0,1fr);color:var(--text-body);overflow-wrap:anywhere}
.report-detail > * {min-width:0;background:var(--surface-base);border-radius:8px;padding:clamp(12px,2vw,20px)}
header,.scope {display:flex;align-items:center;justify-content:space-between;gap:16px;flex-wrap:wrap}
.report-detail header,.report-detail .scope,.report-detail .current-session {padding:0;background:transparent}
.current-session {margin:0;font-weight:600}
h1 {margin:0 0 4px;font-size:var(--list-title);color:var(--text-strong)}
small {color:var(--text-subtle)}
a {color:var(--accent);font-weight:600}
label {display:grid;gap:6px;flex:1 1 240px;min-width:0;font-size:14px}
select {width:100%;min-width:0;padding:10px;border:1px solid var(--line-default);background:var(--surface-base);border-radius:var(--radius-sm);color:var(--text-strong)}
@media(max-width:720px){select {min-height:44px;font-size:16px}}
</style>
