<template>
  <div class="learning-routes workspace-page" v-loading="loading">
    <PageHeader title="课时进度">
      <template #actions><el-button :loading="loading" @click="loadRoutes">刷新</el-button></template>
    </PageHeader>

    <ErrorNotice
      v-if="loadFailed"
      title="课时进度未加载"
      message="请确认网络后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadRoutes"
    />
    <ErrorNotice
      v-if="skippedCount"
      title="部分课时进度未加载"
      :message="`有 ${skippedCount} 个教学班读取失败，下方课时进度不完整，概览已隐藏。`"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadRoutes"
    />

    <section v-if="!loading && !loadFailed && !skippedCount" class="study-totals" aria-label="进度概览">
      <div class="progress-total"><span>已加入教学班</span><strong>{{ routes.length }}</strong></div>
      <div class="progress-total"><span>已解锁课时</span><strong>{{ totalUnlocked }}</strong></div>
      <div class="progress-total"><span>已完成课时</span><strong>{{ totalDone }}</strong></div>
    </section>

    <div v-if="!loading && !routes.length && !loadFailed && !skippedCount" class="empty-panel">
      <AppEmpty description="暂无已开放的教学班。课程开放后，课时进度会显示在这里。" />
    </div>

    <section v-else-if="routes.length" class="study-list" aria-label="班级课时进度">
      <article v-for="item in routes" :key="item.classId" class="study-line route-card">
        <div class="study-copy">
          <small>{{ item.className }} · {{ item.semester || '当前学期' }}</small>
          <h2>{{ item.courseName }}</h2>
          <p v-if="item.currentNode">当前课时 · {{ item.currentNode.title }}</p>
          <p v-else>{{ item.path.length ? '暂无已解锁课时' : '暂无已发布课时' }}</p>
        </div>
        <div class="progress">
          <small>已完成 {{ item.done }} / {{ item.path.length }} 课时 · 已解锁 {{ item.unlocked }} 课时</small>
          <el-progress :percentage="item.progressPercent" :show-text="false" />
        </div>
        <div class="study-actions">
          <el-button type="primary" :disabled="!item.currentNode" @click="openNode(item, item.currentNode)">进入当前课时</el-button>
          <el-button @click="openMap(item)">查看全部课时</el-button>
        </div>
        <details v-if="item.path.length" class="lesson-preview">
          <summary>课时进度明细</summary>
          <button v-for="node in item.path" :key="node.id" type="button" :disabled="!node.unlocked" @click="openNode(item,node)">
            <span>{{ node.unlocked ? node.title : '尚未解锁' }}</span>
            <span>{{ !node.unlocked ? '完成前一课时后解锁' : node.progress >= 100 ? '已完成' : (node.progress || 0) + '%' }}</span>
          </button>
        </details>
      </article>
    </section>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { requireSuccess } from '@/utils/apiHelpers'
import request from '@/utils/request'
import { learningTarget, readStudentClasses, requireClassExperience, selectPathNode } from './studentLearningContext'

const router = useRouter()
const userStore = useUserStore()
const routes = ref([])
const skippedCount = ref(0)
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  routes.value = []
  skippedCount.value = 0
})

const totalUnlocked = computed(() => routes.value.reduce((sum, item) => sum + item.path.filter(node => node.unlocked).length, 0))
const totalDone = computed(() => routes.value.reduce((sum, item) => sum + item.path.filter(node => Number(node.progress) >= 100).length, 0))

const loadRouteRow = async (teachingClass) => {
  const { id: classId, courseId } = teachingClass
  const [courseRes, experienceRes] = await Promise.all([
    request.get(`/courses/${teachingClass.courseId}`, { silentError: true }),
    request.get(`/courses/${teachingClass.courseId}/experience`, {
      params: { classId },
      silentError: true,
    }),
  ])
  const course = requireSuccess(courseRes).data
  const experience = requireClassExperience(experienceRes, { classId, courseId })
  if (Number(course?.id) !== courseId || !course?.title) throw new Error('课程信息已变更')
  const path = experience.path || []
  const done = path.filter(node => Number(node.progress) >= 100).length
  return {
    classId,
    courseId,
    className: teachingClass.className || `教学班 ${classId}`,
    semester: teachingClass.semester || '',
    courseName: course.title || experience.overview?.title || '未命名课程',
    path,
    done,
    unlocked: path.filter(node => node.unlocked).length,
    currentNode: selectPathNode(path),
    progressPercent: path.length ? Math.round((done / path.length) * 100) : 0,
  }
}

const loadRoutes = () => guarded(async (isCurrent) => {
  if (!userStore.isStudent) return
  const classes = await readStudentClasses(request.get, isCurrent)
  if (!isCurrent()) return
  const rows = []
  let skipped = 0
  for (const teachingClass of classes) {
    try {
      rows.push(await loadRouteRow(teachingClass))
    } catch {
      // A course that fails must not read as zero progress, nor hide the other routes.
      skipped += 1
    }
    if (!isCurrent()) return
  }
  routes.value = rows
  skippedCount.value = skipped
})

const openMap = (item) => {
  router.push(learningTarget('LearningMap', item))
}

const openNode = (item, node) => {
  if (!node?.unlocked) {
    ElMessage.info('请先完成前一课时，再进入本节。')
    return
  }
  router.push(learningTarget('CourseLearn', { ...item, lessonId: node.id }))
}

watch([() => userStore.userId, () => userStore.roleCode], () => {
  routes.value = []
  skippedCount.value = 0
  loadRoutes()
}, { immediate: true })
</script>

<style scoped src="./studyList.css"></style>
<style scoped>
.progress {min-width:min(230px,100%);display:grid;gap:8px}
.lesson-preview {flex:1 1 100%;margin:0}
.lesson-preview button {
  background:none; border:0; border-top:1px solid var(--line-subtle); color:var(--text-body);
  width:100%; display:flex; align-items:center; justify-content:space-between; gap:12px;
  min-height:44px; text-align:left; cursor:pointer; overflow-wrap:anywhere;
}
.lesson-preview button:disabled {color:var(--text-subtle);cursor:not-allowed}
.lesson-preview button:enabled:hover {color:var(--accent)}
</style>
