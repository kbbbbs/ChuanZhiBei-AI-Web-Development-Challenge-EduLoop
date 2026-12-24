<template>
  <section v-if="data.mode==='REUSE'" class="paper-options">
    <h2>选择已启用的{{ classOnly ? (kind==='HOMEWORK'?'作业卷':'考试卷') : (kind==='HOMEWORK'?'作业题卷':'试卷') }}</h2>
    <p class="hint">直接使用原卷的题目和分值，历史答卷保持不变。</p>
    <button v-for="paper in papers" :key="paper.id" type="button" class="choice"
      :aria-pressed="data.paperId===paper.id" @click="choosePaper(paper)">
      <strong>{{ paper.name }}</strong><small>版本 #{{ paper.id }}</small>
      <span>{{ paper.totalScore }} 分{{ kind==='EXAM'?' · '+paper.durationMinutes+' 分钟':'' }}</span>
      <span>{{ data.paperId===paper.id?'已选用':'选用' }}</span>
    </button>
    <p v-if="!busy && data.paperId && !papers.some(row=>row.id===data.paperId)" role="alert">原卷已不可用，请重新选择启用版本。</p>
    <p v-if="!busy && !error && !papers.length" class="empty">
      <template v-if="classOnly">本课程暂无已启用的{{ kind==='HOMEWORK'?'作业卷':'考试卷' }}。请先在「题库与试卷」完成组卷并启用，再回到本班发布。</template>
      <template v-else>本课程还没有可复用的卷。返回上一步，选择「新组一份卷」即可开始。</template>
    </p>
  </section>
  <template v-else>
    <div class="section-bar">
      <div><h2>本次题目</h2><p class="hint">按顺序计分。自编题随发布一起入库。</p></div>
      <el-button plain type="primary" @click="addInline">自编题目</el-button>
    </div>
    <p v-if="!data.questions.length" class="empty">从下方题库选题，或先写一道新题。</p>
    <article v-for="(row,index) in data.questions" :key="row.questionId || 'new-'+index" class="question">
      <div class="q-head">
        <span class="q-number">{{ index+1 }}</span>
        <span v-if="!row.inlineQuestion">{{ types[row.questionType] || '题库题' }}</span>
        <select v-else :value="row.inlineQuestion.type" aria-label="题型" @change="changeType(row,$event)">
          <option v-for="(label,type) in types" :key="type" :value="type">{{ label }}</option>
        </select>
        <label class="score">分值<input type="number" min="0.01" step="0.01" v-model.number="row.score" aria-label="分值"></label>
        <div class="row-actions">
          <button type="button" :disabled="index===0" @click="move(index,-1)">上移</button>
          <button type="button" :disabled="index===data.questions.length-1" @click="move(index,1)">下移</button>
          <button type="button" @click="remove(index)">移除</button>
        </div>
      </div>
      <p v-if="!row.inlineQuestion" class="stem">{{ row.questionContent || '题目 '+row.questionId }}</p>
      <div v-else class="inline-edit">
        <label>题干<textarea rows="2" maxlength="500" v-model="row.inlineQuestion.content" aria-label="题干" placeholder="输入问题，写到一半也可以保存"></textarea></label>
        <template v-if="row.inlineQuestion.options.length">
          <p class="hint">勾选左侧{{ row.inlineQuestion.type==='MULTIPLE_CHOICE'?'至少两个':'' }}正确答案。</p>
          <div v-for="(opt,i) in row.inlineQuestion.options" :key="opt.optionKey" class="answer-option">
            <input :type="row.inlineQuestion.type==='MULTIPLE_CHOICE'?'checkbox':'radio'" :name="'answer-'+index"
              :checked="row.inlineQuestion.answers.some(a=>a.answerContent===opt.optionKey)"
              :aria-label="opt.optionKey+' 是正确答案'" @change="answer(row.inlineQuestion,opt.optionKey,$event.target.checked)">
            <span>{{ opt.optionKey }}</span>
            <input :aria-label="'选项 '+opt.optionKey" type="text" v-model="opt.optionContent" maxlength="300"
              :readonly="row.inlineQuestion.type==='TRUE_FALSE'" :placeholder="'选项 '+opt.optionKey">
            <button type="button" v-if="row.inlineQuestion.options.length>2" @click="removeOption(row.inlineQuestion,i)" :aria-label="'删除选项 '+opt.optionKey">移除</button>
          </div>
          <el-button v-if="row.inlineQuestion.type!=='TRUE_FALSE' && row.inlineQuestion.options.length<8" link type="primary" @click="addOption(row.inlineQuestion)">添加选项</el-button>
        </template>
        <label v-else>参考答案<textarea rows="2" v-model="row.inlineQuestion.answers[0].answerContent" aria-label="参考答案" maxlength="500" placeholder="填写答案或评分要点"></textarea></label>
        <details><summary>难度、知识点与解析</summary>
          <div class="two-col">
            <label>难度<select v-model="row.inlineQuestion.difficulty"><option value="EASY">简单</option><option value="MEDIUM">中等</option><option value="HARD">困难</option></select></label>
            <label>知识点<input maxlength="200" v-model="row.inlineQuestion.knowledgePoint"></label>
          </div>
          <label>解析<textarea rows="2" v-model="row.inlineQuestion.analysis" maxlength="1000"></textarea></label>
        </details>
      </div>
      <label class="tick"><input type="checkbox" v-model="row.requiredAnswer">必答题</label>
    </article>
    <div class="section-bar bank-title">
      <h2>从题库选题</h2>
      <div class="bank-search">
        <input v-model="term" type="search" placeholder="搜索题干" aria-label="搜索题干" @keyup.enter="search">
        <el-button @click="search">搜索</el-button>
      </div>
    </div>
    <div v-for="q in bank" :key="q.id" class="bank-row">
      <div><small>{{ types[q.type] || '题库题' }} {{ q.knowledgePoint }}</small><p>{{ q.content }}</p></div>
      <el-button :disabled="selected(q.id)" @click="addBank(q)">{{ selected(q.id)?'已选':'选入' }}</el-button>
    </div>
    <p v-if="!busy && !error && !bank.length" class="empty">{{ keyword?'暂无匹配题目':'课程题库为空，仍可使用自编题。' }}</p>
    <div v-if="count>size" class="pages">
      <el-button :disabled="busy||page===0" @click="read(page-1)">上一页</el-button>
      <span>{{ page+1 }} / {{ Math.ceil(count/size) }}</span>
      <el-button :disabled="busy||(page+1)*size>=count" @click="read(page+1)">下一页</el-button>
    </div>
  </template>
  <p v-if="busy" role="status">正在读取…</p>
  <p v-if="error" role="alert">{{ error }} <el-button link @click="read(page)">重新读取</el-button></p>
