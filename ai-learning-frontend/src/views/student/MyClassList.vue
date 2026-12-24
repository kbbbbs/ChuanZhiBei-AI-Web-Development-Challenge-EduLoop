<template>
  <div class="my-classes workspace-page" v-loading="loading">
    <PageHeader
      title="我的课程"
    >
      <template #actions>
        <el-button :loading="loading" @click="loadClasses">刷新</el-button>
      </template>
    </PageHeader>

    <ErrorNotice
      v-if="loadFailed"
      title="班级列表未加载"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadClasses"
    />

    <ErrorNotice
      v-if="skippedCount"
      title="部分班级未加载"
      :message="`有 ${skippedCount} 个班级读取失败，下方列表不完整。`"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadClasses"
    />

    <div v-if="!loading && !allClassList.length && !loadFailed && !skippedCount" class="empty-panel">
      <AppEmpty description="暂无已开放的课程，请联系任课教师或管理员。" />
    </div>

    <section v-if="classList.length" class="study-list" aria-label="我的课程">
      <article v-for="row in classList" :key="row.classId" class="study-line course-card">
        <div class="study-copy">
          <small>{{ row.className }} · {{ row.semester || '当前学期' }}</small>
          <h2>{{ row.courseName }}</h2>
          <p v-if="row.difficulty || row.rating">
            {{ row.difficulty }} <span v-if="row.rating">评分 {{ row.rating }}</span>
          </p>
          <details v-if="row.courseDescription || row.description || row.paperCount">
            <summary>{{ row.paperCount ? '课程简介与相关论文（' + row.paperCount + ' 篇）' : '课程简介' }}</summary>
            <p>{{ row.courseDescription || row.description }}</p>
            <p v-if="row.paperCount">{{ row.yearRange }} {{ row.directions?.join('、') }}</p>
          </details>
        </div>
        <div class="study-actions">
          <el-button type="primary" :disabled="!canOpenCourse(row)" @click="handleLearn(row)">继续学习</el-button>
          <el-button :disabled="!canOpenCourse(row)" @click="handleMap(row)">选择课时</el-button>
        </div>
      </article>
    </section>

    <el-pagination
      v-if="allClassList.length > pagination.pageSize"
      class="list-pagination"
      v-model:current-page="pagination.pageNum"
      v-model:page-size="pagination.pageSize"
      :total="allClassList.length"
      :page-sizes="[5, 10, 20, 50]"
      :pager-count="5"
      layout="total, sizes, prev, pager, next"
      @size-change="handleSizeChange"
    />
  </div>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { paginateRecords, requireSuccess } from '@/utils/apiHelpers'
import { useUserStore } from '@/store/user'
import request from '@/utils/request'
import { learningTarget, readStudentClasses } from './studentLearningContext'

const router = useRouter()
const user = useUserStore()

const allClassList = ref([])
const pagination = reactive({
  pageNum: 1,
  pageSize: 10
})
const classList = computed(() => paginateRecords(allClassList.value, pagination.pageNum, pagination.pageSize))
const skippedCount = ref(0)
const difficultyNames = { beginner:'入门', intermediate:'基础', advanced:'进阶' }
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  allClassList.value = []
  skippedCount.value = 0
})

const loadClassRow = async (teachingClass) => {
  if (!teachingClass?.courseId) return null
  const courseRes = requireSuccess(await request.get(`/courses/${teachingClass.courseId}`, { silentError: true }))
  const course = courseRes.data
  if (Number(course?.id) !== teachingClass.courseId || !course?.title) throw new Error('课程信息已变更')
  return {
    ...teachingClass,
    classId: teachingClass.id,
    courseId: teachingClass.courseId,
    className: teachingClass.className || `教学班${teachingClass.id}`,
    courseName: course.title || '-',
    courseDescription: course.description || '',
    difficulty: difficultyNames[course.difficulty] || course.difficulty || '',
    rating: course.rating || '',
    paperLoading: true,
    paperCount: 0,
    directions: [],
    sampleTitle: '',
    yearRange: ''
  }
}

const loadClasses = () => guarded(async (isCurrent) => {
  if (!user.isStudent) return
  const teachingClasses = await readStudentClasses(request.get, isCurrent)
  if (!isCurrent()) return
  const rows = []
  let skipped = 0
  for (const item of teachingClasses) {
    try {
      const row = await loadClassRow(item)
      if (row) rows.push(row)
    } catch (e) {
      // One deleted course must not hide the student's other classes.
      skipped += 1
    }
    if (!isCurrent()) return
  }
  allClassList.value = rows
  skippedCount.value = skipped
  normalizePage()
  // 加载每门课程的论文方向；经响应式数组访问，结果才会更新到卡片
  allClassList.value.forEach(row => { loadPaperDirections(row) })
})

const normalizePage = () => {
  const maxPage = Math.max(1, Math.ceil(allClassList.value.length / pagination.pageSize))
  if (pagination.pageNum > maxPage) {
    pagination.pageNum = maxPage
  }
}

const handleSizeChange = () => {
  pagination.pageNum = 1
}

const loadPaperDirections = async (row) => {
  if (!row.courseName || row.courseName === '-') {
    row.paperLoading = false
    return
  }
  try {
    const res = await request.get('/api/paper/course-directions', {
      params: { keyword: row.courseName },
      silentError: true
    })
    if (res.code === '200' && res.data) {
      row.paperCount = res.data.paperCount || 0
      row.directions = res.data.directions || []
      row.sampleTitle = (res.data.sampleTitles && res.data.sampleTitles[0]) || ''
      row.yearRange = res.data.yearRange || ''
    }
  } catch (e) {
    // ignore
  } finally {
    row.paperLoading = false
  }
}

const canOpenCourse = (row) => {
  return Number.isFinite(Number(row?.courseId)) && Number(row.courseId) > 0 && Number.isFinite(Number(row?.classId)) && Number(row.classId) > 0
}

const handleMap = (row) => {
  if (!canOpenCourse(row)) {
    ElMessage.warning('课程信息不完整，暂不能选择课时')
    return
  }
  router.push(learningTarget('LearningMap', row))
}

const handleLearn = (row) => {
  if (!canOpenCourse(row)) {
    ElMessage.warning('课程信息不完整，暂不能进入学习')
    return
  }
  router.push(learningTarget('CourseLearn', row))
}

watch([() => user.userId, () => user.roleCode], () => {
  allClassList.value = []
  skippedCount.value = 0
  pagination.pageNum = 1
  loadClasses()
}, { immediate: true })
</script>

<style scoped src="./studyList.css"></style>
