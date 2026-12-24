<template>
  <div class="course-list workspace-page">
    <PageHeader :title="isDraftBox ? '草稿箱' : '课程管理'">
      <template #actions>
        <el-button v-if="isDraftBox" @click="router.push('/courses')">返回课程管理</el-button>
        <el-button v-else-if="!isAdmin" @click="router.push('/courses/drafts')">草稿箱</el-button>
        <el-button v-if="!isAdmin" type="primary" :icon="Plus" @click="router.push('/courses/create')">新建课程</el-button>
      </template>
    </PageHeader>

    <p v-if="isDraftBox" class="draft-help">这里是创建中的课程。已建课程的备课稿可在<router-link to="/lesson-preparation">智能备课</router-link>中继续编辑。</p>
    <section class="table-panel course-list-panel" aria-label="课程列表" data-testid="course-list-panel">
      <section class="course-toolbar" aria-label="筛选课程">
        <el-form :inline="true" :model="searchForm" @submit.prevent>
          <el-form-item class="title-filter">
            <el-input v-model="searchForm.title" :prefix-icon="Search" aria-label="课程名称" placeholder="请输入课程名称" clearable @keyup.enter="handleSearch" />
          </el-form-item>
          <el-form-item class="category-filter">
            <el-select v-model="searchForm.categoryId" aria-label="分类" placeholder="请选择分类" clearable>
              <el-option v-for="cat in categories" :key="cat.id" :label="cat.name" :value="cat.id" />
            </el-select>
          </el-form-item>
          <el-form-item class="filter-actions">
            <el-button type="primary" @click="handleSearch">查询</el-button>
            <el-button @click="handleReset">重置</el-button>
          </el-form-item>
        </el-form>
      </section>
      <ErrorNotice
        v-if="loadFailed"
        title="课程列表未加载"
        message="请确认网络后重试。"
        retry-label="重新加载"
        :busy="loading"
        @retry="loadCourses"
      />
      <el-table v-else :data="courses" v-loading="loading" class="course-table" :class="{ compact: narrow }">
        <el-table-column prop="title" label="课程名称" :min-width="narrow ? 160 : 220">
          <template #default="{ row }">
            <div class="course-identity">
              <img v-if="row.coverUrl && !narrow" class="course-cover" :src="row.coverUrl" alt="" loading="lazy" />
              <div class="course-identity-copy">
                <span class="row-title">{{ row.title }}</span>
                <TeacherOwner v-if="isAdmin && narrow" :row="row" inline />
                <span v-if="narrow" class="course-metadata">{{ isDraftBox ? stageLabel(row.setupStage) : courseStatus(row) + ' · ' + (row.studentCount ?? 0) + ' 人' }}</span>
                <span v-else class="course-metadata">{{ categoryLabel(row) }}<span v-if="row.difficulty"> · {{ difficultyLabel(row.difficulty) }}</span></span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column v-if="isAdmin && !narrow" label="所属教师" min-width="142">
          <template #default="{row}"><TeacherOwner :row="row" /></template>
        </el-table-column>
        <el-table-column v-if="isDraftBox && !narrow" label="当前步骤" min-width="120">
          <template #default="{ row }">{{ stageLabel(row.setupStage) }}</template>
        </el-table-column>
        <el-table-column v-if="isDraftBox && !narrow" label="最近修改" min-width="164">
          <template #default="{ row }">{{ row.updatedAt?.replace('T', ' ').slice(0,16) || '—' }}</template>
        </el-table-column>
        <template v-if="!isDraftBox && !narrow">
          <el-table-column label="状态" width="100">
            <template #default="{ row }"><span :class="{ published: row.status === 1 }">{{ courseStatus(row) }}</span></template>
          </el-table-column>
          <el-table-column label="学习学生" width="104">
            <template #default="{ row }"><span class="course-students">{{ row.studentCount ?? 0 }} 人</span></template>
          </el-table-column>
        </template>
        <el-table-column label="操作" :width="narrow ? ROW_SHEET_COLUMN_WIDTH : isAdmin || isDraftBox ? 278 : 244" fixed="right">
          <template #default="{ row }">
            <RowActions :label="row.title">
              <el-button v-if="isDraftBox" size="small" link type="primary" @click="router.push(`/courses/${row.id}`)">继续创建</el-button>
              <el-button v-else-if="!isAdmin" size="small" link type="primary" @click="openCourse(row)">课程详情</el-button>
              <el-button v-if="isAdmin || isDraftBox" size="small" link type="primary" @click="handleEdit(row)">编辑信息</el-button>
              <el-button v-if="isAdmin" size="small" link type="primary" @click="openPublication(row)">调整教学班</el-button>
              <el-button v-else-if="!isDraftBox" size="small" link type="primary" @click="openPublication(row)">
                {{ row.status === 1 ? '开放范围' : '发布' }}
              </el-button>
              <el-button size="small" link class="remove-course" :disabled="deletingId !== null" :loading="deletingId === row.id" @click="handleDelete(row)">删除</el-button>
            </RowActions>
          </template>
        </el-table-column>
        <template #empty><AppEmpty :description="route.query.title || route.query.categoryId ? '没有符合条件的课程' : isDraftBox ? '没有创建中的课程' : '暂无课程'" /></template>
      </el-table>
      <el-pagination
        v-if="!loadFailed && pagination.total > pagination.pageSize"
        v-model:current-page="pagination.pageNum"
        v-model:page-size="pagination.pageSize"
        :total="pagination.total"
        :page-sizes="[5, 10, 20, 50]"
        :pager-count="5" :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
        @current-change="writeListQuery"
        @size-change="handleSizeChange"
      />
    </section>
    <CoursePublicationDialog
      v-model="publicationVisible"
      :course-id="publicationCourse?.id"
      :course-title="publicationCourse?.title"
      :administrative="isAdmin"
      :published="publicationCourse?.status === 1"
      @saved="loadCourses"
    />
  </div>
