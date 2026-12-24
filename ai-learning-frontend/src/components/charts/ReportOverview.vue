<template>
  <section v-if="snapshot.classes?.length" class="comparison" aria-label="教学班对比">
    <header>
      <h3>教学班对比</h3>
      <span>作业按提交份数统计，考试均分按已批改的有效成绩折算为百分制。</span>
    </header>
    <article v-for="row in snapshot.classes" :key="row.id">
      <strong>{{ row.name }}</strong>
      <div>
        <span>作业提交</span>
        <b v-if="submitted(row) != null">{{ row.homework.submittedCount }} / {{ row.homework.expectedCount }} 份</b>
        <b v-else>暂无数据</b>
        <i v-if="submitted(row) != null" aria-hidden="true"><em :style="{width: width(submitted(row))}"></em></i>
      </div>
      <div>
        <span>考试均分</span>
        <b v-if="Number.isFinite(row.exam?.averageScore)">{{ row.exam.averageScore }} 分</b>
        <b v-else>暂无成绩</b>
        <i v-if="Number.isFinite(row.exam?.averageScore)" aria-hidden="true"><em :style="{width: width(row.exam.averageScore)}"></em></i>
      </div>
      <el-button v-if="available.has(row.id)" link type="primary" :disabled="teaching.loading"
        :aria-label="'核对'+row.name+'答卷'" @click="emit('inspect',row.id)">核对答卷 →</el-button>
    </article>
  </section>
</template>

<script setup>
import { computed } from 'vue'
import { reviewableAssessments } from '@/utils/learningReports'
import { useTeachingContext } from '@/composables/useTeachingContext'

const props=defineProps({snapshot:{type:Object,required:true}})
const emit=defineEmits(['inspect'])
const teaching=useTeachingContext()
const available=computed(()=>new Set(reviewableAssessments(props.snapshot.assessments).map(row=>row.classId)))
function submitted({homework}) {
  if (!(homework?.expectedCount > 0) || !Number.isFinite(homework.submittedCount)) return null
  return 100*homework.submittedCount/homework.expectedCount
}
const width=value=>Math.min(100,Math.max(0,value))+'%'
</script>

<style scoped>
.comparison { margin-bottom: 24px; container-type:inline-size; }
header { display:flex; flex-wrap:wrap; gap:6px 16px; align-items:baseline; padding-bottom:12px; }
h3 { font-size:16px; margin:0; color:var(--text-strong); }
article { display:grid; gap:24px; padding:16px 0; border-top:1px solid var(--line-subtle);
  align-items:center; grid-template-columns: 1.05fr 1.25fr 1.25fr 90px; color:var(--text-strong); }
article:last-child { border-bottom:1px solid var(--line-subtle); }
strong { overflow-wrap:anywhere; }
span { font-size:13px; color:var(--text-subtle); }
div { display:flex; flex-wrap:wrap; gap:6px; align-items:baseline; justify-content:space-between; }
b { font-variant-numeric:tabular-nums; font-size:15px; }
i,em { display:block; border-radius:4px; height:6px; background:var(--surface-sunken); }
i { flex-basis:100%; }
em { background:var(--accent); }
div + div em { background:var(--positive); }
@container (max-width: 660px) {
  article { grid-template-columns:minmax(0,1fr) auto; gap:12px; }
  div { grid-column:1/-1; }
  .el-button { grid-column:2; grid-row:1; }
}
</style>
