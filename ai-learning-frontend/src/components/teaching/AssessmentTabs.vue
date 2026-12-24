<template>
  <nav v-if="user.isTeacher" class="assessment-tabs" aria-label="本班考核">
    <router-link v-if="group" class="class-link" :title="group.className" :to="{path:'/teaching-classes/'+group.id,query:{courseId:group.courseId}}">{{ group.className }}</router-link>
    <router-link v-else :to="target('/teaching-classes')">选择教学班</router-link>
    <router-link v-if="group" :to="classTab('HOMEWORK')">作业管理</router-link>
    <router-link v-if="group" :to="classTab('EXAM')">考试管理</router-link>
  </nav>
  <nav v-else class="assessment-tabs" :aria-label="homework ? '作业管理' : '考试管理'">
    <router-link :to="target(homework ? '/homeworks' : '/exams')">{{ homework ? '作业列表' : '考试列表' }}</router-link>
    <router-link :to="target(homework ? '/homework-papers' : '/papers')">{{ homework ? '作业题卷' : '试卷管理' }}</router-link>
  </nav>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { navigationTarget } from '@/layout/navigation'
import { useTeachingContext } from '@/composables/useTeachingContext'
import { useUserStore } from '@/store/user'
import { classLink } from '@/components/assessment/wizard'

const route = useRoute()
const user = useUserStore()
const context = useTeachingContext()
const library = computed(() => ['QuestionList','PaperList','HomeworkPaperList'].includes(route.name))
const group = computed(() => context.ready && !context.invalidLink && String(context.classId)===route.query.classId ? context.teachingClass : null)
const classTab = kind => classLink(kind,{courseId:group.value.courseId,classId:group.value.id})
const homework = computed(() => route.meta.assessmentType === 'HOMEWORK')
function target(path) {
  // The dashboard may keep a course selected after a library search is reset.
  if (library.value && route.query.courseId !== String(context.courseId)) return path
  return navigationTarget(path, user.roleCode, context)
}
</script>

<style scoped>
.assessment-tabs {
  display: flex;
  flex-wrap: nowrap;
  gap: var(--space-6);
  min-width: 0;
  overflow-x: auto;
  border-bottom: 1px solid var(--line-subtle);
}
.assessment-tabs a {
  flex: none;
  padding: 8px 0 10px;
  font-size: var(--list-body);
  font-weight: 500;
  line-height: 22px;
  white-space: nowrap;
  text-decoration: none;
  color: var(--text-subtle);
  border-bottom: 2px solid transparent;
}
.assessment-tabs .class-link {
  flex-shrink: 1;
  min-width: 4em;
  overflow: hidden;
  text-overflow: ellipsis;
}
.assessment-tabs a:hover { color: var(--accent-hover); }
.assessment-tabs a:focus-visible { outline-offset: -2px; }
.assessment-tabs .router-link-active {
  color: var(--accent);
  font-weight: 650;
  border-bottom-color: currentColor;
}
@media (max-width: 720px) {
  .assessment-tabs { gap: clamp(12px, 5vw, 20px); }
  .assessment-tabs a { padding-block: 10px; }
}
</style>