</template>

<script setup>
import TeacherOwner from '@/components/teaching/TeacherOwner.vue'
import { computed, ref, reactive, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Search } from '@element-plus/icons-vue'
import { useUserStore } from '@/store/user'
import { useConfirm } from '@/composables/useConfirm'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import RowActions from '@/components/ui/RowActions.vue'
import CoursePublicationDialog from '@/components/course/CoursePublicationDialog.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { ROW_SHEET_COLUMN_WIDTH, useNarrowScreen } from '@/composables/useNarrowScreen'
import { getCourses, deleteCourse, getCategories } from '@/utils/course'
import { getRecords, getTotal, requireSuccess } from '@/utils/apiHelpers'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const isAdmin = computed(() => userStore.isAdmin)
const isDraftBox = computed(() => route.name === 'CourseDrafts')
const { confirmDelete } = useConfirm()
const narrow = useNarrowScreen()
const courses = ref([]), categories = ref([]), deletingId = ref(null)
const publicationVisible = ref(false), publicationCourse = ref(null)
const searchForm = reactive({ title: '', categoryId: null })
const pagination = reactive({ pageNum: 1, pageSize: 10, total: 0 })
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  courses.value = []
  pagination.total = 0
})

const courseStatus = row => row.status === 1 ? '已发布' : row.setupStage && row.setupStage !== 'COMPLETED' ? '创建中' : '未发布'
const stageLabel = stage => ({ BASIC: '基本信息', MATERIALS: '课程资料', CONTENT: '课程内容' }[stage] || '基本信息')
const categoryLabel = course => course.categoryName || categories.value.find(category => Number(category.id) === Number(course.categoryId))?.name || '未分类'
const difficultyLabel = value => ({ beginner: '入门', intermediate: '基础', advanced: '进阶' }[value] || value)

const loadCourses = () => guarded(async isCurrent => {
  const res = requireSuccess(await getCourses({
    ...searchForm, pageNum: pagination.pageNum, pageSize: pagination.pageSize,
    box: isAdmin.value ? 'all' : isDraftBox.value ? 'drafts' : 'completed',
  }))
  if (!isCurrent()) return
  courses.value = getRecords(res.data)
  pagination.total = getTotal(res.data)
  if (!courses.value.length && pagination.total > 0 && pagination.pageNum > 1) {
    pagination.pageNum = Math.ceil(pagination.total / pagination.pageSize)
    writeListQuery()
  }
})

