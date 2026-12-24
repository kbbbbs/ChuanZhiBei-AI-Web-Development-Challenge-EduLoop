<template>
  <div class="class-workspace">
    <p v-if="context.loading" role="status">正在核对教学班…</p>
    <section v-else-if="!available" role="alert">
      <h2>教学班不可用</h2><p>{{ context.error || '请核对课程和教学班，或重新选择你有权管理的班级。' }}</p>
      <router-link to="/teaching-classes">选择教学班</router-link>
    </section>
    <template v-else>
      <header class="class-heading">
        <div>
          <h1>{{ classTitle }}</h1>
          <p v-if="classStatus">{{ classStatus }}</p>
        </div>
        <select aria-label="切换教学班" :value="context.classId" :disabled="publishing" @change="changeClass($event.target.value)">
          <option v-for="row in context.classes" :key="row.id" :value="row.id">{{ row.className }}</option>
        </select>
      </header>
      <nav aria-label="本班教学管理">
        <router-link v-for="item in tabs" :key="item.id" :to="{query:{courseId:context.courseId,tab:item.id}}" :aria-current="tab===item.id?'page':undefined">{{ item.title }}</router-link>
      </nav>
      <ClassRoster v-if="tab==='students'" :key="group.id" :class-id="group.id" :class-name="group.className" />
      <ExamList v-else-if="tab==='homeworks'||tab==='exams'" :key="context.classId+'-'+tab" :in-class-kind="tab==='homeworks'?'HOMEWORK':'EXAM'"/>
      <ClassPublicationPanel v-else-if="tab==='content'" :key="[group.id,route.query.projectId,route.query.lessonId].join('-')"
        :course-id="context.courseId" :course-title="context.course.title" :group="group" :initial-project-id="route.query.projectId"
        :initial-lesson-id="route.query.lessonId"
        @busy="publishing = $event" @opened="markOpened" />
      <ClassOverview v-else :key="group.id" v-bind="scope" />
    </template>
  </div>
</template>
<script setup>
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ExamList from './ExamList.vue'
import ClassRoster from './ClassRoster.vue'
import ClassOverview from './ClassOverview.vue'
import ClassPublicationPanel from './ClassPublicationPanel.vue'
import { useTeachingContext } from '@/composables/useTeachingContext'

const route = useRoute()
const router = useRouter()
const context = useTeachingContext()
const group = computed(() => context.teachingClass)
const classTitle = computed(() => {
  const course = context.course.title
  const name = group.value.className
  return name?.includes(course) ? name : [course,name].filter(Boolean).join(' · ')
})
const classStatus = computed(() => [
  group.value.semester, group.value.courseOpen ? '课程已开放' : '课程未开放', group.value.status === 0 && '已结束',
].filter(Boolean).join(' · '))
const publishing = ref(false)
const available = computed(() => context.ready && !context.invalidLink && context.course && group.value &&
  route.params.classId === String(group.value.id) && group.value.courseId === context.courseId &&
  (route.query.courseId == null || route.query.courseId === String(context.courseId)))
const scope = computed(() => ({courseId:context.courseId,classId:context.classId}))
const tabs = [{id:'overview',title:'班级概览'},{id:'students',title:'学生名单'},
  {id:'content',title:'教学内容'},{id:'homeworks',title:'作业管理'},{id:'exams',title:'考试管理'}]
// Previous ?tab=analytics links still land on the class containing that report.
const tab = computed(() => tabs.some(item => item.id === route.query.tab) ? route.query.tab : 'overview')
function markOpened(id) {
  if (group.value?.id === id) group.value.courseOpen = true
}
function changeClass(id) {
  router.push({path:'/teaching-classes/'+id,query:{courseId:context.courseId,tab:tab.value}})
}

</script>
<style scoped>
.class-workspace {display:grid;grid-template-columns:minmax(0,1fr);gap:15px;color:var(--text-body);
  background:var(--surface-base);padding:clamp(14px,2vw,24px);border-radius:8px}
.class-heading {display:flex;align-items:center;gap:12px;flex-wrap:wrap;justify-content:space-between}
h1 {color:var(--text-strong);margin:0;font-size:var(--list-title);line-height:1.45;overflow-wrap:anywhere}
.class-heading p {margin:4px 0 0;font-size:13px;color:var(--text-subtle)}
select {height:38px;padding:0 12px;min-width:0;max-width:min(100%,360px);border:1px solid var(--line-default);
  border-radius:6px;background:var(--surface-base);color:inherit;font:inherit;font-size:14px;text-overflow:ellipsis}
nav {display:flex;gap:28px;border-bottom:1px solid var(--line-subtle);flex-wrap:wrap;white-space:nowrap}
a {color:var(--accent);text-decoration:none}
nav a {padding:10px 0;color:var(--text-body);border-bottom:3px solid transparent;font-size:15px}
nav a:hover,nav a[aria-current="page"] {color:var(--accent);border-color:currentColor}
nav a[aria-current="page"] {font-weight:600}
.class-workspace>section[role="alert"] {line-height:1.75}
h2 {color:var(--text-strong);margin:0;font-size:var(--text-xl)}
@media(max-width:650px){
  .class-workspace {padding:14px 12px;gap:12px}
  .class-heading {gap:8px}
  select {width:100%;height:44px;font-size:16px}
  nav {gap:0 5px;justify-content:space-between}
  nav a {min-height:44px;padding:10px 0;font-size:clamp(12px,3.4vw,14px)}
}
</style>
