<template>
  <div class="workspace-page">
    <PageHeader title="课程知识库">
      <template #actions>
        <el-button @click="router.push('/teacher-knowledge-base')">整理旧资料</el-button>
      </template>
    </PageHeader>
    <div class="toolbar">
      <form class="library-search" @submit.prevent="search">
        <el-input v-model="keyword" aria-label="搜索课程" placeholder="输入课程名称" maxlength="100" clearable @clear="search" />
        <el-button native-type="submit" type="primary">搜索</el-button>
      </form>
      <span v-if="!loadFailed && !loading">共 {{ total }} 门课程</span>
    </div>
    <section aria-label="全部课程知识库" :aria-busy="loading">
      <ErrorNotice v-if="loadFailed" :message="loadError" retry-label="重试" @retry="load" />
      <p v-else-if="loading" role="status">正在读取课程…</p>
      <div v-else-if="courses.length" class="libraries">
        <article v-for="course in courses" :key="course.courseId" class="library"
          :class="{ current: course.courseId === context.courseId }">
          <div class="identity">
            <div>
              <h2>{{ course.title }}</h2>
              <div class="labels">
                <span v-if="creating(course) || course.status != null">{{ creating(course) ? '创建中' : course.status === 1 ? '已发布' : '未发布' }}</span>
                <el-tag v-if="course.courseId === context.courseId" size="small" disable-transitions>当前课程</el-tag>
              </div>
            </div>
          </div>
          <div v-if="course.libraryState === 'ACTIVE'" class="summary">
            <div class="summary-line">
              <strong>{{ course.documentCount }} 份资料</strong>
              <span v-if="course.updatedAt">更新于 {{ shortDate(course.updatedAt) }}</span>
            </div>
            <div class="breakdown">
              <span v-for="item in categories" :key="item.key" :class="{ attention: item.key === 'attentionCount' && course[item.key] > 0 }">
                {{ course[item.key] }} 份{{ item.label }}
              </span>
            </div>
          </div>
          <div v-else class="summary">
            <strong>{{ states[course.libraryState] }}</strong>
            <p>{{ descriptions[course.libraryState] }}</p>
          </div>
          <router-link v-if="!unreadable(course)" :to="destination(course)" :aria-label="(creating(course) ? '继续创建课程' : '进入知识库') + ' · ' + course.title">
            {{ creating(course) ? '继续创建课程' : course.libraryState === 'EMPTY' ? '进入知识库上传资料' : '进入知识库' }}
          </router-link>
          <el-button v-else-if="course.libraryState === 'UNAVAILABLE'" link type="primary" @click="load">重新读取</el-button>
        </article>
      </div>
      <el-empty v-else :description="submittedTitle ? '没有符合条件的课程' : '暂无可管理的课程'">
        <el-button v-if="!submittedTitle" @click="router.push('/courses/create')">新建课程</el-button>
      </el-empty>
      <el-pagination v-if="total > size" :current-page="page" :page-size="size" :total="total" :pager-count="5"
        layout="prev, pager, next" @current-change="navigate" />
    </section>
  </div>
</template>

<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '@/components/ui/PageHeader.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { useTeachingContext } from '@/composables/useTeachingContext'
import { getCourses } from '@/utils/course'
import { requireSuccess } from '@/utils/apiHelpers'
import request from '@/utils/request'

const router = useRouter()
const route = useRoute()
const context = useTeachingContext()
const courses = ref([])
const total = ref(0)
const keyword = ref('')
const submittedTitle = ref('')
const loadError = ref('')
const page = ref(1)
const size = 12
const categories = [
  { key: 'readyCount', label: '可用', tone: 'ready' },
  { key: 'processingCount', label: '处理中', tone: 'working' },
  { key: 'attentionCount', label: '待处理', tone: 'attention' },
]
const states = {
  NOT_CREATED: '尚未建库', EMPTY: '暂无资料', UNAVAILABLE: '资料暂不可读',
  ARCHIVED: '已归档', LEGACY: '暂无资料统计',
}
const descriptions = {
  NOT_CREATED: '进入课程后创建知识库',
  EMPTY: '可上传课程资料',
  UNAVAILABLE: '请重新读取或核对课程归属',
  ARCHIVED: '暂不能进入',
  LEGACY: '请进入课程查看资料',
}
const shortDate = value => String(value).slice(0, 10)
const unreadable = course => ['UNAVAILABLE', 'ARCHIVED'].includes(course.libraryState)
const creating = course => Boolean(course.setupStage && course.setupStage !== 'COMPLETED')
const destination = course => ({
  name: 'CourseDetail', params: { id: course.courseId },
  query: {
    tab: creating(course) ? undefined : 'materials',
    from: 'course-libraries', libraryPage: String(page.value), libraryTitle: submittedTitle.value || undefined,
  },
})

