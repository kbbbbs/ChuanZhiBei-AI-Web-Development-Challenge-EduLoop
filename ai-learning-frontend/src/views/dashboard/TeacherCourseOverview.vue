<template>
  <section aria-label="课程草稿" class="summary">
    <header>
      <h2>课程草稿</h2>
      <router-link :to="preparation">进入备课</router-link>
    </header>
    <p v-if="draftsFailed" role="alert">草稿暂时无法读取。<button @click="readDrafts">重新加载</button></p>
    <p v-else-if="!drafts" role="status">正在读取草稿…</p>
    <p v-else-if="!drafts.length">尚无已保存的课程草稿</p>
    <ul v-else>
      <li v-for="draft in (showAll ? drafts : drafts.slice(0, 3))" :key="draft.id">
        <div class="identity">
          <strong>{{ draft.name }}</strong>
          <small>{{ draft.detail }}</small>
        </div>
        <router-link :aria-label="'编辑'+draft.name" :to="draft.edit">编辑</router-link>
        <router-link v-if="draft.preview" :aria-label="'预览'+draft.name" :to="draft.preview">选班预览</router-link>
      </li>
    </ul>
    <button v-if="drafts?.length > 3" class="more" :aria-expanded="showAll" @click="showAll=!showAll">
      {{ showAll ? '收起草稿' : '查看全部 '+drafts.length+' 份草稿' }}
    </button>
  </section>
  <section aria-label="教学班" class="summary">
    <header>
      <h2>教学班</h2>
      <router-link :to="management">班级管理</router-link>
    </header>
    <p v-if="classesFailed" role="alert">教学班暂时无法读取。<button @click="readClasses">重新加载</button></p>
    <p v-else-if="!groups" role="status">正在读取教学班…</p>
    <p v-else-if="!groups.length">尚未开设教学班</p>
    <ul v-else>
      <li v-for="group in groups" :key="group.id" class="group">
        <div class="identity">
          <strong>{{ group.className }}</strong>
          <small v-if="!context.courseId">{{ courses.get(group.courseId) }}</small>
        </div>
        <span>{{ group.size }}</span>
        <router-link class="current" :to="classPage(group,'content')" :aria-label="group.className+'教学内容，'+group.version">
          {{ group.version }}
        </router-link>
        <router-link :to="classPage(group,'overview')" :aria-label="group.className+'班级概览'">班级概览</router-link>
      </li>
    </ul>
  </section>
</template>

<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { useTeachingContext } from '@/composables/useTeachingContext'
import { navigationTarget } from '@/layout/navigation'
import { useUserStore } from '@/store/user'
import request from '@/utils/request'
import { getRecords, requireSuccess, scopedTeacherParams } from '@/utils/apiHelpers'
import { positiveId } from '../teacher/courseHandoff'

// The dashboard remounts this read-only summary on each course switch.
const context = useTeachingContext()
const user = useUserStore()
const courses = new Map(context.courses.filter(c => !context.courseId || c.id === context.courseId).map(c => [c.id, c.title]))
const preparation = navigationTarget('/lesson-preparation', user.roleCode, context)
const management = navigationTarget('/teaching-classes', user.roleCode, context)
const drafts = ref(null), groups = ref(null), showAll = ref(false)
const draftsFailed = ref(false), classesFailed = ref(false)
const controller = new AbortController()
const options = { silentError: true, signal: controller.signal }
const owned = row => row?.teacherId == null || Number(row.teacherId) === Number(user.userId)
const classPage = (row,tab) => ({path:'/teaching-classes/'+row.id,query:{courseId:row.courseId,tab}})
onBeforeUnmount(() => controller.abort())