function writeListQuery() {
  const query = { pageNum: String(pagination.pageNum), pageSize: String(pagination.pageSize) }
  if (searchForm.title.trim()) query.title = searchForm.title.trim()
  if (searchForm.categoryId) query.categoryId = String(searchForm.categoryId)
  const target = { path: route.path, query }
  if (router.resolve(target).fullPath === route.fullPath) loadCourses()
  else router.replace(target)
}
function handleSearch() {
  pagination.pageNum = 1
  writeListQuery()
}
function handleSizeChange() {
  pagination.pageNum = 1
  writeListQuery()
}
function handleReset() {
  searchForm.title = ''
  searchForm.categoryId = null
  handleSearch()
}
function openCourse(row) {
  router.push({ name: 'CourseDetail', params: { id: row.id }, query: route.fullPath === '/courses' ? {} : { returnTo: route.fullPath } })
}
function handleEdit(row) {
  router.push({ name: 'CourseCreate', query: { id: row.id, returnTo: route.fullPath } })
}
function openPublication(row) {
  publicationCourse.value = row
  publicationVisible.value = true
}

async function handleDelete(row) {
  if (deletingId.value !== null) return
  deletingId.value = row.id
  try {
    if (!await confirmDelete(`删除“${row.title}”后将无法从课程列表恢复。确定删除？`, { confirmButtonText: '删除课程' })) return
    requireSuccess(await deleteCourse(row.id))
    ElMessage.success('删除成功')
    await loadCourses()
  } catch { /* The request client reports the failure and the row remains available. */ }
  finally { deletingId.value = null }
}

watch(() => route.fullPath, () => {
  if (!['/courses', '/courses/drafts'].includes(route.path)) return
  searchForm.title = typeof route.query.title === 'string' ? route.query.title : ''
  searchForm.categoryId = Number(route.query.categoryId) || null
  pagination.pageNum = Math.max(1, Number(route.query.pageNum) || 1)
  pagination.pageSize = [5, 10, 20, 50].includes(Number(route.query.pageSize)) ? Number(route.query.pageSize) : 10
  loadCourses()
}, { immediate: true })
onMounted(async () => {
  try { categories.value = getRecords(requireSuccess(await getCategories()).data) } catch { /* The course list remains available. */ }
})
</script>

<style scoped>
.course-list { gap: var(--space-4); }
.course-list-panel { box-shadow: none; border-radius: var(--radius-md); }
.draft-help { margin: 0; color: var(--text-subtle); font-size: var(--list-meta); }
.draft-help a { color: var(--accent); }
.published { color: var(--el-color-success); }
.remove-course:hover { color: var(--el-color-danger); }
.course-toolbar {
  padding: 14px 16px;
  border-bottom: 1px solid var(--line-subtle);
}

.course-toolbar :deep(.el-form--inline) {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
}

.course-toolbar :deep(.el-form-item) {
  margin: 0;
  min-width: 0;
}

.title-filter {
  width: 300px;
}

.category-filter {
  width: 180px;
}

.course-toolbar :deep(.el-input),
.course-toolbar :deep(.el-select) {
  width: 100%;
}

.course-list-panel :deep(.error-notice) {
  margin: var(--space-5);
}

.course-table :deep(th.el-table__cell) {
  padding-block: 9px;
  background: var(--surface-canvas);
  color: var(--text-subtle);
  font-size: var(--text-sm);
  font-weight: 600;
}

.course-table :deep(td.el-table__cell) {
  height: var(--list-row-height);
  padding-block: 6px;
  font-size: var(--list-body);
}

.course-table :deep(.el-table__cell:first-child .cell) {
  padding-left: var(--space-4);
}

.course-identity {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-width: 0;
}

.course-cover { width: 56px; height: 40px; object-fit: cover; border-radius: 4px; }
.course-identity-copy .row-title { font-size: 15px; }

.course-identity-copy {
  display: grid;
  line-height: 1.45;
  overflow-wrap: anywhere;
  min-width: 0;
}

.course-metadata,
.course-students {
  color: var(--text-subtle);
  font-size: var(--list-meta);
}

.course-metadata {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.course-table :deep(.row-actions > .el-button) {
  margin-left: 0;
  padding-inline: var(--space-1);
  font-size: 14px;
}

@media (max-width: 720px) {
  .course-toolbar {
    padding: var(--space-4);
  }

  .title-filter {
    width: 100%;
  }

  .category-filter {
    flex: 1;
  }

  .course-table :deep(.el-table__cell:first-child .cell) {
    padding-left: var(--space-4);
  }

  .course-table :deep(.el-button) { min-height: 44px; }
  .course-toolbar :deep(.el-input__wrapper), .course-toolbar :deep(.el-select__wrapper) { min-height: 44px; }
  .course-list-panel :deep(.el-pagination) { justify-content: center; padding-inline: 0; }
  .course-list-panel :deep(.el-pagination.is-background .number) { margin: 0; }
}
</style>
