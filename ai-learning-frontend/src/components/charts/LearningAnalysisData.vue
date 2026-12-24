<template>
  <div class="analysis-data">
    <p>数据截止时间 {{ snapshot.capturedAt?.replace('T', ' ') || '未记录' }} · 已选 {{ snapshot.classes.length }} 个教学班。趋势按历次评测展示。</p>
    <table v-if="narrow && snapshot.classes.length" class="summary" aria-label="班级数据">
      <tbody>
        <tr v-for="row in snapshot.classes" :key="row.id || row.classId">
          <td>{{ row.name }}</td>
          <td>学生人数 <b>{{ row.studentCount }}</b></td>
          <td>考试均分 <b>{{ row.exam?.averageScore ?? '—' }}</b></td>
          <td>考试及格率 <b>{{ percent(row.exam?.passRate) }}</b></td>
          <td>作业提交率 <b>{{ percent(row.homework?.submissionRate) }}</b></td>
          <td>待批改 <b>{{ row.homework?.pendingCount ?? '—' }}</b></td>
        </tr>
      </tbody>
    </table>
    <p v-else-if="narrow">暂无班级数据</p>
    <el-table v-else :data="snapshot.classes" border>
      <el-table-column prop="name" label="教学班" min-width="160" />
      <el-table-column prop="studentCount" label="学生人数" width="100" />
      <el-table-column label="考试均分"><template #default="{ row }">{{ row.exam?.averageScore ?? '—' }}</template></el-table-column>
      <el-table-column label="考试及格率"><template #default="{ row }">{{ percent(row.exam?.passRate) }}</template></el-table-column>
      <el-table-column label="作业提交率"><template #default="{ row }">{{ percent(row.homework?.submissionRate) }}</template></el-table-column>
      <el-table-column label="待批改"><template #default="{ row }">{{ row.homework?.pendingCount }}</template></el-table-column>
    </el-table>
    <template v-if="selected">
      <p v-if="selected.stats">已评分 {{ selected.stats.gradedCount }} 份 · 待批改 {{ selected.stats.pendingCount }} 份 · 进行中 {{ selected.stats.inProgressCount }} 人 · 未提交/未参加 {{ selected.stats.notStartedCount }} 人</p>
      <div v-if="selected.stats" class="charts">
        <GradeDistributionChart :data="distribution" type="bar" height="270px" />
        <div ref="trendRef" class="trend-chart" aria-label="各班历次百分制均分趋势" />
      </div>
      <p v-else>该场次没有成绩分布数据。</p>
      <table v-if="narrow && selected.students?.length" class="summary" aria-label="学生成绩">
        <tbody>
          <tr v-for="row in selected.students" :key="row.studentId">
            <td>{{ row.studentName }}</td>
            <td>{{ labels[row.status] || row.status }}</td>
            <td><span>原始得分</span><b>{{ row.score ?? '—' }}</b></td>
            <td><span>百分制得分</span><b>{{ row.percentage ?? '—' }}</b></td>
            <td class="timestamp">提交时间 {{ row.submittedAt ?? '—' }}</td>
          </tr>
        </tbody>
      </table>
      <p v-else-if="narrow">暂无学生成绩</p>
      <el-table v-else :data="selected.students" max-height="360" stripe>
        <el-table-column prop="studentName" label="学生" min-width="160" />
        <el-table-column label="状态"><template #default="{ row }">{{ labels[row.status] || row.status }}</template></el-table-column>
        <el-table-column label="原始得分"><template #default="{ row }">{{ row.score ?? '—' }}</template></el-table-column>
        <el-table-column label="百分制得分"><template #default="{ row }">{{ row.percentage ?? '—' }}</template></el-table-column>
        <el-table-column prop="submittedAt" label="提交时间" min-width="170" />
      </el-table>
    </template>
    <el-empty v-else description="该报告暂无作业或考试记录" />
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useNarrowScreen } from '@/composables/useNarrowScreen'
import { useEchart } from '@/composables/useEchart'
import GradeDistributionChart from './GradeDistributionChart.vue'

const narrow = useNarrowScreen()
const props = defineProps({ snapshot: { type: Object, required: true }, selected:Object })
const selected = computed(()=>props.selected)
const trendRef = ref(null)
const labels = { GRADED: '已评分', SUBMITTED: '待批改', PENDING_MANUAL_REVIEW: '待人工批改', IN_PROGRESS: '进行中', NOT_STARTED: '未提交/未参加' }
const percent = value => value == null ? '—' : `${value}%`
const distribution = computed(() => ['0-59', '60-69', '70-79', '80-89', '90-100'].map((range, i) => ({ range, count: selected.value?.stats?.distribution?.[i] || 0 })))

function buildTrendOption(palette) {
  if (!selected.value) return null
  const type = selected.value.type
  const series = props.snapshot.classes.map(teachingClass => {
    const assessments = props.snapshot.assessments.filter(a => a.classId === teachingClass.id && a.type === type)
    return { name: teachingClass.name, type: 'line', connectNulls: false, data: assessments.map(a => a.stats?.averageScore ?? null) }
  })
  const length = Math.max(0, ...series.map(s => s.data.length))
  return {
    color: [palette.accent, palette.positive, palette.caution, palette.neutral],
    tooltip: { trigger: 'axis' }, legend: { bottom: 0, type: 'scroll' },
    grid: { top: 25, left: 45, right: 20, bottom: 65 },
    xAxis: { type: 'category', name: '评测次序', data: Array.from({ length }, (_, i) => i + 1) },
    yAxis: { type: 'value', min: 0, max: 100, name: '百分制均分', axisLabel: { color: palette.subtle }, splitLine: { lineStyle: { color: palette.split } } }, series,
  }
}
useEchart(trendRef, buildTrendOption, () => [props.snapshot, props.selected])
</script>

<style scoped>
.analysis-data { display: grid; grid-template-columns: minmax(0,1fr); gap: 16px; }
.analysis-data p { margin: 0; color: var(--text-subtle); line-height: 1.7; }
.summary { width: 100%; border-collapse: collapse; table-layout: fixed; }
.summary tr { display: grid; grid-template-columns: 1fr 1fr; gap: 10px 16px; padding: 14px 0; border-block-start: 1px solid var(--line-default); }
.summary td { display: flex; align-items: baseline; justify-content: space-between; flex-wrap: wrap; font-size: 14px; color: var(--text-subtle); overflow-wrap: anywhere; }
.summary td:first-child, .summary b { color: var(--text-strong); font-weight: 600; }
.summary td:nth-child(2) { justify-content: flex-end; gap: 6px; }
.summary .timestamp { grid-column: 1 / -1; }
.charts { display: grid; grid-template-columns: 1fr 1fr; gap: 20px; }
.trend-chart { height: 270px; min-width: 0; }
@media (max-width: 900px) { .charts { grid-template-columns: 1fr; } }
</style>
