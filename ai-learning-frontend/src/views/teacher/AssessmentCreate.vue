<template>
  <section class="wizard" aria-labelledby="wizard-heading">
    <header class="wizard-head">
      <div>
        <router-link :to="origin ? classLink(kind,origin) : listPath(kind)">← {{ origin ? '返回本班'+label : label+'管理' }}</router-link>
        <h1 id="wizard-heading">{{ receipt ? label+'已发布' : '创建'+label }}</h1>
      </div>
      <div v-if="ready&&!receipt" class="save-area">
        <el-button :disabled="locked" @click="saveAndExit">保存并退出</el-button>
      </div>
    </header>
    <section v-if="receipt" class="sheet receipt">
      <el-icon><CircleCheckFilled /></el-icon>
      <h2>{{ data.name || receipt.payload?.name }}</h2>
      <p>场次编号 {{ receipt.sessionId }} · 题卷编号 {{ receipt.paperId }}</p>
      <p v-if="receipt.noticePublished">考试通知已发布</p>
      <p v-else-if="kind==='EXAM' && data.publishNotice && receipt.noticePublished==null">请在通知管理核对通知结果。</p>
      <el-button type="primary" @click="viewList">查看{{ label }}安排</el-button>
    </section>
    <section v-else-if="loadError" class="sheet" role="alert">
      <p>{{ loadError }}</p><el-button @click="start">重新读取</el-button>
    </section>
    <p v-else-if="!ready" role="status">正在读取课程与草稿…</p>
    <template v-else>
      <ol v-if="!originalDraft" class="steps" aria-label="创建步骤">
        <li v-for="(title,i) in (paperFirst ? classSteps : steps)" :key="title" :class="{reached:step>=i+1}" :aria-current="step===i+1?'step':undefined">
          <span>{{ step>i+1?'✓':i+1 }}</span>{{ title }}
        </li>
      </ol>
      <div v-if="error" class="issue" role="alert">
        <strong>{{ error }}</strong>
        <el-button v-if="!conflict" link type="primary" :disabled="saving" @click="retry">重试保存</el-button>
        <template v-else-if="conflict.status==='EDITING'">
          <p>线上第 {{ conflict.revision }} 版 · {{ conflict.payload.name || '未命名' }} · 第 {{ conflict.step }} 步，您的输入仍保留在当前窗口。</p>
          <details><summary>比对两份内容</summary>
            <div class="two-col"><div v-for="(v,i) in [data,conflict.payload]" :key="i">
              <strong>{{ i?'线上版本':'当前窗口' }}</strong>
              <p v-for="(line,n) in compare(v)" :key="n">{{ line }}</p>
            </div></div>
          </details>
          <el-button @click="reloadRemote">使用线上版本</el-button>
          <el-button @click="overwrite">以本窗口内容替换</el-button>
        </template>
        <el-button v-else-if="conflict.status==='UNKNOWN'" @click="syncConflict">读取最新版本</el-button>
        <p v-else>草稿已关闭，不能继续写入。</p>
      </div>
      <section v-if="originalDraft" class="sheet original-draft">
        <h2>{{ data.name || '未命名'+label }} · 原草稿已保留</h2>
        <p v-if="data.questions.length" class="hint">这份草稿含 {{ data.questions.length }} 道自组题目。请从 AI 教学工作台的「教学待办」继续编辑原草稿。要选用已启用的{{ label }}卷，请返回本班新建{{ label }}。</p>
        <template v-else>
          <p class="hint">原草稿还没有题目。可以保留原名称、说明与时间设置，改为选用本课程已启用的{{ label }}卷。</p>
          <el-button type="primary" :disabled="locked || !!conflict" @click="useClassPaper">改用已启用卷</el-button>
        </template>
      </section>
      <div v-else class="layout">
        <section class="sheet">
          <fieldset :disabled="locked">
            <template v-if="origin && step===1">
              <label>所属课程<input aria-label="所属课程" readonly :value="courseName"></label>
            </template>
            <template v-if="contentStep===1">
              <h2>{{ label }}信息</h2>
              <label v-if="!origin">所属课程
                <select aria-label="所属课程" :value="data.courseId||''" @change="changeCourse">
                  <option value="" disabled>选择一门课程</option>
                  <option v-for="c in courses" :key="c.id" :value="c.id">{{ c.title }}</option>
                </select>
              </label>
              <p v-if="!courses.length" class="hint">没有可选课程，请先到课程管理完成课程建设。</p>
              <label>{{ label }}名称<input v-model="data.name" aria-label="名称" maxlength="100" placeholder="例如，第四章 · 学习率与收敛"></label>
              <label>给学生的说明（选填）<textarea v-model="data.description" rows="3" maxlength="255" placeholder="说明作答要求、重点和提交方式"></textarea></label>
              <h3 v-if="!origin">组卷方式</h3>
              <div v-if="!origin" class="two-col">
                <button v-for="m in modes" :key="m.id" class="choice" type="button"
                  :aria-pressed="data.mode===m.id" @click="changeMode(m.id)">
                  <el-icon><component :is="m.icon"/></el-icon>
                  <span><strong>{{ m.title }}</strong><small>{{ m.detail }}</small></span>
                </button>
              </div>
            </template>
            <QuestionComposer v-else-if="contentStep===2" ref="composer" :data="data" :kind="kind" :class-only="paperFirst"/>
            <template v-else-if="step===3">
              <h2>安排{{ label }}</h2>
              <p v-if="!data.classId" class="hint">未选班可保存草稿，选班后才能发布。</p>
              <label>教学班
                <select aria-label="教学班" v-model="data.classId" :disabled="!!origin && data.classId!=null">
                  <option :value="null" disabled>选择教学班</option>
                  <option v-for="c in groups" :key="c.id" :value="c.id">{{ c.className }}</option>
                </select>
              </label>
              <p class="hint" v-if="!groups.length">课程下暂无可用教学班，请先保存，再到教学班管理核对。</p>
              <div class="two-col">
                <label>开始时间<input aria-label="开始时间" type="datetime-local" v-model="data.startTime"></label>
                <label v-if="homework">截止时间<input aria-label="截止时间" type="datetime-local" v-model="data.endTime"></label>
                <label v-else>时长（分钟）<input type="number" min="1" v-model.number="data.durationMinutes"></label>
              </div>
              <p v-if="finish" class="hint">学生最晚可作答至 {{ showTime(finish) }}</p>
              <template v-if="!homework">
                <h3>考试规则</h3>
                <label>允许切屏次数<input type="number" min="0" v-model.number="data.maxScreenSwitches"></label>
                <label class="tick"><input type="checkbox" v-model="data.disableClipboard">禁用复制粘贴</label>
                <label class="tick"><input type="checkbox" v-model="data.publishNotice">同时发布考试通知</label>
              </template>
            </template>
            <template v-else>
              <h2>{{ data.name }}</h2>
              <p v-if="data.description" class="description">{{ data.description }}</p>
              <dl class="publish-target">
                <dt>发布到</dt><dd>{{ courseName }} · <strong>{{ preview?.className || groupName }}</strong></dd>
                <dt>{{ label }}卷</dt><dd>{{ preview?.paperName || (data.mode==='NEW'?data.name:'待核对') }} {{ data.mode==='REUSE'?'#'+data.paperId:'（新组卷）' }}</dd>
                <dt>作答时间</dt><dd>{{ showTime(preview?.startTime || data.startTime) }} 至 {{ showTime(preview?.endTime || finish) }}</dd>
              </dl>
              <p class="hint">确认后学生可查看安排，开始后方可作答。{{ homework?'到达截止时间后停止作答。':data.publishNotice?'同时发送考试通知。':'不另发考试通知。' }}</p>
              <p v-if="!homework" class="hint">时长 {{ data.durationMinutes }} 分钟 · 允许切屏 {{ data.maxScreenSwitches }} 次 · {{ data.disableClipboard?'禁用':'允许' }}复制粘贴</p>
              <p v-if="checking" role="status">正在核对题目、分值和班级权限…</p>
              <template v-if="preview">
                <div class="section-bar"><h3>题目预览</h3><span>{{ preview.questions.length }} 题 · {{ preview.totalScore }} 分</span></div>
                <ol class="review">
                  <li v-for="(q,i) in preview.questions" :key="i">
                    <strong>{{ q.content }}</strong><span>{{ types[q.type]||q.type }} · {{ q.score }} 分</span>
                  </li>
                </ol>
                <p v-for="item in preview.blockers" :key="item" class="issue" role="alert">{{ item }}</p>
                <div class="warnings" v-if="preview.warnings.length && !preview.blockers.length">
                  <strong>核对后逐项勾选，即可发布</strong>
                  <label v-for="msg in preview.warnings" :key="msg" class="tick"><input type="checkbox" :value="msg" v-model="confirmed"><span>{{ msg }}</span></label>
                </div>
              </template>
            </template>
          </fieldset>
          <p v-if="issue" class="issue" role="alert">{{ issue }}</p>
          <footer class="actions">
            <el-button v-if="step>1" :disabled="locked || !!pendingPublish" @click="go(step-1)">上一步</el-button>
            <el-button v-else text :disabled="locked || !!conflict" @click="discard">放弃草稿</el-button>
            <span role="status" :class="{warn:dirty&&error}">{{ saveText }}</span>
            <el-button v-if="step<4" type="primary" :disabled="locked || !!conflict" @click="advance">{{ step===3?'预览发布':'下一步' }}</el-button>
            <el-button v-else-if="pendingPublish" type="primary" :loading="publishing" @click="send">核对发布结果</el-button>
            <el-button v-else-if="!preview" type="primary" :disabled="!!conflict" :loading="checking" @click="review">重新预览</el-button>
            <el-button v-else type="primary" :disabled="!canSend" :loading="publishing" @click="send">确认发布</el-button>
          </footer>
        </section>
        <aside v-if="step!==4" class="sheet summary">
          <h2>{{ label }}概览</h2>
          <div class="summary-topic">{{ data.name || '尚未命名' }}</div>
          <dl>
            <dt>课程</dt><dd>{{ courseName || '待选择' }}</dd>
            <dt>{{ paperFirst?'题卷':'组卷' }}</dt><dd>{{ paperFirst ? (data.paperId ? label+'卷 #'+data.paperId : '待选择') : data.mode==='REUSE'?'复用已有卷':'新组一份卷' }}</dd>
            <dt>题量与分值</dt><dd>{{ totals }}</dd>
            <dt>教学班</dt><dd>{{ groupName || '待选择' }}</dd>
            <dt>开始时间</dt><dd>{{ showTime(data.startTime) }}</dd>
          </dl>
        </aside>
      </div>
    </template>
  </section>
