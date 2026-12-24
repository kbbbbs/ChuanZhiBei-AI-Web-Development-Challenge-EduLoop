<template>
  <section class="grading-panel" aria-label="待我批改">
    <header>
      <h2>待我批改</h2>
      <span v-if="!loading && !failed">{{ count }} 份</span>
    </header>
    <p v-if="loading" role="status">正在核对已提交的答卷…</p>
    <p v-else-if="failed" role="alert">暂时无法获取批改任务。<el-button link type="primary" @click="load">重新读取</el-button></p>
    <p v-else-if="!tasks.length">所选范围暂无待批改的答卷。</p>
    <template v-else>
      <ul>
        <li v-for="item in visible" :key="item.kind + ':' + item.sessionId">
          <router-link :to="item.kind === 'HOMEWORK' ? '/homework/' + item.sessionId + '/submissions' : '/exams/' + item.sessionId + '/grading'">
            <span class="task-type">{{ item.kind === 'HOMEWORK' ? '作业' : '考试' }}</span>
            <span class="subject">
              <strong>{{ item.title }}</strong>
              <span>{{ item.className?.startsWith(item.courseTitle) ? item.className : [item.courseTitle,item.className].filter(Boolean).join(' · ') }}</span>
            </span>
            <span class="count">{{ item.pendingCount }} 份<el-icon><ArrowRight /></el-icon></span>
          </router-link>
        </li>
      </ul>
      <el-button v-if="tasks.length > 4" text type="primary" :aria-expanded="expanded" @click="expanded = !expanded">
        {{ expanded ? '收起' : '查看全部 ' + tasks.length + ' 场' }}
      </el-button>
    </template>
  </section>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'
import request from '@/utils/request'
import { requireSuccess } from '@/utils/apiHelpers'

const props = defineProps({ courseId: [Number, String], classId: [Number, String], refreshing: Boolean })
const tasks = ref([])
const expanded = ref(false)
const failed = ref(false)
const loading = ref(true)
const visible = computed(() => expanded.value ? tasks.value : tasks.value.slice(0,4))
const count = computed(() => tasks.value.reduce((total, item) => total + item.pendingCount, 0))
const retry = ref(0)

function load() {
  retry.value++
}

watch(() => [props.courseId, props.classId, props.refreshing, retry.value], async ([courseId, classId, refreshing], _, onCleanup) => {
  const run = new AbortController()
  onCleanup(() => run.abort())
  expanded.value = failed.value = false
  tasks.value = []
  loading.value = true
  if (refreshing) return
  try {
    const { data } = requireSuccess(await request.get('/api/assessment-tasks/grading', {
      params: { courseId: courseId || undefined, classId: classId || undefined },
      signal: run.signal, silentError: true,
    }))
    if (run.signal.aborted) return
    if (!Array.isArray(data) || data.some(item => !['HOMEWORK','EXAM'].includes(item.kind)
      || !(item.sessionId > 0 && item.pendingCount > 0) || (courseId && +item.courseId !== +courseId)
      || (classId && +item.classId !== +classId))) throw new Error('批改任务范围不匹配')
    tasks.value = data
  } catch {
    if (!run.signal.aborted) failed.value = true
  } finally {
    if (!run.signal.aborted) loading.value = false
  }
}, { immediate: true })
</script>

<style scoped>
.grading-panel {
  min-width: 0;
  padding: var(--space-4) var(--space-5);
  background: var(--surface-base);
  border: 1px solid var(--line-subtle);
  border-radius: var(--radius-lg);
}
header, a, .count { display:flex; align-items:center; gap:var(--space-2); }
h2 { margin:0; font-size:var(--text-lg); }
p, .subject span, header span { color:var(--text-subtle); font-size:var(--text-sm); }
p { margin: var(--space-2) 0 0; }
ul { margin:var(--space-2) 0 0; padding:0; list-style:none; }
li + li { border-top:1px solid var(--line-subtle); }
a { gap:var(--space-3); padding:var(--space-3) 0; text-decoration:none; color:inherit; }
a:hover strong, .count { color:var(--el-color-primary); }
.subject { display:grid; gap:3px; min-width:0; flex:1; overflow-wrap:anywhere; }
.task-type { padding:4px 8px; border-radius:var(--radius-sm); font-size:var(--text-xs); background:var(--surface-accent); color:var(--el-color-primary); }
.count { white-space:nowrap; font-weight:600; }
</style>