async function rows(path,params) {
  const { data } = requireSuccess(await request.get(path,{ ...options, params }))
  if (![data,data?.records,data?.content,data?.data].some(Array.isArray)) throw Error('无法读取列表')
  return getRecords(data)
}
async function readDrafts() {
  draftsFailed.value = false
  try {
    const projects = await rows('/api/preparations',{ courseId:context.courseId || undefined })
    drafts.value = projects.flatMap(project => {
      const courseId = Number(project?.config?.targetCourseId)
      const projectId = positiveId(project?.id)
      if (!projectId || !owned(project) || !courses.has(courseId) ||
          project.projectStatus !== 'DRAFT' || !project.draftSaved || !project.draftName) return []
      const outline = project.outline?.chapters || []
      const chapters = outline.filter(c => c.lessons?.length)
      const total = chapters.reduce((count,c) => count + c.lessons.length,0)
      const complete = project.courseDraft === true && total > 0 && total === project.lessons?.length &&
        chapters.length === outline.length && !['RUNNING','WAITING','RECOVERING_R19'].includes(project.generationStatus) &&
        project.lessons.every(lesson => lesson.status !== 'FAILED' && (project.config.lessonContentSchemaVersion === 2
          ? lesson.reviewed === true && lesson.r19Revision != null : lesson.contentMd?.trim()))
      const detail = [!context.courseId && courses.get(courseId), total && (chapters.length+' 章 · '+total+' 课时'),
        !project.courseDraft ? '局部草稿' : complete ? '已保存' : '待审核',project.createdAt?.slice(0,10)].filter(Boolean).join(' · ')
      return [{
        id:projectId, name:project.draftName, detail,
        edit:{ path:'/courses/'+courseId, query:{tab:'preparation',projectId} },
        preview:complete ? { path:'/teaching-classes',query:{courseId,projectId} } : null,
      }]
    })
  } catch {
    if (!controller.signal.aborted) draftsFailed.value = true
  }
}
async function readClasses() {
  classesFailed.value = false
  try {
    const source = context.courseId ? context.classes :
      await rows('/teaching-classes',scopedTeacherParams(user,{pageNum:1,pageSize:100}))
    if (controller.signal.aborted) return
    // Bound the number of secondary requests on the home page. All classes are available in management.
    groups.value = source.filter(g => owned(g) && positiveId(g?.id) && courses.has(Number(g.courseId)))
      .slice(0,3).map(g => ({ id:Number(g.id), courseId:Number(g.courseId), className:g.className,
        size:'…', version:g.status === 0 ? '已停用' : '读取中…', active:g.status !== 0 }))
    for (const group of groups.value) {
      if (group.active) readVersion(group)
      readRoster(group)
    }
  } catch {
    if (!controller.signal.aborted) classesFailed.value = true
  }
}
async function readVersion(group) {
  try {
    const path = '/courses/'+group.courseId+'/r19/publications/classes/'+group.id
    const { data } = requireSuccess(await request.get(path,options))
    if (data?.classId !== group.id || data.courseId !== group.courseId || !Object.hasOwn(data,'current')) throw Error()
    group.version = data.current?.title ? '当前 · '+data.current.title : '暂未发布'
  } catch {
    group.version = '版本暂不可用'
  }
}
async function readRoster(group) {
  try {
    const list = await rows('/class-students/class/'+group.id)
    const active = list.filter(s => (s.classId == null || Number(s.classId) === group.id) && Number(s.status ?? 1) === 1)
    group.size = active.length+' 人'
  } catch {
    group.size = '—'
  }
}
readDrafts()
readClasses()
</script>

<style scoped>
.summary {min-width:0;font-size:14px}
header,li {display:flex;align-items:center;gap:14px;border-bottom:1px solid var(--line-subtle)}
header {justify-content:space-between;padding:0 0 10px}
h2 {font-size:17px;margin:0;color:var(--text-strong)}
ul,p {padding:0;margin:0;list-style:none}
p {padding:15px 0}
li {padding:11px 0}
.identity {flex:1;min-width:0;overflow-wrap:anywhere;line-height:1.55}
strong {font-size:var(--reading-body);color:var(--text-strong);font-weight:600}
small {display:block;font-size:var(--reading-meta);margin-top:2px}
p,small,.group {color:var(--text-subtle)}
.group {display:grid;grid-template-columns:1fr minmax(34px,.36fr) 1fr auto}
.group .current {color:var(--text-body);overflow-wrap:anywhere}
a,button {color:var(--accent);text-decoration:none;font:inherit;font-size:var(--reading-meta);border:none;background:none;cursor:pointer;padding:5px 0}
a:hover,button:hover {text-decoration:underline}
.more {margin-top:8px}
@media(max-width:700px) {
  li,.group {gap:10px}
  .group {grid-template-columns:1fr auto auto;row-gap:2px}
  .group .current {grid-column:1/3;grid-row:2}
  .group a:last-child {grid-column:3;grid-row:1/3}
  .summary a,.summary button {display:inline-flex;align-items:center;min-height:44px}
}
</style>
