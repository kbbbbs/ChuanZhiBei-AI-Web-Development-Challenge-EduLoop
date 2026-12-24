<template>
  <el-dialog v-model="visible" title="根据知识库出题" width="min(880px, calc(100% - 24px))"
    class="question-source-dialog" top="5vh" destroy-on-close :before-close="close" :close-on-click-modal="false">
    <div class="intro">
      <strong>{{ library.name }}</strong>
      <span>仅保存到题库，不会创建考试或通知学生。</span>
      <router-link v-if="fromBank" :to="destination()">返回题库</router-link>
    </div>
    <el-steps :active="step-1" finish-status="success" align-center class="progress">
      <el-step title="配置参数" /><el-step title="生成中" /><el-step title="预览编辑" /><el-step title="保存结果" />
    </el-steps>
    <p v-if="problem" class="error" role="alert">{{ problem }}</p>
    <div v-if="reading" role="status">正在读取出题任务…</div>
    <div v-else-if="failedTask">
      <el-button @click="openTask(failedTask)">重新读取</el-button>
      <el-button @click="open()">返回出题配置</el-button>
    </div>
    <div v-else-if="step===1">
      <section v-if="recent.length || listError" class="recent" data-testid="gen-task-list">
        <strong>最近的出题任务</strong>
        <p v-if="listError" role="alert">暂时无法获取任务列表。<el-button link type="primary" @click="loadList">重试</el-button></p>
        <div v-for="row in recent" :key="row.id">
          <span>{{ row.createdAt?.replace('T',' ').slice(0,16) }} · {{ label(row) }}</span>
          <el-button size="small" link type="primary" @click="openTask(row.id)">{{ row.status==='RUNNING'?'查看进度':'打开' }}</el-button>
        </div>
      </section>
      <el-form label-position="top">
        <div class="pair">
          <el-form-item label="题目数量">
            <el-input-number v-model="form.count" :min="1" :max="20" :step="1" step-strictly />
          </el-form-item>
          <el-form-item label="难度">
            <el-select v-model="form.difficulty"><el-option v-for="(name,key) in levels" :key="key" :label="name" :value="key" /></el-select>
          </el-form-item>
        </div>
        <el-form-item label="题型">
          <el-checkbox-group v-model="form.types"><el-checkbox v-for="(name,key) in types" :key="key" :value="key">{{ name }}</el-checkbox></el-checkbox-group>
        </el-form-item>
        <el-form-item label="补充要求">
          <el-input v-model="form.instruction" type="textarea" :rows="2" placeholder="例如，比较两种学习率下的损失变化，重点考查如何判断收敛。" />
        </el-form-item>
      </el-form>
    </div>
    <section v-else-if="step===2" class="working" role="status">
      <el-icon class="is-loading" :size="36"><Loading /></el-icon>
      <p>正在基于知识库生成题目{{ task?'（已生成 '+task.generated+'/'+task.requested+'）':'' }}</p>
      <p>可以关闭窗口，生成会在后台继续。之后可从工作台或最近的出题任务中打开。</p>
    </section>
    <template v-else-if="step===3">
      <div v-if="task.status==='INCOMPLETE'" class="remainder">
        <span>已生成 {{ task.generated }}/{{ task.requested }} 道题：{{ task.errorMessage || '生成未完成' }}</span>
        <el-button v-if="task.generated<task.requested" type="primary" plain :disabled="busy" data-testid="resume-gen-task" @click="resume">继续生成剩余 {{ task.requested-task.generated }} 题</el-button>
      </div>
      <div class="review-status" role="status">
        <span>待核对 {{ unsaved.length }} 题 · 已入库 {{ task.saved }} 题</span>
        <span v-if="draftSave.label.value" data-testid="gen-draft-status">{{ draftSave.label.value }}</span>
      </div>
      <div v-if="outcome || failedCount" role="status" class="summary">
        <span>{{ outcome || '有 '+failedCount+' 道题需要修改后重新入库。' }}</span>
        <el-button v-if="failedCount" type="primary" link @click="locateFailure">定位失败题目</el-button>
      </div>
      <article v-for="(item,i) in questions" :key="item.draftId" class="review" :class="{failed:item.saveError}">
        <header><span>{{ i+1 }} · {{ types[item.type] || item.type }} · {{ levels[item.difficulty] || item.difficulty }}</span>
          <strong v-if="item.saved">已入库</strong>
        </header>
        <QuestionEvidence :question="item" review />
        <p v-if="item.saveError" ref="failures" class="error" role="alert" tabindex="-1">{{ item.saveError }}</p>
        <div class="commands">
          <router-link v-if="item.saved && item.savedId" :to="destination(item)">查看题目 {{ item.savedId }} →</router-link>
          <template v-else-if="!item.saved">
            <el-button text :disabled="busy" @click="remove(i)">删除</el-button>
            <el-button :disabled="busy" @click="edit(i)">编辑</el-button>
            <el-button type="primary" plain :disabled="busy" @click="save([item])">{{ item.saveError?'重试入库':'确认入库' }}</el-button>
          </template>
        </div>
      </article>
      <el-empty v-if="!questions.length" description="暂无题目，请继续生成或放弃任务" />
    </template>
    <section v-else-if="step===4" class="working" role="status">
      <el-icon :size="40" color="var(--positive)"><CircleCheckFilled /></el-icon>
      <h3>保存完成</h3><p>{{ outcome }}</p>
      <router-link v-for="item in savedLinks" :key="item.draftId" :to="destination(item)">查看题目 {{ item.savedId }} →</router-link>
    </section>
    <template #footer>
      <div class="commands">
        <el-button v-if="step===3 && task && task.status!=='SAVED'" :disabled="busy" text @click="discard">放弃本次题目</el-button>
        <el-button :disabled="busy" @click="close">{{ step===1?'取消':'关闭' }}</el-button>
        <el-button v-if="step===1 && !reading && !failedTask" type="primary" :disabled="!form.count || !form.types.length" :loading="busy" @click="start">开始生成</el-button>
        <el-button v-if="step===3 && unsaved.length>1" type="primary" :loading="busy" @click="save(unsaved)">保存 {{ unsaved.length }} 道题到题库</el-button>
      </div>
    </template>
  </el-dialog>
  <QuestionDraftEditor v-if="editing" :item="editing" @cancel="editing=null" @confirm="applyEdit" />