</template>
<script setup>
import { ref, nextTick, onMounted } from 'vue'
import request from '@/utils/request'
import { useUserStore } from '@/store/user'
import { getRecords, getTotal, requireSuccess } from '@/utils/apiHelpers'
import { types, newInline } from './wizard'
const props=defineProps({data:Object,kind:String,classOnly:Boolean})
const user=useUserStore()
const size=6, page=ref(0), count=ref(0), bank=ref([]), papers=ref([]), busy=ref(false), error=ref('')
const term=ref(''), keyword=ref('')
let run=0
async function read(target=0) {
  const seq=++run, reuse=props.data.mode==='REUSE'
  const url=reuse?(props.kind==='EXAM'?'/api/papers':'/api/homework-papers'):'/api/questions'
  const params={teacherId:user.userId,courseId:props.data.courseId}
  if(!reuse)Object.assign(params,{status:'ACTIVE',page:target,size,keyword:keyword.value||undefined})
  busy.value=true
  error.value=''
  try {
    const {data}=requireSuccess(await request.get(url,{params,silentError:true}))
    if(seq!==run)return
    const rows=getRecords(data).filter(q=>Number(q.courseId)===Number(props.data.courseId)&&
      (q.teacherId==null||String(q.teacherId)===String(user.userId)))
    if(reuse)papers.value=rows.filter(p=>(p.status==='PUBLISHED'||p.status===1)
      && (!p.snapshotStatus||p.snapshotStatus==='FROZEN') && (!p.assessmentType || p.assessmentType===props.kind))
    else {
      page.value=target
      count.value=getTotal(data)
      bank.value=rows
    }
  } catch(e){if(seq===run)error.value=e.message}
  finally {if(seq===run)busy.value=false}
}
onMounted(()=>read())
function search(){keyword.value=term.value.trim();read()}
function choosePaper(p) {
  if (props.classOnly && (!props.data.name || props.data.name === papers.value.find(row=>row.id===props.data.paperId)?.name)) {
    props.data.name = p.name
  }
  props.data.paperId=p.id
  if(props.kind==='EXAM'&&p.durationMinutes)props.data.durationMinutes=p.durationMinutes
}
const selected=id=>props.data.questions.some(q=>q.questionId===id)
defineExpose({ available:id=>!busy.value && !error.value && papers.value.some(row=>row.id===id) })
function addBank(q) {
  if(!selected(q.id)) props.data.questions.push({questionId:q.id,questionContent:q.content,questionType:q.type,score:10,requiredAnswer:true})
}
async function addInline() {
  props.data.questions.push(newInline())
  await nextTick()
  const stems=document.querySelectorAll('.wizard .inline-edit textarea[aria-label="题干"]')
  stems.item(stems.length-1)?.focus()
}
function remove(i) {
  const row=props.data.questions[i]
  if(row.inlineQuestion && !window.confirm('确认移除这道自编题及其答案？'))return
  props.data.questions.splice(i,1)
}
function move(i,direction){
  const rows=props.data.questions
  rows.splice(i+direction,0,rows.splice(i,1)[0])
}
function changeType(row,e) {
  const q=row.inlineQuestion
  if((q.answers.some(a=>a.answerContent)||q.options.some(o=>o.optionContent))&&!window.confirm('更换题型会重置选项与答案，继续吗？')){
    e.target.value=q.type
    return
  }
  const {type,answers,options}=newInline(e.target.value).inlineQuestion
  Object.assign(q,{type,answers,options})
}
function addOption(q){
  const i=q.options.length
  q.options.push({optionKey:String.fromCharCode(65+i),optionContent:'',sortOrder:i+1})
}
function removeOption(q,i){
  q.options.splice(i,1)
  const answers=[]
  q.options.forEach((o,n)=>{
    const next=String.fromCharCode(65+n)
    if(q.answers.some(a=>a.answerContent===o.optionKey))answers.push({answerContent:next,sortOrder:answers.length+1})
    o.optionKey=next
    o.sortOrder=n+1
  })
  q.answers=answers
}
function answer(q,key,checked){
  const keys=q.type==='MULTIPLE_CHOICE'?q.answers.map(a=>a.answerContent).filter(k=>k!==key):[]
  if(checked)keys.push(key)
  q.answers=keys.sort().map((answerContent,i)=>({answerContent,sortOrder:i+1}))
}
</script>
