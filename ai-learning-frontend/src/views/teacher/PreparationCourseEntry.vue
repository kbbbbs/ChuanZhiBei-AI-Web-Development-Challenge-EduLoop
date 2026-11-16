<template>
  <div class="workspace-page workspace-page--narrow">
    <PageHeader eyebrow="智能备课" title="选择备课课程" description="备课草稿和生成结果会保存在所属课程中。" />
    <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button link @click="load">重新加载</el-button></el-alert>
    <section class="content-panel" v-loading="loading">
      <el-form label-position="top">
        <el-form-item label="所属课程"><el-select v-model="selectedCourseId" filterable placeholder="选择课程"><el-option v-for="course in courses" :key="course.id" :label="course.title" :value="Number(course.id)" /></el-select></el-form-item>
      </el-form>
      <div class="entry-actions"><el-button @click="router.push('/courses/create')">新建课程</el-button><el-button type="primary" :loading="binding" :disabled="!selectedCourseId" @click="enter">{{ projectId ? '关联草稿并继续' : '进入智能备课' }}</el-button></div>
    </section>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageHeader from '@/components/ui/PageHeader.vue'
import request from '@/utils/request'
import { getRecords, requireSuccess } from '@/utils/apiHelpers'
const route = useRoute(), router = useRouter()
const projectId = computed(() => route.query.projectId || route.query.draftId || route.query.id)
const courses = ref([]), selectedCourseId = ref(null), loading = ref(false), binding = ref(false), error = ref('')
function destination(courseId) { return { path: `/courses/${courseId}`, query: { tab: 'preparation', ...(projectId.value ? { projectId: projectId.value } : {}) } } }
async function load() {
  loading.value = true; error.value = ''
  try {
    if (projectId.value) {
      const project = requireSuccess(await request.get(`/api/preparations/${projectId.value}`)).data
      const courseId = project.config?.targetCourseId || project.targetCourseId || project.publishedCourseId
      if (courseId) {
        await router.replace(destination(courseId))
        return
      }
    }
    courses.value = getRecords(requireSuccess(await request.get('/courses/my')).data)
    const requestedCourse = Number(route.query.courseId)
    if (requestedCourse && courses.value.some(course => Number(course.id) === requestedCourse)) {
      selectedCourseId.value = requestedCourse
      if (!projectId.value) await router.replace(destination(requestedCourse))
    }
  } catch (problem) { error.value = problem.message || '课程或备课草稿未读取，可重试' }
  finally { loading.value = false }
}
async function enter() {
  binding.value = true; error.value = ''
  try {
    if (projectId.value) requireSuccess(await request.post(`/api/preparations/${projectId.value}/bind-course`, { courseId: selectedCourseId.value }))
    await router.replace(destination(selectedCourseId.value))
  } catch (problem) { error.value = problem.message || '草稿关联失败，可重试' }
  finally { binding.value = false }
}
onMounted(load)
</script>

<style scoped>
.entry-actions { display: flex; justify-content: flex-end; gap: 12px; }
.el-select { width: 100%; }
</style>