</template>

<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { CircleCheckFilled, Loading } from '@element-plus/icons-vue'
import {
  startQuestionGenerationTask, listQuestionGenerationTasks, getQuestionGenerationTask,
  updateQuestionGenerationDrafts, resumeQuestionGenerationTask, saveQuestionGenerationTask,
  discardQuestionGenerationTask
} from '@/api/exam'
import { useAutosave } from '@/composables/useAutosave'
import { requireSuccess } from '@/utils/apiHelpers'
import { types } from '@/components/assessment/wizard'
import QuestionEvidence from './QuestionEvidence.vue'
import QuestionDraftEditor from './QuestionDraftEditor.vue'

const props=defineProps({library:{type:Object,required:true},courseId:{type:Number,required:true}})
const route=useRoute(), router=useRouter()
const levels={EASY:'简单',MEDIUM:'中等',HARD:'困难'}
const initial=()=>({count:5,difficulty:'MEDIUM',types:['SINGLE_CHOICE','TRUE_FALSE','SHORT_ANSWER'],instruction:''})
const form=reactive(initial())
const visible=ref(false), step=ref(1), busy=ref(false), editing=ref(null)
const task=ref(null), recent=ref([]), reading=ref(false), failedTask=ref(null)
const outcome=ref(''), problem=ref(''), listError=ref(false)
const questions=computed(()=>task.value?.questions || [])
const unsaved=computed(()=>questions.value.filter(item=>!item.saved))
const failures=ref([])
const failedCount=computed(()=>unsaved.value.filter(item=>item.saveError).length)
function locateFailure() {
  const target=failures.value[0]
  target?.focus({preventScroll:true})
  target?.scrollIntoView({block:'center'})
}
const savedLinks=computed(()=>questions.value.filter(item=>item.saved && item.savedId))
const fromBank=computed(()=>route.query.from==='questions')
const destination=item=>({
  name:'QuestionList',
  query:{courseId:props.courseId,questionId:item?.savedId},
  state:fromBank.value ? {questionBank:history.state?.questionBank} : undefined
})
let epoch=0, timer
const belongs=row=>row && String(row.courseId)===String(props.courseId) &&
  String(row.knowledgeBaseId)===String(props.library.id) && row.status!=='DISCARDED'
