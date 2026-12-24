<template>
  <section class="save-panel" data-testid="save-lesson-draft" aria-label="备课草稿">
    <div class="summary">
      <div><strong>{{ lessons.length }}</strong><span>课时</span></div>
      <div><strong>{{ activityCount }}</strong><span>互动活动</span></div>
      <div><strong>{{ questionCount }}</strong><span>章节题目</span></div>
    </div>
    <div v-if="issues.length" class="issues" role="alert">
      <strong>以下课时需要在发布前处理，仍可保存草稿</strong>
      <div v-for="item in issues" :key="item.lessonKey" class="issue">
        <span>{{ item.title }} · {{ item.errorMessage || (item.status === 'FAILED' ? '生成未完成' : '已生成，待教师确认') }}</span>
        <el-button text type="primary" :disabled="busy" @click="emit('repair',item.lessonKey)">查看该课时</el-button>
      </div>
    </div>
    <div class="fields">
      <label>草稿名称
        <el-input v-model="name" aria-label="草稿名称" :disabled="busy" maxlength="100" placeholder="为这份备课草稿命名" @keyup.enter="save" />
      </label>
      <div>创建日期<time>{{ String(project.createdAt || '').slice(0,10) || '—' }}</time></div>
    </div>
    <div v-if="shorter" class="scope">
      <p>原课程有 {{ project.sourceLessonCount }} 个课时，这份草稿有 {{ lessons.length }} 个。仅作局部备课时，保存后可继续编辑。</p>
      <el-checkbox v-model="wholeCourse" :disabled="busy">这是重新编排的完整课程，可整版发布给教学班</el-checkbox>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <footer>
      <div v-if="saved" role="status">
        <strong>草稿已保存</strong>
        <router-link v-if="wholeCourse && !issues.length" :to="{path:'/teaching-classes',query:{courseId,projectId:project.id}}">前往教学班管理 →</router-link>
        <span v-else>{{ wholeCourse ? '完成课时审核后可发布。' : '局部草稿仅在备课区保留。' }}</span>
      </div>
      <span v-else-if="!wholeCourse">局部草稿不会出现在教学班的发布列表。</span>
      <span v-else>保存不改变学生当前所见的版本。发布请前往教学班管理。</span>
      <el-button type="primary" size="large" :disabled="busy || saved || !name.trim()" :loading="busy" @click="save">保存草稿</el-button>
    </footer>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { saveNamedPreparation } from '@/api/preparation'
import { requireSuccess } from '@/utils/apiHelpers'

const props = defineProps({ courseId:Number, project:Object, lessons:Array, questions:Array })
const emit = defineEmits(['saved','busy','repair'])
const name = ref(props.project.draftName || (props.lessons.length === 1 ? props.lessons[0].title : props.project.outline?.chapters?.[0]?.title) || props.project.title || '')
const shorter = computed(() => props.lessons.length < props.project.sourceLessonCount)
const initialScope = computed(() => props.project.courseDraft ?? !shorter.value)
const wholeCourse = ref(initialScope.value)
const saved = computed(() => props.project.draftSaved && name.value.trim() === props.project.draftName && wholeCourse.value === initialScope.value)
const busy = ref(false)
const error = ref('')
const issues = computed(() => props.lessons.filter(l => l.status === 'FAILED' || l.reviewed === false))
const activityCount = computed(() => props.lessons.reduce((n,l)=> n + (l.activityCount || 0),0))
const questionCount = computed(() => props.questions.reduce((n,g)=>n+(g.questions?.length || 0),0))
async function save() {
  if (busy.value || saved.value || !name.value.trim()) return
  busy.value = true
  error.value = ''
  emit('busy',true)
  try {
    const lessonRevisions = Object.fromEntries(props.lessons.filter(l=>l.r19Revision != null).map(l=>[l.lessonKey,l.r19Revision]))
    const result = requireSuccess(await saveNamedPreparation(props.project.id, {
      ...(shorter.value ? { wholeCourse: wholeCourse.value } : {}),
      draftName: name.value.trim(), expectedVersion: props.project.version, lessonRevisions,
    }))
    emit('saved',result.data)
  } catch (e) {
    error.value = e?.response?.data?.msg || e.message || '保存失败，请刷新后重试。'
  } finally {
    busy.value = false
    emit('busy',false)
  }
}
</script>

<style scoped>
.save-panel { max-width: 900px; margin: 14px auto; padding: 0; color:var(--text-primary); }
.summary,.fields,footer,.issue { display:flex; align-items:center; gap:16px; flex-wrap:wrap; }
.summary { border-block:1px solid var(--line-subtle); padding:12px 0; gap:0; }
.summary div { flex:1; display:grid; gap:4px; text-align:center; font-size:13px; color:var(--text-secondary); }
.summary div+div {border-left:1px solid var(--line-subtle)}
.summary strong {font-size:20px; color:var(--text-strong); font-variant-numeric:tabular-nums}
.fields {margin:20px 0; align-items:flex-start; font-size:14px; font-weight:600}
.fields label,.fields div {display:grid;gap:10px;min-width:0}
.fields label {flex:1 1 280px}
.fields>div {flex:0 1 170px}
time {line-height:34px;font-weight:400}
.issues {margin-top:16px;padding:14px;border:1px solid var(--el-color-warning-light-5);border-radius:10px;background:var(--el-color-warning-light-9);font-size:14px}
.issue,footer {justify-content:space-between}
.issue span {overflow-wrap:anywhere}
footer {border-top:1px solid var(--line-subtle);padding-top:20px;font-size:14px;color:var(--text-secondary)}
footer strong {color:var(--el-color-success);margin-right:14px}
footer a {color:var(--el-color-primary)}
.scope { margin: 0 0 20px; font-size:14px; line-height:1.7; color:var(--text-body); }
.scope .el-checkbox { white-space:normal; height:auto; }
.error {color:var(--el-color-danger)}
@media(max-width:560px){
  footer .el-button{width:100%;margin:0;min-height:44px}
  footer{flex-wrap:wrap}
  .fields {margin:20px 0}
  .fields>div {display:flex;flex:1 1 100%;align-items:center;justify-content:space-between}
}
</style>
