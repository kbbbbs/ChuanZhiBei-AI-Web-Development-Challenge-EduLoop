<template>
  <section class="inbox" aria-label="教学任务">
    <header class="inbox-head">
      <div role="tablist" aria-label="任务分类">
        <button v-for="(title,code) in buckets" :id="'task-tab-'+code" :key="code" role="tab"
          :aria-selected="code===bucket" aria-controls="work-list" :tabindex="code===bucket?0:-1"
          @click="choose(code)" @keydown.left.prevent="cycle(-1)" @keydown.right.prevent="cycle(1)">
          {{ title }}<span>{{ totals(info,code) ?? '—' }}</span>
        </button>
      </div>
      <button type="button" class="refresh" aria-label="刷新任务" title="刷新任务" :disabled="busy" @click="load(cursor)">
        <el-icon :class="{'is-loading':busy}"><Refresh /></el-icon>
      </button>
    </header>
    <div id="work-list" class="inbox-body" role="tabpanel" :aria-labelledby="'task-tab-'+bucket" :aria-busy="busy">
      <p v-if="failure" class="source-warning" role="alert">{{ failure }}。请刷新任务重试。{{ info?'保留上次成功读取的内容。':'' }}</p>
      <p v-else-if="partial.length" class="source-warning" role="status">{{ partial.join('、') }}暂时无法读取，相关总数待核对，其他任务可继续处理。</p>
      <ul v-if="rows.length" class="work-rows">
        <li v-for="row in rows" :key="row.key">
          <component :is="row.to ? RouterLink : 'div'" :to="row.to || undefined" :class="['work-row', {unavailable:!row.to}]"
            :aria-label="row.to ? row.action+' · '+kinds[row.kind]+' · '+row.title : undefined">
            <span class="type-icon" :class="row.tone"><el-icon><component :is="row.icon"/></el-icon></span>
            <div class="item-main">
              <div class="item-meta">
                <span>{{ kinds[row.kind] }}</span><i></i>
                <span>{{ scopeName(row) }}</span>
              </div>
              <strong>{{ row.title || kinds[row.kind] }}</strong>
              <p v-if="!row.to">定位信息不完整，请刷新或从对应模块进入。</p>
              <p v-else-if="bucket==='UPCOMING' && row.startTime">{{ timeLabel(row.startTime) }} 开始{{ row.endTime?' · '+timeLabel(row.endTime)+' 结束':'' }}</p>
              <p v-else-if="isGrading(row)">{{ row.count }} 份答卷待批改</p>
              <p v-else>{{ row.reason }}</p>
              <div v-if="bucket==='PROCESSING' && row.progress != null" class="progress">
                <progress :value="row.progress" max="100" :aria-label="row.title+'处理进度'"></progress>{{ row.progress }}%
              </div>
            </div>
            <span v-if="row.to" class="next-action"><span>{{ row.action }}</span><el-icon><ArrowRight /></el-icon></span>
          </component>
        </li>
      </ul>
      <div v-else-if="!failure" class="blank" role="status">
        <strong>{{ busy?'正在核对教学任务…':partial.length?'其余来源暂无任务':empty[bucket] }}</strong>
        <slot v-if="!busy && !partial.length && bucket==='TODO' && courseId" name="overview" />
        <p v-else-if="!busy">{{ partial.length?'稍后刷新任务即可重新核对。':hints[bucket] }}</p>
      </div>
    </div>
    <footer v-if="info && (rows.length || info.nextCursor || history.length)" class="inbox-foot">
      <span>{{ footnote }}</span>
      <div v-if="info.nextCursor||history.length" class="pager">
        <button aria-label="上一页" :disabled="busy||!history.length" @click="previous"><el-icon><ArrowLeft /></el-icon></button>
        <span>第 {{ history.length+1 }} 页</span>
        <button aria-label="下一页" :disabled="busy||!info.nextCursor" @click="next"><el-icon><ArrowRight /></el-icon></button>
      </div>
    </footer>
  </section>
</template>

<script setup>
import { computed, ref, watch, onBeforeUnmount, nextTick } from 'vue'
import { RouterLink } from 'vue-router'
import { ArrowLeft, ArrowRight, Collection, Document, EditPen, Files, Reading, Refresh, Timer } from '@element-plus/icons-vue'
import request from '@/utils/request'
import { requireSuccess } from '@/utils/apiHelpers'
import { buckets, kinds, courseRows, navigationLabel, targetFor, totals, isGrading, canPoll } from './teacherWork'

