<template>
  <div class="teaching-context-picker" role="group" aria-label="教学范围" data-testid="teaching-context-picker">
    <el-select
      class="course-picker"
      aria-label="课程"
      data-testid="teaching-course-picker"
      :model-value="ctx.courseId"
      :placeholder="coursePlaceholder"
      :disabled="!ctx.courses.length"
      filterable
      clearable
      @change="changeCourse"
    >
      <el-option v-for="row in ctx.courses" :key="row.id" :value="row.id" :label="row.title" />
    </el-select>
    <el-select
      v-if="!courseOnly"
      class="class-picker"
      aria-label="教学班"
      data-testid="teaching-class-picker"
      :model-value="ctx.classId"
      :placeholder="classPlaceholder"
      :disabled="ctx.loading || !ctx.classes.length"
      filterable
      clearable
      @change="changeClass"
    >
      <el-option v-for="row in ctx.classes" :key="row.id" :value="row.id" :label="row.className">
        {{ row.className }}<span v-if="row.semester" class="semester">{{ row.semester }}</span>
      </el-option>
    </el-select>
    <span v-if="ctx.error" class="feedback" role="alert">
      {{ ctx.error }}
      <el-button type="primary" link @click="ctx.retry()">重试</el-button>
    </span>
    <span v-else-if="ctx.invalidLink" class="feedback" role="status">链接中的课程或教学班不可用</span>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useTeachingContext } from '@/composables/useTeachingContext'

const props = defineProps({ courseOnly: Boolean })
const emit = defineEmits(['change'])
const ctx = useTeachingContext()

const coursePlaceholder = computed(() => {
  if (ctx.courses.length || ctx.error) return '选择课程'
  return ctx.loading ? '正在加载课程' : '暂无可选课程'
})
const classPlaceholder = computed(() => {
  if (!ctx.courseId) return '请先选择课程'
  if (ctx.loading) return '正在加载教学班'
  return ctx.classes.length || ctx.error ? '教学班（可选）' : '暂无教学班'
})

function changeCourse(id) {
  ctx.selectCourse(id)
  emit('change', { courseId: ctx.courseId, classId: props.courseOnly ? null : ctx.classId })
}

function changeClass(id) {
  ctx.selectClass(id)
  emit('change', { courseId: ctx.courseId, classId: ctx.classId })
}
</script>

<style scoped>
.teaching-context-picker {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
  min-width: 0;
}

.course-picker,
.class-picker {
  width: auto;
  min-width: min(100%, 140px);
  flex: 1 1 180px;
}

.class-picker { flex-basis: 150px; }
.semester { margin-left: var(--space-2); color: var(--text-subtle); font-size: var(--text-xs); }
.feedback {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  color: var(--caution);
  font-size: var(--text-sm);
}
</style>
