<template>
    <section aria-label="核对历史答卷" class="evidence">
      <h2>核对历史答卷</h2>
      <p class="caption">从本报告的已提交记录中核对原题、作答和当前批改结果。此处不会修改分数。</p>
      <template v-if="assessment">
        <strong>{{ [assessment.className, assessment.type==='EXAM'?'考试':'作业', assessment.title].join(' · ') }}</strong>
        <div class="filters">
          <el-select :model-value="studentId" filterable aria-label="作答学生" @change="emit('select',$event)">
            <el-option v-for="student in assessment.students" :key="student.studentId" :value="student.studentId"
              :label="student.studentName + ' · ' + student.studentId" />
          </el-select>
          <el-button type="primary" :loading="loading" @click="read">查看答卷</el-button>
        </div>
        <el-alert v-if="error" :title="error" type="warning" :closable="false" />
        <template v-else-if="paper">
          <p class="caption" role="status">{{ paper.submittedAt?.replace('T', ' ') }} · 共 {{ paper.answers.length }} 题</p>
          <article v-for="(item, index) in paper.answers" :key="item.id ?? index">
            <h3>{{ index + 1 }}. {{ item.questionContent }}</h3>
            <p>学生作答　{{ item.questionType === 'FILE_UPLOAD' && item.answerContent ? '文件题，请前往批改页查看附件' : item.answerContent || '未作答' }}</p>
            <p>参考答案　{{ item.referenceAnswer || '暂无' }}</p>
            <p class="grade">得分　{{ item.score ?? '待批改' }} / {{ item.maxScore ?? '—' }}</p>
            <p v-if="item.comment" class="comment">教师批注　{{ item.comment }}</p>
          </article>
        </template>
      </template>
      <el-empty v-else description="所选场次没有可核对的已提交答卷。" />
    </section>

</template>

<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import { getReportAnswer } from '@/api/learningAnalysis'
const props = defineProps({ report: { type: Object, required: true }, assessment:Object, studentId:Number })
const emit = defineEmits(['select'])
const loading = ref(false)
const paper = ref(null)
const error = ref('')
let run = 0
function clear() {
  run++
  paper.value = null
  loading.value = false
  error.value = ''
}
watch(() => [props.studentId,props.assessment,props.report],clear)
async function read() {
  clear()
  const current = run
  loading.value = true
  try {
    const data = await getReportAnswer(props.report, props.assessment, props.studentId)
    if (current !== run) return
    if (Number(data.studentId) !== props.studentId || Number(data.examId) !== props.assessment.id ||
        data.cheated || data.status === 'IN_PROGRESS') throw new Error('答卷与所选记录不符，请重新选择。')
    if (!data.answers?.length) throw new Error('只有汇总成绩，未找到逐题作答。')
    paper.value = data
  } catch (reason) {
    if (current === run) error.value = reason?.message || '暂时无法读取答卷。'
  } finally {
    if (current === run) loading.value = false
  }
}
onBeforeUnmount(clear)
</script>

<style scoped>
.evidence { display: grid; grid-template-columns: minmax(0,1fr); gap: 14px; overflow-wrap:anywhere; }
.filters { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 10px; }
.caption { color: var(--text-subtle); font-size: 13px; }
article { background: var(--surface-canvas); padding: 18px; border-radius: var(--radius-lg); }
p, h3 { margin: 0; line-height: 1.75; white-space: pre-wrap; overflow-wrap: anywhere; }
h3 { font-size: 16px; color: var(--text-strong); }
article p { margin-top: 8px; }
.grade { color: var(--accent); font-weight: 600; }
.comment { border-left: 3px solid var(--accent); padding-left: 10px; }
@media (max-width: 640px) { .filters { grid-template-columns: minmax(0, 1fr); } }
</style>