const props=defineProps({courseId:Number,classId:Number})
const empty={TODO:'暂无待办',PROCESSING:'暂无处理中的任务',UPCOMING:'暂无近期安排'}
const hints={TODO:'需要核对的资料、备课、题目和答卷会显示在这里。',PROCESSING:'上传资料或开始生成后，可在这里查看进度。',UPCOMING:'发布作业或考试后，可在这里核对班级与时间。'}
const info=ref(null), bucket=ref('TODO'), busy=ref(false), failure=ref('')
const cursor=ref(null),history=ref([])
let controller,timer,run=0
const partial=computed(()=>[...new Set((info.value?.partialSources||[]).map(k=>kinds[k]||'部分任务'))])
function timeLabel(value) { return String(value).replace('T',' ').slice(5,16).replace('-','/') }
function scopeName(row) {
  if (!row.courseId) return '待关联课程'
  const group=row.className || (row.classId ? '教学班 '+row.classId :
    row.kind.endsWith('_DRAFT') ? row.courseId ? '待选班' : '待选课程' : '全课程')
  if (props.courseId || group.startsWith(row.courseTitle))return group
  return [row.courseTitle,group].filter(Boolean).join(' · ')
}
const rows=computed(()=>courseRows(info.value?.items||[],props).map(row=>{
  const [icon,tone] = row.kind==='DOCUMENT' ? [Files,'blue'] :
    row.kind==='PREPARATION' ? [Reading,'green'] :
    row.kind==='QUESTION_TASK' ? [Collection,'purple'] :
    isGrading(row)?[EditPen,'orange']:row.kind.endsWith('_SESSION')?[Timer,'green']:[Document,'blue']
  return {...row,icon,tone,to:targetFor(row),action:navigationLabel(row)}
}))
const footnote=computed(()=>{
  const grading=rows.value.filter(isGrading)
  if (grading.length) return (history.value.length||info.value?.nextCursor?'本页':'')+grading.length+' 场待批改，共 '+grading.reduce((n,r)=>n+r.count,0)+' 份'
  if (totals(info.value,'PROCESSING')>0) return '处理进度每 30 秒刷新'
  return info.value?.asOf?'更新于 '+timeLabel(info.value.asOf):'已按当前教学范围筛选'
})
function schedule(){
  clearTimeout(timer)
  if (canPoll(info.value,document.hidden)) timer=setTimeout(()=>load(cursor.value),30000)
}
async function load(nextCursor=null,backstack=history.value){
  clearTimeout(timer)
  controller?.abort()
  controller=new AbortController()
  const seq=++run
  busy.value=true
  failure.value=''
  try {
    const {data}=requireSuccess(await request.get('/api/teacher/work-items',{
      params:{courseId:props.courseId||undefined,classId:props.classId||undefined,
        bucket:bucket.value,cursor:nextCursor||undefined,size:6},
      silentError:true,signal:controller.signal,
    }))
    if (seq!==run)return
    if(!Array.isArray(data?.items)||!data.counts)throw Error('任务列表不可用')
    if(nextCursor&&!data.items.length&&!data.partialSources?.length)return load(null,[])
    info.value=data
    cursor.value=nextCursor
    history.value=backstack
  } catch {
    if(seq===run)failure.value='教学任务暂时无法读取'
  } finally {
    if(seq===run){ busy.value=false; schedule() }
  }
}
function first(){
  info.value=null
  cursor.value=null
  history.value=[]
  load()
}
function next(){
  if(info.value?.nextCursor)load(info.value.nextCursor,[...history.value,cursor.value])
}
function previous(){
  if(history.value.length)load(history.value.at(-1),history.value.slice(0,-1))
}
function choose(code){
  if(bucket.value===code)return
  bucket.value=code
  first()
}
function cycle(direction){
  const keys=Object.keys(buckets)
  choose(keys[(keys.indexOf(bucket.value)+direction+keys.length)%keys.length])
  nextTick(()=>document.getElementById('task-tab-'+bucket.value)?.focus())
}
function visibility(){
  clearTimeout(timer)
  if(!document.hidden && !busy.value && canPoll(info.value,false)) load(cursor.value)
}
watch(()=>[props.courseId,props.classId],first,{immediate:true})
document.addEventListener('visibilitychange',visibility)
onBeforeUnmount(()=>{
  run++
  controller?.abort()
  clearTimeout(timer)
  document.removeEventListener('visibilitychange',visibility)
})
</script>

