<template>
  <div class="evidence">
    <strong>{{ question.content }}</strong>
    <ul v-if="question.options?.length">
      <li v-for="option in question.options" :key="option.optionKey">{{ option.optionKey }}. {{ option.optionContent }}</li>
    </ul>
    <dl>
      <dt>答案</dt><dd>{{ answers || '请补充答案' }}</dd>
      <dt>解析</dt><dd>{{ question.analysis || '暂未填写' }}</dd>
      <template v-if="question.knowledgePoint"><dt>知识点</dt><dd>{{ question.knowledgePoint }}</dd></template>
    </dl>
    <aside v-if="issues.length" aria-label="入库前核对">
      <b>建议复核</b> {{ issues.join('、') }}。请对照课程资料检查题干、答案与解析。
    </aside>
    <details v-if="review && question.generationReference">
      <summary>核对参考资料（仅教师可见）</summary>
      <p>{{ question.generationReference }}</p>
    </details>
  </div>
</template>

<script setup>
import { computed } from 'vue'
const props = defineProps({ question: {type:Object,required:true}, review:Boolean })
const answers = computed(() => props.question.answers?.map(a=>a.answerContent).join('、'))

const issues = computed(() => {
  const q = props.question
  if (!props.review || q.saved) return []
  const flags = []
  const keys = (q.answers ?? []).map(row => String(row.answerContent ?? '').trim()).filter(Boolean)
  if (!keys.length) flags.push('缺少答案')
  if (['SINGLE_CHOICE', 'MULTIPLE_CHOICE'].includes(q.type)) {
    const options = q.options ?? []
    const labels = options.map(row => (row.optionContent ?? '').trim())
    if (options.length < 2 || labels.includes('')) flags.push('选项不完整')
    if (new Set(labels).size !== labels.length) flags.push('选项文字重复')
    if (keys.some(key => !options.some(option => option.optionKey === key))) flags.push('答案未对应现有选项')
    if (q.type === 'SINGLE_CHOICE' && keys.length > 1) flags.push('单选题有多个答案')
  }
  if (!q.analysis?.trim()) flags.push('缺少解析')
  if (!q.generationReference?.trim()) flags.push('未附参考资料')
  return flags
})
</script>

<style scoped>
.evidence { font-size:14px; line-height:1.65; overflow-wrap:anywhere; color:var(--text-body); white-space:pre-line; }
strong { font-size:16px; color:var(--text-strong); }
ul { list-style:none; padding:0; margin:10px 0; }
dl { display:grid; grid-template-columns:4em 1fr; gap:6px; margin:12px 0 0; }
dt { color:var(--text-subtle); }
dd { margin:0; }
aside { margin-top:12px; padding:8px 12px; color:var(--text-body); background:var(--surface-accent);
  border-left:3px solid var(--el-color-warning); border-radius:4px; font-size:13px; }
aside b { margin-right:6px; }
details { margin-top:12px; }
summary { cursor:pointer; color:var(--accent); }
details p { max-height:140px; overflow:auto; }
</style>
