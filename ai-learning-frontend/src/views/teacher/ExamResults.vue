<template>
  <div class="exam-results workspace-page" v-loading="loading">
    <PageHeader :title="results.examName ? '考试详情 · ' + results.examName : '考试详情'">
      <template #actions>
        <el-button :loading="exporting" :disabled="loading||loadFailed" @click="handleExport">导出成绩表</el-button>
        <el-button @click="origin ? $router.push(classLink('EXAM',origin,examId)) : $router.back()">返回</el-button>
      </template>
    </PageHeader>

    <ErrorNotice
      v-if="loadFailed"
      title="考试结果未加载"
      message="成绩可能尚未提交，或读取失败，请稍后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadResults"
    />

    <template v-else>
    <section class="result-summary" aria-label="考试统计">
      <div><span>班级人数</span><strong>{{ studentScores.length }} 人</strong></div>
      <div><span>成绩范围</span><strong>{{ results.lowestScore ?? '—' }} 至 {{ results.highestScore ?? '—' }}</strong></div>
      <div><span>平均分</span><strong>{{ results.averageScore ?? '—' }}</strong></div>
      <div><span>合格率</span><strong>{{ results.passRate == null ? '—' : results.passRate+'%' }}</strong></div>
    </section>
    <p v-if="studentScores.some(s => s.cheated || s.absent)" class="score-note">
      缺席 {{ studentScores.filter(s=>s.absent).length }} 人，按零分统计。作弊 {{ studentScores.filter(s=>s.cheated).length }} 人，不计入统计。
    </p>
    <!-- 成绩分布图表 -->
    <div v-if="studentScores.length" class="charts-row">
      <section class="content-panel" aria-labelledby="distribution-heading">
        <div class="section-head"><h2 id="distribution-heading">成绩分布</h2></div>
        <GradeDistributionChart :data="chartDistData" type="bar" height="260px" unit="%" />
      </section>
      <section class="content-panel" aria-labelledby="pass-heading">
        <div class="section-head"><h2 id="pass-heading">合格率</h2></div>
        <div ref="passChartRef" class="pass-donut" role="img" aria-label="合格与不及格人数占比图" />
      </section>
    </div>

    <details v-if="studentScores.length" :key="examId" class="table-panel">
      <summary>学生成绩明细（{{ studentScores.length }} 人）</summary>
      <el-table :data="studentScores" aria-label="学生成绩">
        <template #empty><AppEmpty /></template>
        <el-table-column label="序号" width="70">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column prop="studentName" label="学生" min-width="120" />
        <el-table-column label="成绩" width="120" align="center">
          <template #default="{ row }">
            <el-tag :type="row.cheated ? 'danger' : scoreTag(row.totalScore)" size="small">
              {{ row.cheated ? '作弊（-1）' : `${row.totalScore ?? 0} / ${fullScore ?? '未知'}` }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.absent" type="info">未参加</el-tag>
            <el-tag v-else-if="row.cheated" type="danger">作弊</el-tag>
            <el-tag v-else-if="row.submissionStatus === 'GRADED'" type="success">已批改</el-tag>
            <el-tag v-else type="warning">待批改</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="切屏" width="80" align="center">
          <template #default="{ row }">{{ row.absent ? '-' : (row.screenSwitchCount || 0) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button size="small" :disabled="!row.submissionId" @click="handleViewPaper(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </details>
    <AppEmpty v-else-if="!loading" description="暂无学生成绩" />
    </template>

    <el-dialog v-model="paperVisible" :title="`${currentStudent.studentName || ''}的试卷`" width="min(900px,94vw)" top="5vh">
      <div v-if="paper.answers?.length">
        <el-descriptions :column="narrow?1:3" border class="paper-summary">
          <el-descriptions-item label="总分">{{ paper.totalScore ?? 0 }}</el-descriptions-item>
          <el-descriptions-item label="客观题得分">{{ paper.objectiveScore ?? 0 }}</el-descriptions-item>
          <el-descriptions-item label="主观题得分">{{ paper.subjectiveScore ?? 0 }}</el-descriptions-item>
        </el-descriptions>
        <section v-for="(answer, index) in paper.answers" :key="answer.id" class="answer-item">
          <div class="question">{{ index + 1 }}. {{ answer.questionContent }}（{{ answer.maxScore }}分）</div>
          <div v-if="answer.questionType === 'FILE_UPLOAD' && answer.answerContent">
            学生答案：<el-link :href="resolveResourceUrl(answer.answerContent)" target="_blank" type="primary">查看上传文件</el-link>
          </div>
          <div v-else>学生答案：{{ answer.answerContent || '未作答' }}</div>
          <div>得分：{{ answer.score ?? 0 }} / {{ answer.maxScore }}</div>
        </section>
      </div>
      <AppEmpty v-else />
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useNarrowScreen } from '@/composables/useNarrowScreen'
import { useRoute } from 'vue-router'
import { classLink, classOrigin } from '@/components/assessment/wizard'
import { useUserStore } from '@/store/user'
import { ElMessage } from 'element-plus'
import AppEmpty from '@/components/AppEmpty.vue'
import GradeDistributionChart from '@/components/charts/GradeDistributionChart.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useEchart } from '@/composables/useEchart'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { exportExamResults, getExamResults } from '@/api/exam'
import { requireSuccess } from '@/utils/apiHelpers'
import { resolveResourceUrl } from '@/utils/backendUrl'
import { declaredFullScore, isPassing, percentDistribution, scorePercent } from '@/utils/scoreMetrics'
import request from '@/utils/request'

