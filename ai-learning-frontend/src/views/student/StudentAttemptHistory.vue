<template>
  <div class="workspace-page history-page">
    <PageHeader title="我的作答历史">
      <template #actions>
        <el-button v-if="target" type="primary" @click="returnToLesson">返回课时</el-button>
        <el-button v-else @click="router.push({ name: 'LearningRoutes' })">课时进度</el-button>
      </template>
    </PageHeader>
    <div v-if="target" class="study-list">
      <R19AttemptHistory :course-id="target.courseId" :class-id="target.classId" :lesson-release-id="target.lessonReleaseId" />
    </div>
    <p v-else role="alert">缺少有效的教学班、课时或版本，请从课时进度重新进入。</p>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '@/components/ui/PageHeader.vue'
import R19AttemptHistory from '@/components/learning/r19/R19AttemptHistory.vue'
import { learningLocation, learningTarget } from './studentLearningContext'

const route = useRoute()
const router = useRouter()
const target = computed(() => {
  const location = learningLocation(route)
  const { lessonReleaseId } = route.query
  if (!location?.classId || !location.lessonId || typeof lessonReleaseId !== 'string'
    || !/^[a-zA-Z0-9._:-]{1,128}$/.test(lessonReleaseId)) return null
  return { ...location, lessonReleaseId }
})

function returnToLesson() {
  // CourseLearn resolves access and the current publication again before mounting the lesson.
  router.push({ ...learningTarget('CourseLearn', target.value), hash: '#r19-history' })
}
</script>

<style scoped src="./studyList.css"></style>
<style scoped>
.study-list {padding-block:16px}
.study-list :deep(.el-checkbox) {min-height:44px}
.history-page { max-width: 920px; margin-inline: auto; }
</style>