const matches=(row,id)=>belongs(row) && row.id===id
const editableFields=rows=>rows.map(({generationReference,...fields})=>fields)
const draftSave=useAutosave({
  key:()=>task.value?'eduloop:question-task:'+task.value.id:'',
  snapshot:()=>editableFields(unsaved.value),
  save:async()=>{
    const id=task.value.id
    const {data}=requireSuccess(await updateQuestionGenerationDrafts(id,editableFields(questions.value),{silentError:true}))
    if (!matches(data,id) || task.value?.id!==id) return false
    // Another local edit can arrive during this write. Keep the newer text.
    task.value.generated=data.generated
    task.value.status=data.status
    task.value.saved=data.saved
    return true
  }
})

function label(row) {
  const state={RUNNING:'生成中',READY:'已生成',INCOMPLETE:'未完成',SAVED:'已全部入库'}
  return (state[row.status] || '出题任务')+' '+row.generated+'/'+row.requested+' 题，已入库 '+row.saved+' 题'
}
function reset() {
  epoch++
  clearTimeout(timer)
  draftSave.reset()
  editing.value=task.value=failedTask.value=null
  problem.value=outcome.value=''
  recent.value=[]
  step.value=1
  reading.value=listError.value=false
}
function replaceTarget(id) {
  if (route.name!=='CourseDetail' || route.query.tab!=='materials') return
  const query={...route.query}
  delete query.generateQuestions
  if (id) query.taskId=id
  else delete query.taskId
  router.replace({path:route.path,query})
}
function open() {
  if (busy.value) return
  reset()
  visible.value=true
  if (route.query.taskId!=null) replaceTarget()
  Object.assign(form,initial())
  loadList()
}
defineExpose({open})
async function loadList() {
  const run=epoch
  listError.value=false
  try {
    const {data}=requireSuccess(await listQuestionGenerationTasks(props.library.id,props.courseId))
    if (run===epoch) recent.value=data.filter(belongs)
  } catch {
    if (run===epoch) listError.value=true
  }
}
function show(row,id) {
  if (!matches(row,id)) throw new Error('任务归属不匹配')
  task.value=row
  if (id!==route.query.taskId) replaceTarget(id)
  if (row.status==='RUNNING') {
    step.value=2
    const run=epoch
    timer=setTimeout(()=>readTask(id,run),1500)
  } else step.value=3
}
async function readTask(id,run) {
  try {
    if (typeof id!=='string' || !/^[a-zA-Z0-9_-]{1,80}$/.test(id)) throw new Error('无效标识')
    const {data}=requireSuccess(await getQuestionGenerationTask(id,{silentError:true}))
    if (run===epoch) show(data,id)
  } catch {
    if (run===epoch) {
      failedTask.value=id || '无效标识'
      problem.value='出题任务不可用，请核对课程和知识库，或稍后重试。'
    }
  } finally {
    if (run===epoch) reading.value=false
  }
}
function openTask(id) {
  if (busy.value) return
  reset()
  visible.value=reading.value=true
  readTask(id,epoch)
}
async function flush() {
  if (await draftSave.flush()) return true
  problem.value='题目修改尚未保存，请检查网络后再试。'
  return false
}
async function close() {
  if (busy.value || !await flush()) return
  visible.value=false
  reset()
  if (route.query.taskId!=null || route.query.generateQuestions!=null) replaceTarget()
}
const beforeNavigate=()=>!visible.value || (!busy.value && flush())
onBeforeRouteLeave(beforeNavigate)
onBeforeRouteUpdate(beforeNavigate)
onBeforeUnmount(()=>{epoch++;clearTimeout(timer)})
watch([()=>route.query.taskId,()=>route.query.generateQuestions],([id,generate])=>{
  if (route.name!=='CourseDetail' || route.query.tab!=='materials') return
  if (id && visible.value && task.value?.id===id) return
  if (id!==undefined) openTask(id)
  else if (generate==='1') open()
  else if (visible.value && task.value) {visible.value=false;reset()}
},{immediate:true})

