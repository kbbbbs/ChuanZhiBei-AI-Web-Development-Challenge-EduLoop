<template>
  <el-card v-loading="loading" class="lesson-sidebar-card">
    <template #header>
      <div class="sidebar-header">
        <span class="outline-label"><el-icon aria-hidden="true"><Reading /></el-icon>课程目录</span>
        <el-tooltip v-if="!preview" content="收起课程目录" placement="right">
          <el-button
            :icon="Fold"
            circle
            text
            aria-label="收起课程目录"
            @click="emit('collapse')"
          />
        </el-tooltip>
      </div>
      <div class="course-title">{{ title || '课程学习' }}</div>
      <div v-if="!preview && allLessons.length && !loadFailed" class="course-progress">
        <div class="progress-copy"><span>已完成</span><strong>{{ completedCount }} / {{ allLessons.length }} 课时</strong></div>
        <div role="progressbar" aria-label="课时完成进度" aria-valuemin="0" :aria-valuemax="allLessons.length" :aria-valuenow="completedCount">
          <div :style="{ width: (completedCount / allLessons.length * 100) + '%' }" />
        </div>
      </div>
    </template>

    <el-collapse v-model="activeChapter" accordion>
      <el-collapse-item v-for="chapter in chapters" :key="chapter.id" :name="chapter.id">
        <template #title>
          <strong>{{ chapter.title }}</strong>
        </template>

        <button v-for="(lesson, index) in chapter.lessons" :key="lesson.id"
                type="button"
                :class="['lesson-item', { active: currentId === lesson.id, locked: isLessonLocked(lesson.id) }]"
                :aria-current="currentId === lesson.id ? 'true' : undefined"
                :aria-disabled="isLessonLocked(lesson.id)"
                @click="emit('select', lesson)">
          <span v-if="!/^\s*(?:\d+(?:\.\d+)+|第\s*[一二三四五六七八九十百\d]+\s*课)/.test(lesson.title)" class="lesson-number" aria-hidden="true">{{ String(index + 1).padStart(2, '0') }}</span>
          <span class="lesson-name">{{ lesson.title }}<small v-if="isLessonLocked(lesson.id)">完成前一课时后解锁</small></span>
          <el-icon v-if="isLessonLocked(lesson.id)" class="lesson-state lesson-state--locked" aria-hidden="true"><Lock /></el-icon>
          <el-icon v-if="isLessonCompleted(lesson.id)" class="lesson-state lesson-state--done" aria-label="已完成"><Check /></el-icon>
        </button>
      </el-collapse-item>
    </el-collapse>
  </el-card>
</template>

<script setup>
import { computed } from 'vue'
import { Check, Fold, Lock, Reading } from '@element-plus/icons-vue'

const activeChapter = defineModel()
const emit = defineEmits(['select', 'collapse'])
const props = defineProps({
  chapters: { type: Array, required: true },
  title: String,
  currentId: [Number, String],
  preview: Boolean,
  loading: Boolean,
  loadFailed: Boolean,
  isLessonLocked: { type: Function, default: () => false },
  isLessonCompleted: { type: Function, default: () => false },
})
const allLessons = computed(() => props.chapters.flatMap(chapter => chapter.lessons || []))
const completedCount = computed(() => allLessons.value.filter(lesson => props.isLessonCompleted(lesson.id)).length)
</script>

<style scoped>
.sidebar-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.outline-label { display: flex; align-items: center; gap: 7px; color: var(--accent); font-size: var(--text-sm); font-weight: 600; }
.course-title { margin-top: 5px; color: var(--text-strong); font-size: var(--text-lg); font-weight: 650; line-height: 1.5; overflow-wrap: anywhere; }
.course-progress { margin-top: 14px; }
.progress-copy { display: flex; justify-content: space-between; color: var(--text-subtle); font-size: var(--text-xs); }
.progress-copy strong { font-variant-numeric: tabular-nums; color: var(--text-body); }
.course-progress [role="progressbar"] { margin-top: 6px; height: 5px; background: var(--line-subtle); border-radius: 8px; }
.course-progress [role="progressbar"] > div { height: 100%; border-radius: inherit; background: var(--positive); }
.lesson-sidebar-card { --el-card-padding: 16px; }
.lesson-sidebar-card :deep(.el-card__header) { background: linear-gradient(135deg, var(--surface-accent), var(--surface-base)); }
.lesson-sidebar-card :deep(.el-card__body) { padding: 6px 12px; }
.lesson-sidebar-card :deep(.el-collapse) { border: none; }
.lesson-sidebar-card :deep(.el-collapse-item__header) { min-height: 46px; line-height: 1.5; padding: 10px 5px; text-align: left; height: auto; }
.lesson-sidebar-card :deep(.el-collapse-item__wrap) { border-bottom: 0; }
.lesson-sidebar-card :deep(.el-collapse-item__content) { padding-bottom: 6px; }
.lesson-number { align-self: flex-start; margin-top: 2px; font-size: var(--text-xs); font-variant-numeric: tabular-nums; }
.lesson-name { flex: 1; min-width: 0; overflow-wrap: anywhere; }
.lesson-name small { font-size: var(--text-xs); display: block; margin-top: 2px; }

.lesson-item {
  width: 100%;
  padding: 8px 10px;
  color: var(--text-body);
  background: transparent;
  border: 0;
  cursor: pointer;
  border-radius: var(--radius-md);
  margin-bottom: 4px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  font-size: var(--text-sm);
  line-height: 1.5;
  text-align: left;
  transition: background-color .12s var(--ease-standard), color .12s var(--ease-standard);
}

.lesson-item:hover {
  background: var(--surface-hover);
}

.lesson-item.active {
  box-shadow: inset 3px 0 0 var(--accent);
  background: var(--surface-accent);
  color: var(--accent);
  font-weight: 600;
}

.lesson-item.locked {
  cursor: not-allowed;
  color: var(--text-subtle);
  background: transparent;
}

.lesson-item.locked:hover {
  background: var(--surface-sunken);
}

.lesson-state {
  flex: 0 0 auto;
}

.lesson-state--locked {
  color: var(--text-subtle);
}

.lesson-state--done {
  color: var(--positive);
}
</style>
