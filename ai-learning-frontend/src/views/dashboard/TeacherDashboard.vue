<template>
  <div class="role-dashboard teacher-dashboard">
    <header class="faculty-head" aria-label="教学概览" role="region">
      <h1>{{ context.course?.title || 'AI 教学工作台' }}</h1>
      <div class="teaching-scope">
        <TeachingContextPicker course-only @change="clearLinkedScope" />
        <router-link :to="navigationTarget('/teaching-classes',user.roleCode,context)">
          进入教学班 <el-icon><ArrowRight /></el-icon>
        </router-link>
      </div>
    </header>
    <nav class="work-actions" aria-label="教学快捷操作">
      <button v-for="action in actions" :key="action.path" type="button" @click="go(action.path)">
        <el-icon><component :is="action.icon" /></el-icon>{{ action.label }}
      </button>
    </nav>
    <section v-if="context.invalidLink" class="selection">
      <p>无法打开指定的课程，请重新选择课程。</p>
      <el-button @click="resetScope">返回全部课程</el-button>
    </section>
    <div v-else-if="context.ready" class="work-columns">
      <div class="task-column">
        <TeacherWorkItems :course-id="context.courseId">
          <template #overview>
            <section class="scope-overview" aria-label="当前教学范围概览">
              <span>教学班 {{ context.classes.length }}</span>
              <span v-if="context.classes.length && knownScopes">已开放 {{ openCount }}</span>
              <button v-if="context.classes.length" type="button" @click="go('/grade-analysis')">
                核对作业与考试 <el-icon><ArrowRight /></el-icon>
              </button>
              <router-link v-else to="/teaching-classes">查看教学班</router-link>
            </section>
          </template>
        </TeacherWorkItems>
        <TeacherCourseOverview v-if="preview.length" :key="context.courseId || 'all'" />
        <section v-if="preview.length" class="catalog" aria-label="我的教学课程">
          <header>
            <h2 v-if="!context.course">我的教学课程</h2>
            <router-link to="/courses">课程管理 <el-icon><ArrowRight /></el-icon></router-link>
          </header>
          <div v-for="row in context.course?[context.course]:preview" :key="row.id" class="course-line">
            <router-link :to="'/courses/'+row.id">{{ context.course ? '课程详情' : row.title }}</router-link>
            <div>
              <button type="button" @click="openTab(row.id,'materials')">资料</button>
              <button type="button" @click="openTab(row.id,'preparation')">备课</button>
            </div>
          </div>
        </section>
      </div>
      <aside class="assistant-box" aria-label="教学助手">
        <header><h2>课程对话</h2>
          <button v-if="context.courseId && !assistantPanelOpen" type="button" @click="openAgentAssistant()">
            <el-icon><FullScreen /></el-icon>展开
          </button>
        </header>
        <p v-if="assistantPanelOpen" class="assistant-note" role="status">对话已在浮窗中打开，关闭浮窗即可在这里继续。</p>
        <AssistantConversation v-else-if="context.courseId" :key="context.courseId"
          compact page-handoff workbench :course-id="context.courseId" :course-title="context.course.title" />
        <div v-else class="choose-course">
          <template v-if="context.courses.length">
            <h3>选择一门课开始对话</h3>
            <button v-for="row in preview" :key="row.id" type="button" @click="context.selectCourse(row.id)">
              <span>{{ row.title }}</span><el-icon><ArrowRight /></el-icon>
            </button>
          </template>
          <template v-else>
            <h3>创建你的第一门课程</h3>
            <el-button type="primary" @click="go('/courses/create')">新建课程</el-button>
          </template>
        </div>
      </aside>
    </div>
    <el-skeleton v-else-if="context.loading" animated :rows="5" />
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, Collection, DataLine, EditPen, Files, FullScreen, Reading, Tickets } from '@element-plus/icons-vue'
import TeachingContextPicker from '@/components/teaching/TeachingContextPicker.vue'
import AssistantConversation from '@/components/assistant/AssistantConversation.vue'
import TeacherWorkItems from './TeacherWorkItems.vue'
import TeacherCourseOverview from './TeacherCourseOverview.vue'
import { useTeachingContext } from '@/composables/useTeachingContext'
import { navigationTarget } from '@/layout/navigation'
import { useUserStore } from '@/store/user'
import { assistantPanelOpen, openAgentAssistant } from '@/utils/agentAssistant'