<style scoped>
.inbox{display:flex;flex-direction:column;min-width:0;background:var(--surface-base);border-bottom:1px solid var(--line-subtle)}
.inbox-head,.inbox-foot,.work-row,.item-meta,.next-action,.pager,.progress{display:flex;align-items:center}
.inbox-head,.inbox-foot{justify-content:space-between;gap:12px}
.inbox-head{border-bottom:1px solid var(--line-subtle)}
[role=tablist]{display:flex;gap:clamp(14px,1.6vw,29px)}
button{background:transparent;border:0;font:inherit;color:var(--text-subtle);cursor:pointer}
[role=tab]{display:flex;gap:6px;align-items:center;padding:8px 0 12px;border-bottom:2px solid transparent;font-size:15px;font-weight:600}
[role=tab] span{font-variant-numeric:tabular-nums;font-size:var(--reading-meta);font-weight:500}
[role=tab][aria-selected=true]{border-color:var(--accent);color:var(--accent)}
.refresh,.pager button{display:grid;place-items:center;border-radius:8px;width:32px;height:32px;font-size:17px}
.refresh:hover,.pager button:enabled:hover{background:var(--surface-hover);color:var(--accent)}
button:disabled{opacity:.5;cursor:default}
.inbox-body{flex:1;display:flex;flex-direction:column}
.source-warning{margin:12px 16px 4px;padding:10px 13px;background:var(--caution-surface);color:var(--caution);font-size:var(--reading-meta);border-radius:9px}
.work-rows{padding:0;margin:0;list-style:none}
.work-rows li+li{border-top:1px solid var(--line-subtle)}
.work-row{gap:14px;padding:12px 0;color:var(--text-body);text-decoration:none;transition:background .16s}
.work-row:not(.unavailable):hover{background:var(--surface-hover)}
.type-icon{flex:none;display:grid;place-items:center;border-radius:5px;width:34px;height:38px;font-size:18px}
.blue{background:var(--surface-accent);color:var(--accent)}
.green{background:var(--positive-surface);color:var(--positive)}
.orange{background:var(--caution-surface);color:var(--caution)}
.purple{background:color-mix(in srgb,#9266e7 13%,var(--surface-base));color:light-dark(#6742b4,#bfabff)}
.item-main{min-width:0;flex:1;line-height:1.55;overflow-wrap:anywhere}
.item-meta{gap:8px;flex-wrap:wrap;font-size:var(--list-meta);color:var(--text-subtle)}
.item-meta i{display:inline-block;width:3px;height:3px;border-radius:50%;background:var(--text-disabled)}
.item-main strong{display:block;margin:1px 0;color:var(--text-strong);font-size:var(--reading-body)}
.item-main p,.blank p{margin:0;color:var(--text-subtle);font-size:var(--reading-meta)}
.next-action,.progress{gap:6px;color:var(--accent);font-size:var(--reading-meta);font-weight:600}
.progress{margin-top:6px}
progress{height:6px;max-width:65%;accent-color:var(--accent)}
.inbox-foot{padding-block:12px;color:var(--text-subtle);font-size:var(--reading-meta);min-height:30px;flex-wrap:wrap;border-top:1px solid var(--line-subtle)}
.pager{gap:6px}
.blank{display:flex;align-items:center;justify-content:space-between;gap:8px 14px;flex-wrap:wrap;padding:16px 0;color:var(--text-subtle);font-size:14px}
.blank strong{font-weight:500}
@media(max-width:660px){
  .inbox-head,.inbox-foot{gap:3px}
  [role=tablist]{gap:10px;flex-wrap:wrap}
  .refresh,.pager button {min-height:44px;min-width:44px}
  [role=tab]{min-height:44px;gap:4px;font-size:var(--reading-meta);padding-block:9px 11px}
  [role=tab] span{font-size:var(--list-meta)}
  .work-row{gap:10px;padding:12px 0}
  .type-icon{width:34px;height:34px;font-size:18px}
  .item-main strong{font-size:15px}
  .next-action span{display:none}
}
</style>
