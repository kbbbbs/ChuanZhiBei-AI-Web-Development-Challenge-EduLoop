<template>
  <nav class="student-class-switch" aria-label="课程与班级">
    <el-button link type="primary" @click="router.push({ name: 'MyClassList' })">我的课程</el-button>
    <span v-if="!location" role="alert">学习链接无效，请重新选择课程和班级。</span>
    <template v-else>
      <span v-if="!location.classId" role="status">
        {{ loading ? '正在查找教学班…' : choices.length ? '请选择本课程的教学班' : '当前课程没有可进入的教学班' }}
      </span>
      <span v-else-if="unavailable" role="alert">当前课程或教学班不可用，请重新选择。</span>
      <span v-else>{{ currentName || (loading ? '正在读取班级…' : '教学班 ' + location.classId) }}</span>
      <el-select
        v-if="location.classId || choices.length"
        aria-label="切换课程或班级"
        placeholder="切换课程或班级"
        filterable
        :loading="loading"
        :model-value="null"
        no-data-text="暂无可进入的教学班"
        @visible-change="onOpen"
        @change="choose"
      >
        <el-option
          v-for="item in choices"
          :key="item.id"
          :value="item.id"
          :label="[item.courseName, item.className || '教学班 ' + item.id, item.semester].filter(Boolean).join(' · ')"
        />
      </el-select>
      <el-button v-if="loadFailed" link type="danger" @click="loadChoices()">班级读取失败，重试</el-button>
    </template>
  </nav>
</template>

<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/store/user'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import request from '@/utils/request'
import { learningTarget, readStudentClasses } from './studentLearningContext'

const props = defineProps({ location: Object, unavailable: Boolean })
const route = useRoute()
const router = useRouter()
const user = useUserStore()
const currentName = ref('')
const choices = ref([])
const { loading, loadFailed, guarded, reset } = useGuardedLoad(() => { choices.value = [] })

function choose(id) {
  const row = choices.value.find(item => item.id === id)
  if (!row || !props.location || !user.isStudent) return
  const { courseId, classId, lessonId } = props.location
  if (classId === id && courseId === row.courseId && !props.unavailable) return
  // Only resolving a class-less link can carry a lesson across this selection.
  const resolving = !classId && courseId === row.courseId
  const target = learningTarget(route.name, { courseId: row.courseId, classId: id, lessonId: resolving ? lessonId : null })
  if (resolving) router.replace({ ...target, hash: route.hash })
  else if (props.unavailable) router.replace(target)
  else router.push(target)
}

const loadChoices = (withCourseNames = false) => guarded(async isCurrent => {
  choices.value = []
  const location = props.location
  if (!user.isStudent || !location) return
  const classes = await readStudentClasses((path, config) => request.get(path, { ...config, silentError: true }), isCurrent)
  if (!isCurrent()) return
  if (!location.classId) {
    choices.value = classes.filter(item => item.courseId === location.courseId)
    if (choices.value.length === 1) choose(choices.value[0].id)
    return
  }
  const current = classes.find(item => item.id === location.classId && item.courseId === location.courseId)
  currentName.value = current?.className || ''
  // The initial class label needs no cross-course requests. Resolve the selector's full labels on demand.
  if (!withCourseNames) return
  const names = new Map()
  for (const { courseId } of classes) {
    if (names.has(courseId)) continue
    const response = await request.get(`/courses/${courseId}`, { silentError: true }).catch(() => null)
    if (!isCurrent()) return
    names.set(courseId, response?.code === '200' && Number(response.data?.id) === courseId
      ? response.data.title : `课程 ${courseId}`)
  }
  choices.value = classes.map(item => ({ ...item, courseName: names.get(item.courseId) }))
})

function onOpen(visible) {
  if (visible && props.location?.classId) loadChoices(true)
}

watch([() => user.userId, () => user.roleCode, () => props.location?.courseId, () => props.location?.classId], () => {
  reset()
  choices.value = []
  currentName.value = ''
  if (props.location && user.isStudent) loadChoices()
}, { immediate: true })
</script>

<style scoped>
.student-class-switch {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  font-size: var(--text-sm);
  color: var(--text-subtle);
}
.student-class-switch .el-select { width: min(100%, 210px); }
</style>