async function write(request,fallback,accepted,reconcile) {
  if (busy.value) return
  busy.value=true
  const run=epoch, id=task.value?.id
  problem.value=outcome.value=''
  try {
    if (!await flush()) return
    const {data}=requireSuccess(await request())
    if (run!==epoch) return
    show(data,id || data.id)
    accepted?.(data)
  } catch {
    if (run!==epoch) return
    problem.value=fallback
    if (reconcile) await reconcile(id,run)
  } finally {
    busy.value=false
  }
}
function start() {
  write(()=>startQuestionGenerationTask({...form,knowledgeBaseId:props.library.id,courseId:props.courseId}),
    '未能开始生成，请检查资料是否可用后重试。')
}
function resume() {
  write(()=>resumeQuestionGenerationTask(task.value.id),'补生成失败，请稍后重试。')
}
async function reconcileSave(id,run) {
  // A lost response can follow a committed or partially committed save. Never
  // offer another write against the stale list while the outcome is unknown.
  task.value=null
  step.value=1
  reading.value=true
  await readTask(id,run)
  if (run!==epoch) return
  if (failedTask.value) {
    problem.value='暂时无法核对入库结果。恢复连接后请重新读取任务，再处理剩余题目。'
    return
  }
  problem.value=''
  outcome.value='已重新核对任务，已入库 '+task.value.saved+' 条。'
  if (task.value.status==='SAVED') step.value=4
}
function save(rows) {
  const ids=rows.filter(item=>!item.saved).map(item=>item.draftId)
  if (!ids.length || ids.some(id=>!id)) {problem.value='草稿标识缺失，请重新读取任务。'; return}
  write(()=>saveQuestionGenerationTask(task.value.id,ids),'未收到入库回执，正在核对结果。',data=>{
    outcome.value='本次保存 '+data.savedNow+' 条，未保存 '+data.failedNow+' 条。本任务已入库 '+data.saved+' 条。'
    if (data.status==='SAVED') step.value=4
  },reconcileSave)
}
function edit(index) {
  editing.value=questions.value[index]
}
function applyEdit(item) {
  const index=questions.value.findIndex(row=>row.draftId===item.draftId && !row.saved)
  if (index>=0) {
    questions.value[index]=item
    outcome.value=''
    draftSave.touch()
  }
  editing.value=null
}
function remove(index) {
  if (questions.value.length===1 && task.value.status!=='INCOMPLETE') return discard()
  questions.value.splice(index,1)
  outcome.value=''
  draftSave.touch()
}
async function discard() {
  try {
    await ElMessageBox.confirm('放弃此任务中未入库的草稿？已入库的题目仍可在题库里查看。','放弃本次题目',{type:'warning'})
  } catch {return}
  busy.value=true
  try {
    if (!await flush()) return
    requireSuccess(await discardQuestionGenerationTask(task.value.id))
    draftSave.finish()
  } catch {
    problem.value='未能放弃草稿，请稍后重试。'
    return
  } finally {
    busy.value=false
  }
  await close()
}
</script>

<style scoped>
.intro,.pair,.commands,.remainder,.review-status,.recent>div,header {
  display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; gap:10px;
}
.intro,.recent,.review-status,.remainder,header,.summary { font-size:13px; line-height:1.6; color:var(--text-subtle); }
.intro strong,header span { color:var(--text-strong); }
.progress { margin:18px 0; }
.progress :deep(.el-step__title) { font-size:13px; }
.pair>* { flex:1; min-width:min(200px,100%); }
.working { text-align:center; padding:30px 6px; }
.working a { display:block; margin:10px auto; }
.commands { justify-content:flex-end; gap:8px; }
.commands :deep(.el-button) { margin:0; }
.recent,.summary,.remainder { background:var(--surface-sunken); border-radius:10px; padding:12px; margin-bottom:14px; }
.summary { display:flex; flex-wrap:wrap; gap:8px; justify-content:space-between; }
.recent { max-height:155px; overflow:auto; }
.recent>div { padding-top:8px; }
.review { border:1px solid var(--line-subtle); border-radius:12px; padding:16px; margin-top:12px; }
.review.failed { border-color:var(--critical-line); }
.error[role=alert] { padding:8px; border-radius:8px; background:var(--critical-surface); }
.review header { margin-bottom:8px; }
.review .commands { margin-top:10px; }
a { color:var(--accent); font-weight:600; }
.error { color:var(--critical); overflow-wrap:anywhere; }
header strong { color:var(--positive); }
:global(.question-source-dialog.el-dialog) { display:flex; flex-direction:column; max-height:90dvh; margin-bottom:5vh; }
:global(.question-source-dialog > .el-dialog__body) { overflow-y:auto; overscroll-behavior:contain; }
@media(max-width:540px) {
  .progress :deep(.el-step__title) { font-size:12px; }
  .review { padding:12px; }
}
</style>