</template>

<script setup>
import { computed, onMounted, ref, watch, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { CircleCheckFilled, DocumentCopy, EditPen } from '@element-plus/icons-vue'
import { useTeachingContext } from '@/composables/useTeachingContext'
import { useUserStore } from '@/store/user'
import { drafts, statusOf } from '@/api/assessmentDrafts'
import { classLink, classOrigin, classSteps, checkStep, steps, types, names, newId, listPath, showTime, finishAt } from '@/components/assessment/wizard'
import { useWizardDraft } from '@/components/assessment/useWizardDraft'
import QuestionComposer from '@/components/assessment/QuestionComposer.vue'

const user=useUserStore(), route=useRoute(), router=useRouter(), ctx=useTeachingContext()
const kind=route.params.kind.toUpperCase(), homework=kind==='HOMEWORK', label=names[kind]
const origin=classOrigin(route.query)
const modes=[{id:'NEW',title:'新组一份卷',detail:'题库选题，也可自编',icon:EditPen},
  {id:'REUSE',title:'复用已有卷',detail:'沿用启用题卷和分值',icon:DocumentCopy}]
const { data,step,id,revision,ready,saving,error,conflict,receipt,saveText,dirty,pendingPublish,publishing,
  init,retry,exit,discard,syncConflict,useRemote,keepLocal,published }=useWizardDraft(kind,origin)
// Never turn a composition draft into an empty paper when resuming from a class.
const originalDraft=computed(()=>!!origin && data.mode!=='REUSE')
const paperFirst=computed(()=>!!origin && data.mode==='REUSE')
const contentStep=computed(()=>paperFirst.value && step.value<=2 ? 3-step.value : step.value)
const composer=ref(null)
const loadError=ref(''), issue=ref(''), preview=ref(null), checking=ref(false), changing=ref(false), confirmed=ref([])
const courses=computed(()=>ctx.courses), groups=computed(()=>ctx.classes.filter(c=>c.courseId===data.courseId && (!origin||c.id===origin.classId)))
const courseName=computed(()=>courses.value.find(c=>c.id===data.courseId)?.title)
const groupName=computed(()=>groups.value.find(c=>c.id===data.classId)?.className)
const finish=computed(()=>finishAt(data,kind))
const totals=computed(()=>{
  if(preview.value)return preview.value.questions.length+' 题 · '+preview.value.totalScore+' 分'
  if(data.mode==='REUSE')return data.paperId?'待预览核对':'待选择'
  const score=data.questions.reduce((s,q)=>s+Number(q.score||0),0)
  return data.questions.length+' 题 · '+Number(score.toFixed(2))+' 分'
})
const locked=computed(()=>changing.value||checking.value||publishing.value)
const canSend=computed(()=>!!preview.value?.previewId && !!data.classId && !!groupName.value &&
  !preview.value.blockers.length &&
  preview.value.warnings.every(w=>confirmed.value.includes(w)) && !dirty.value&&!conflict.value&&!locked.value)
async function start(){
  loadError.value=''
  try {
    await ctx.sync(user,{courseId:route.query.courseId,classId:route.query.classId})
    if(ctx.error)throw Error(ctx.error)
    if ((route.query.fromClass != null && !origin) || ((!route.params.draftId || origin) && ctx.invalidLink) ||
        (origin && (ctx.classId!==origin.classId || ctx.courseId!==origin.courseId))) {
      throw Error('课程或教学班不可用，请从教学班重新进入')
    }
    const defaults = { courseId:ctx.courseId, classId:route.query.classId != null ? ctx.classId : null }
    if (origin) defaults.mode='REUSE'
    if (!route.params.draftId && route.query.paperId != null) {
      const paperId = Number(route.query.paperId)
      if (!ctx.courseId || !Number.isSafeInteger(paperId) || String(paperId) !== route.query.paperId || paperId <= 0)
        throw Error('试卷版本不可用，请从卷库重新进入')
      Object.assign(defaults, {mode:'REUSE',paperId})
    }
    await init(defaults)
    if (receipt.value) return
    await syncScope()
    if(step.value===4 && !dirty.value)await review()
  } catch(e){ loadError.value=e.message }
}
onMounted(()=>{
  if (origin) document.querySelector('.wizard-head')?.scrollIntoView({block:'start'})
  start()
})
async function syncScope(){
  if (data.courseId)await ctx.sync(user,origin || {courseId:data.courseId,classId:data.classId})
  if(ctx.error)issue.value=ctx.error
  else if(ctx.invalidLink)issue.value='请重新核对课程和教学班，原选择可能已不可用'
}
function clearPaper(){data.questions=[];data.paperId=null}
function useClassPaper(){
  if(!originalDraft.value || data.questions.length || conflict.value || locked.value) return
  step.value=1
  data.mode='REUSE'
}
function confirmClear(){
  return !data.questions.length&&!data.paperId || window.confirm('更换后将清除已选题目和自编内容，继续吗？')
}
async function changeCourse(e){
  if(!confirmClear()){e.target.value=data.courseId||'';return}
  clearPaper()
  data.classId=null
  data.courseId=Number(e.target.value)
  await syncScope()
}
function changeMode(value){
  if(data.mode===value||!confirmClear())return
  clearPaper()
  data.mode=value
}
function compare(v){
  return [v.name,v.description,'课程 '+v.courseId+' · 教学班 '+(v.classId||'未选择'),v.mode==='NEW'?'新组卷':'复用卷 '+v.paperId,
    showTime(v.startTime)+' 至 '+showTime(finishAt(v,kind)),
    ...(homework?[]:[v.durationMinutes+' 分钟，允许切屏 '+v.maxScreenSwitches+' 次',v.publishNotice?'发布通知':'无通知',v.disableClipboard?'禁用剪贴板':'允许剪贴板']),
    ...(v.questions||[]).map(q=>[q.inlineQuestion?.content||q.questionContent,q.score+' 分',q.requiredAnswer?'必答':'选答',
      q.inlineQuestion?.options.map(o=>o.optionContent).join(' / '),q.inlineQuestion?.answers.map(a=>a.answerContent).join(' / '),
      q.inlineQuestion?.analysis,q.inlineQuestion?.knowledgePoint,q.inlineQuestion?.difficulty].filter(Boolean).join(' · '))]
}
async function reloadRemote(){useRemote(); await syncScope();if(step.value===4&&!dirty.value)await review()}
async function overwrite(){await keepLocal();if(step.value===4&&!dirty.value)await review()}
function invalidate(){preview.value=null;confirmed.value=[];issue.value=''}
watch(data,()=>{if(!pendingPublish.value)invalidate()},{deep:true,flush:'sync'})
async function saveAndExit(){changing.value=true;try{await exit()}finally{changing.value=false}}
async function advance(){
  issue.value=checkStep(contentStep.value,data,kind)
  if(contentStep.value===1 && data.courseId && !courseName.value) issue.value='请重新选择有效课程'
  if(contentStep.value===1 && paperFirst.value && !data.paperId)issue.value='请返回上一步选择启用卷'
  if(contentStep.value===2 && data.mode==='REUSE' && data.paperId && !composer.value?.available(data.paperId))
    issue.value='请重新选择有效的启用卷'
  if(step.value===3 && !groupName.value)issue.value='请选择有效的教学班'
  if(!issue.value)await go(step.value+1)
}
async function go(target){
  if(locked.value)return
  changing.value=true
  invalidate()
  try {
    if(!await retry())return
    step.value=target
    await nextTick()
    document.querySelector('.wizard-head')?.scrollIntoView({block:'start'})
    if(!await retry())return
    if(target===4)await review()
  } finally {changing.value=false}
}
async function review(){
  if(checking.value || pendingPublish.value || originalDraft.value)return
  invalidate()
  checking.value=true
  try {
    if(!await retry())return
    const review = await drafts.preview(id.value,revision.value)
    if (!review?.previewId || !Array.isArray(review.questions) ||
        (review.classId != null && review.classId !== data.classId) ||
        (review.courseId != null && review.courseId !== data.courseId) ||
        (review.paperId != null && data.mode==='REUSE' && review.paperId !== data.paperId)) {
      throw Error('预览与当前课程、班级或题卷不匹配，请重新核对。')
    }
    preview.value = review
  } catch(e){
    issue.value=e.message
    if(statusOf(e)===409) {error.value=e.message;await syncConflict()}
  } finally {checking.value=false}
}
async function send(){
  if(publishing.value || (!pendingPublish.value&&!canSend.value))return
  publishing.value=true
  issue.value=''
  function acceptReceipt(row, direct = false) {
    // Publication returns a compact receipt. Recovery reads the complete, scoped draft.
    if (!Number.isSafeInteger(row?.sessionId) || row.sessionId <= 0 ||
        !Number.isSafeInteger(row.paperId) || row.paperId <= 0 ||
        (data.mode === 'REUSE' && row.paperId !== data.paperId)) return false
    if ((!direct || row.status != null || row.payload != null) &&
        (row.status !== 'PUBLISHED' || row.id !== id.value || row.kind !== kind ||
          row.payload?.classId !== data.classId || row.payload?.courseId !== data.courseId)) return false
    if ((row.classId != null && row.classId !== data.classId) ||
        (row.courseId != null && row.courseId !== data.courseId)) return false
    published(row)
    return true
  }
  const checkReceipt = async () => acceptReceipt(await drafts.get(id.value))
  try {
    if (pendingPublish.value && await checkReceipt())return
    pendingPublish.value ||= {requestId:newId(),expectedRevision:revision.value,previewId:preview.value.previewId,confirmedWarnings:[...confirmed.value]}
    if (!acceptReceipt(await drafts.publish(id.value,pendingPublish.value),true)) {
      throw Error('发布回执不匹配')
    }
  } catch(e){
    if([400,403,404,409,422].includes(statusOf(e))){
      pendingPublish.value=null
      invalidate()
      issue.value=e.message
    } else {
      try{if(await checkReceipt())return}catch{}
      issue.value='尚未收到发布回执。请核对结果，重试将沿用同一次请求。'
    }
  } finally {publishing.value=false}
}
function viewList(){
  router.push(origin ? classLink(kind,origin,receipt.value?.sessionId) :
    {path:listPath(kind),query:{classId:data.classId || receipt.value?.payload?.classId || undefined}})
}
</script>
<style scoped>
.original-draft {margin-top:var(--space-4)}
.original-draft .hint {margin-top:var(--space-3);margin-bottom:var(--space-3)}
.wizard :deep(.paper-options) {margin-top:var(--space-4)}
</style>
<style src="@/components/assessment/wizard.css"></style>