const route = useRoute()
const narrow = useNarrowScreen()
let inspection = 0
const user = useUserStore()
const origin = computed(() => user.isTeacher ? classOrigin(route.query) : null)
const examId = computed(() => Number(route.params.id))
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  results.value = {}
})
const exporting = ref(false)
const results = ref({})
const paperVisible = ref(false)
const passChartRef = ref(null)

const studentScores = computed(() => results.value.studentScores || [])
const fullScore = computed(() => declaredFullScore(results.value.fullScore))
const scoredPercents = computed(() => studentScores.value
  .filter(s => !s.cheated)
  .map(s => scorePercent(Number(s.totalScore) || 0, fullScore.value))
  .filter(percent => percent !== null))

const chartDistData = computed(() => percentDistribution(scoredPercents.value))

function scoreTag(score) {
  const percent = scorePercent(Number(score) || 0, fullScore.value)
  if (percent === null) return 'info'
  if (percent >= 80) return 'success'
  return isPassing(percent) ? 'primary' : 'danger'
}

useEchart(passChartRef, palette => {
  const percents = scoredPercents.value
  if (!percents.length) return null
  const passed = percents.filter(isPassing).length
  const failed = percents.length - passed
  return {
    tooltip: { trigger: 'item', formatter: '{b}: {c}人 ({d}%)' },
    legend: { bottom: 0, textStyle: { fontSize: 11 } },
    series: [{
      type: 'pie', radius: ['50%', '72%'], center: ['50%', '45%'],
      data: [
        { name: '合格', value: passed, itemStyle: { color: palette.positive } },
        { name: '不及格', value: failed, itemStyle: { color: palette.critical } }
      ],
      label: { show: false },
      emphasis: { label: { show: true, fontSize: 16, fontWeight: 'bold', color: palette.strong } }
    }]
  }
}, () => results.value)

const currentStudent = ref({})
const paper = ref({})

const downloadBlob = (blob, fileName) => {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

const loadResults = () => guarded(async (isCurrent) => {
  const id = examId.value
  results.value = {}
  inspection++
  paper.value = {}
  currentStudent.value = {}
  paperVisible.value = false
  if(origin.value) {
    const {data} = requireSuccess(await request.get('/api/exams/'+id))
    if (!isCurrent()) return
    if (Number(data?.id)!==id || Number(data.classId)!==origin.value.classId) throw new Error('班级与场次不匹配')
  }
  const res = requireSuccess(await getExamResults(id))
  if (!isCurrent()) return
  if (!Array.isArray(res.data?.studentScores) || (res.data.examId != null && Number(res.data.examId) !== id)) {
    throw Error('成绩与考试不匹配')
  }
  results.value = res.data
})

const handleExport = async () => {
  exporting.value = true
  try {
    const id = examId.value
    const blob = await exportExamResults(id)
    downloadBlob(blob, `考试成绩_${id}.xlsx`)
    ElMessage.success('导出成功')
  } catch (e) {
    // 全局已提示
  } finally {
    exporting.value = false
  }
}

const handleViewPaper = async (student) => {
  if (!student.submissionId) return
  const run = ++inspection
  try {
    const res = await request.get(`/api/submissions/${student.submissionId}/grading`)
    if (run !== inspection) return
    const result = requireSuccess(res).data
    if (!result || (result.examId != null && Number(result.examId) !== examId.value) ||
        (result.studentId != null && Number(result.studentId) !== Number(student.studentId)) ||
        (result.id != null && Number(result.id) !== Number(student.submissionId))) {
      ElMessage.error('答卷与考试或学生不匹配，请重新选择。')
      return
    }
    if (res.code === '200') {
      currentStudent.value = student
      paper.value = res.data || {}
      paperVisible.value = true
    }
  } catch (e) {
    // 全局已提示
  }
}

watch(() => route.fullPath, () => {
  if(route.name==='ExamResults') loadResults()
}, { immediate: true })
</script>

<style scoped>
.exam-results { gap:14px; }
.result-summary { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:16px; padding:18px; background:var(--surface-base); border-block:1px solid var(--line-subtle); }
.result-summary span,.score-note { color:var(--text-subtle); font-size:13px; margin:0; }
.result-summary strong { display:block; margin-top:5px; color:var(--text-strong); font-size:20px; font-variant-numeric:tabular-nums; overflow-wrap:anywhere; }
.content-panel,.table-panel { border-radius:8px; box-shadow:none; }
summary { cursor:pointer; color:var(--text-strong); font-size:16px; font-weight:600; padding:15px; }
.answer-item { white-space:pre-wrap; line-height:1.75; font-size:16px; }
@media(max-width:640px) {
  .result-summary { grid-template-columns:repeat(2,minmax(0,1fr)); }
  .el-button { min-height:44px; }
}
.charts-row { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-5); }
.pass-donut { width: 100%; height: 260px; }

.paper-summary { margin-bottom: var(--space-5); }
.answer-item { display: grid; gap: var(--space-2); padding: var(--space-3) 0; color: var(--text-body); border-bottom: 1px solid var(--line-subtle); overflow-wrap: anywhere; }
.question { color: var(--text-strong); font-weight: 600; }

@media (max-width: 860px) {
  .charts-row { grid-template-columns: minmax(0, 1fr); }
}
</style>