const route = useRoute()
const router = useRouter()
const context = useTeachingContext()
const user = useUserStore()
const knownScopes = computed(() => context.classes.every(group => typeof group.courseOpen === 'boolean' && group.status != null))
const openCount = computed(() => context.classes.filter(group => group.courseOpen && group.status === 1).length)
const preview = computed(() => context.courses.slice(0, 3))
const actions = [
  {label:'课程知识库',icon:Files,path:'/course-libraries'},
  {label:'智能备课',icon:Reading,path:'/lesson-preparation'},
  {label:'题库管理',icon:Collection,path:'/questions'},
  {label:'作业卷管理',icon:EditPen,path:'/homework-papers'},
  {label:'考试卷管理',icon:Tickets,path:'/papers'},
  {label:'查看已有报告',icon:DataLine,path:'/grade-analysis'},
]
function go(path) {
  router.push(navigationTarget(path, user.roleCode, context))
}
function openTab(id,tab) {
  router.push({path:'/courses/'+id,query:{tab}})
}
function clearLinkedScope({ courseId }) {
  if (route.query.courseId == null) return
  router.replace({ query: { ...route.query, courseId: courseId || undefined } })
}
function resetScope(){
  context.selectCourse(null)
  clearLinkedScope({})
}
</script>

<style scoped>
.teacher-dashboard {
  display:grid;grid-template-columns:minmax(0,1fr);gap:18px;width:100%;max-width:1460px;
  box-sizing:border-box;margin:auto;background:var(--surface-base);color:var(--text-body);
  padding:clamp(16px,1.6vw,24px);font-size:var(--reading-body);
}
.faculty-head,.assistant-box>header,.catalog header,.course-line,.selection {
  display:flex;align-items:center;justify-content:space-between;gap:14px;min-width:0;
}
h1,h2,h3 {margin:0;color:var(--text-strong);overflow-wrap:anywhere}
h1 {font-size:var(--reading-title);font-weight:650;line-height:1.4}
h2,h3 {font-size:17px}
.teaching-scope {display:grid;grid-template-columns:minmax(0,1fr) auto;gap:12px;width:min(50%,378px);align-items:start}
.teaching-scope :deep(.el-select__wrapper) {min-height:37px;border-radius:6px}
a,button {font:inherit;font-size:14px;text-decoration:none}
button {border:none;background:none;cursor:pointer}
button,a,.work-actions .el-icon {color:var(--accent)}
a:hover,button:hover {text-decoration:underline}
.teaching-scope a,.work-actions button,.assistant-box header button,.scope-overview button {
  display:inline-flex;justify-content:center;align-items:center;gap:7px;
}
.teaching-scope a {min-height:37px;padding:0 14px;color:white;background:var(--accent);font-weight:500;border-radius:6px}
.teaching-scope a:hover {text-decoration:none;filter:brightness(.94)}
.work-actions {display:grid;grid-template-columns:repeat(6,minmax(0,1fr));padding:6px 0;border-block:1px solid var(--line-subtle)}
.work-actions button {padding:10px 2px;font-weight:500;color:var(--text-strong)}
.work-actions button+button {border-left:1px solid var(--line-subtle)}
.work-actions button:hover {background:var(--surface-hover);color:var(--accent);text-decoration:none}
.work-actions .el-icon {font-size:17px}
.work-columns {display:grid;grid-template-columns:minmax(0,1fr) minmax(308px,34%);align-items:start;gap:clamp(22px,2vw,34px)}
.task-column {display:grid;grid-template-columns:minmax(0,1fr);gap:25px;min-width:0}
.scope-overview {display:flex;align-items:center;gap:6px 14px;flex-wrap:wrap;font-size:var(--reading-meta);color:var(--text-subtle)}
.scope-overview button,.scope-overview a {font-size:var(--reading-meta);padding:0}
.catalog,.course-line div,.catalog a {display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.catalog {gap:8px 20px}
.catalog header,.course-line {flex-wrap:wrap;gap:12px}
.catalog header:has(h2) {width:100%;padding-bottom:8px;border-bottom:1px solid var(--line-subtle)}
.course-line a {overflow-wrap:anywhere;color:var(--text-body)}
.course-line button {padding:5px 0}
.catalog a,.catalog button {font-size:13px}
.assistant-box {
  display:flex;flex-direction:column;min-width:0;overflow:hidden;height:clamp(482px,62vh,680px);
  padding-left:clamp(18px,2vw,28px);border-left:1px solid var(--line-subtle);
}
.assistant-box>header {min-height:40px}
.assistant-box header button {font-size:var(--reading-meta);padding:6px 0}
.assistant-box :deep(.assistant-conversation) {flex:1;min-width:0}
.assistant-box :deep(.conversation-toolbar),.assistant-box :deep(.conversation-input) {padding-inline:0}
.assistant-box :deep(.conversation-messages) {padding:14px 0;background:var(--surface-base)}
.assistant-box :deep(.chat-placeholder) {align-items:stretch;justify-content:flex-start;text-align:left;padding:12px 0;min-height:0}
.assistant-box :deep(.chat-placeholder h2),.assistant-box :deep(.placeholder-icon) {display:none}
.assistant-box :deep(.chat-placeholder p) {font-size:16px;font-weight:600;line-height:1.65;color:var(--text-strong)}
.assistant-box :deep(.course-prompts) {display:grid;grid-template-columns:minmax(0,1fr);justify-content:stretch;gap:0}
.assistant-box :deep(.course-prompts button) {border-radius:0;text-align:left;font-size:14px;line-height:1.55;padding:11px 4px;border:none;border-bottom:1px solid var(--line-subtle)}
.assistant-note,.choose-course {margin:28px 0}
.choose-course p,.assistant-note {font-size:14px;line-height:1.75;color:var(--text-subtle)}
.choose-course button:not(.el-button) {display:flex;justify-content:space-between;align-items:center;gap:10px;padding:13px 0;border-bottom:1px solid var(--line-subtle);width:100%;text-align:left;overflow-wrap:anywhere}
@media(max-width:1130px){
  .work-actions {grid-template-columns:repeat(3,minmax(0,1fr))}
  .work-actions button:nth-child(4) {border-left:none}
  .teaching-scope {width:55%}
}
@media(max-width:960px){
  .work-columns {grid-template-columns:minmax(0,1fr)}
  .assistant-box {padding:16px 0 0;border:none;border-top:1px solid var(--line-subtle)}
  .assistant-box:has(.choose-course) {height:auto}
}
@media(max-width:700px){
  .teacher-dashboard {gap:14px;padding:12px}
  .teaching-scope a,.teaching-scope :deep(.el-select__wrapper),.work-actions button,.assistant-box header button,.catalog button {min-height:44px}
  .faculty-head {align-items:flex-start;flex-direction:column;gap:12px}
  .teaching-scope {width:100%;gap:8px}
  .teaching-scope a {font-size:var(--reading-meta);padding:0 9px;gap:4px}
  .work-actions {grid-template-columns:repeat(2,minmax(0,1fr))}
  .work-actions button,.work-actions button+button {font-size:var(--reading-meta);gap:6px;border:none;justify-content:flex-start;padding-left:5px}
  .task-column {gap:20px}
  .course-line {gap:8px}
}
</style>