// Older deployments can list courses. Never infer a library's contents from the course title.
async function fetchPage(params, current) {
  let result
  const missing = code => [404, 405, 501].includes(Number(code))
  try {
    result = await request.get('/api/teacher/course-libraries', { params, silent: true })
  } catch (error) {
    if (current() && error.response?.status === 403) loadError.value = '无权查看课程知识库，请核对登录身份。'
    if (!missing(error.response?.status)) throw error
  }
  if (result !== undefined && !missing(result?.code)) return requireSuccess(result).data
  if (!current()) return
  const { data } = requireSuccess(await getCourses({
    box: 'all', pageNum: params.page, pageSize: params.size, title: params.keyword,
  }))
  return {
    total: data.total,
    records: data.records.map(row => ({ ...row, courseId: row.id, libraryState: 'LEGACY' })),
  }
}

const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  courses.value = []
  total.value = 0
})
const load = () => guarded(async current => {
  loadError.value = '暂时无法读取课程知识库，请重试。'
  const data = await fetchPage({ page: page.value, size, keyword: submittedTitle.value || undefined }, current)
  if (!current()) return
  if (!Array.isArray(data?.records) || !Number.isSafeInteger(data.total) || data.total < 0) throw new Error('课程列表格式无效')
  courses.value = data.records
  total.value = data.total
  if (!courses.value.length && page.value > 1) {
    const last = Math.max(1, Math.ceil(total.value / size))
    if (last < page.value) navigate(last)
  }
})
function navigate(n, title = submittedTitle.value) {
  const query = {}
  if (title) query.title = title
  if (n > 1) query.page = String(n)
  const target = { name: 'CourseLibraries', query }
  if (router.resolve(target).fullPath === route.fullPath) load()
  else router.replace(target)
}
function search() { navigate(1, keyword.value.trim()) }
watch(() => route.fullPath, () => {
  if (route.name !== 'CourseLibraries') return
  submittedTitle.value = typeof route.query.title === 'string' ? route.query.title.trim() : ''
  keyword.value = submittedTitle.value
  const n = Number(route.query.page)
  page.value = Number.isSafeInteger(n) && n > 0 ? n : 1
  load()
}, { immediate: true })
</script>

<style scoped>
.toolbar, .identity, .labels, .summary-line, .breakdown {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}
.toolbar, .summary-line { justify-content: space-between; flex-wrap: wrap; }
.toolbar, .labels, .summary, .breakdown { color: var(--text-subtle); font-size: var(--text-sm); }
.library-search { display: flex; flex: 1 1 260px; max-width: 440px; gap: var(--space-2); }
.libraries { border-block: 1px solid var(--line-subtle); background: var(--surface-base); }
.library {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(300px, 1.2fr) minmax(124px, auto);
  align-items: center;
  gap: 16px;
  padding: 12px 16px;
}
.library + .library { border-top: 1px solid var(--line-subtle); }
.identity > div, .summary { min-width: 0; }
.labels, .summary, .breakdown { font-size: var(--list-meta); }
.labels:not(:empty), .breakdown { margin-top: 4px; }
h2, .summary strong { color: var(--text-strong); font-size: var(--list-body); font-weight: 600; }
h2 { line-height: 1.5; margin: 0; overflow-wrap: anywhere; }
.summary p { margin: 4px 0 0; }
.breakdown { flex-wrap: wrap; gap: 4px 14px; }
.attention { color: var(--el-color-warning-dark-2); }
.library a {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  min-height: 44px;
  color: var(--accent);
  font-size: var(--list-body);
  text-decoration: none;
}
.library a:hover { text-decoration: underline; }
.el-pagination { margin-top: var(--space-5); justify-content: center; }
@media (max-width: 780px) {
  .library { grid-template-columns: minmax(0, 1fr) auto; gap: 8px; padding: 12px; }
  .summary { grid-row: 2; grid-column: 1 / -1; }
  .library a { max-width: 8em; }
  .library-search :deep(.el-input__wrapper), .library-search .el-button { min-height: 44px; }
}
</style>
