<template>
  <div class="workspace-page">
    <PageHeader title="智能备课" />
    <section class="picker-panel">
      <TeachingContextPicker course-only />
      <el-button type="primary" :disabled="!ctx.courseId || !ctx.ready || ctx.loading || !!ctx.error || ctx.invalidLink" @click="open()">
        进入智能备课
      </el-button>
      <router-link v-if="ctx.ready && !ctx.courses.length" to="/courses">前往课程管理</router-link>
    </section>
  </div>
</template>

<script setup>
import { watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import PageHeader from '@/components/ui/PageHeader.vue'
import TeachingContextPicker from '@/components/teaching/TeachingContextPicker.vue'
import { useTeachingContext } from '@/composables/useTeachingContext'

const ctx = useTeachingContext()
const router = useRouter()
const route = useRoute()
function open(id = ctx.courseId) {
  if (!id || ctx.loading || ctx.error || ctx.invalidLink || !ctx.courses.some(c => c.id === id)) return
  const query = { tab: 'preparation' }
  for (const key of ['projectId', 'prepStep', 'lessonKey']) {
    if (typeof route.query[key] === 'string') query[key] = route.query[key]
  }
  router.replace({ name: 'CourseDetail', params: { id }, query })
}
// Resolve a single course or an explicit course link only after membership checks.
// With multiple courses a deliberate selection in the chooser still requires the button.
watch(() => [ctx.ready, ctx.loading, ctx.invalidLink, route.query.courseId], () => {
  if (!ctx.ready || ctx.loading || ctx.invalidLink || ctx.error || route.name !== 'LessonPreparation') return
  if (route.query.courseId && String(ctx.courseId) === route.query.courseId) open(ctx.courseId)
  else if (!route.query.courseId && ctx.courses.length === 1) open(ctx.courses[0].id)
}, { immediate: true, flush: 'post' })
</script>

<style scoped>
.picker-panel {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-4);
  padding-block: var(--space-4);
  border-top: 1px solid var(--line-subtle);
}
@media (max-width: 560px) {
  .picker-panel { align-items: stretch; flex-direction: column; gap: 12px; }
  .picker-panel :deep(.el-select), .picker-panel :deep(.el-form-item) { width: 100%; }
  .picker-panel .el-button { min-height: 44px; }
}
</style>
