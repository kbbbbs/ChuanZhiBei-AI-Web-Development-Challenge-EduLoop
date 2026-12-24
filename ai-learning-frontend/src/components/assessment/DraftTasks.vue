<template>
  <section v-if="rows.length || error" class="draft-tasks" aria-label="考核草稿">
    <header><h2>继续创建</h2><span v-if="rows.length">{{ rows.length }} 份草稿</span></header>
    <div v-if="error" role="alert">{{ error }} <el-button link type="primary" @click="load">重试</el-button></div>
    <template v-else v-for="group in groups" :key="group.label">
      <h3 v-if="group.label">{{ group.label }}</h3>
      <ul v-if="group.rows.length">
      <li v-for="row in more ? group.rows : group.rows.slice(0,3)" :key="row.id">
        <router-link :to="classEntry(wizardPath(row.kind,row.id), courseId, classId)" :aria-label="'继续创建'+names[row.kind]+' '+title(row)">
          <span class="kind">{{ names[row.kind] }}</span>
          <div><strong>{{ title(row) }}</strong><small>{{ [row.courseTitle,row.className,showTime(row.savedAt)].filter(Boolean).join(' · ') }}</small></div>
          <span class="step">第 {{ row.step }} 步 · {{ (classId && row.payload?.mode === 'REUSE' ? classSteps : steps)[row.step-1] }} →</span>
        </router-link>
        <el-button text @click="abandon(row)" :disabled="busy" :aria-label="'放弃 '+title(row)">放弃</el-button>
      </li>
      </ul>
      <small v-else>暂无草稿</small>
    </template>
    <el-button v-if="groups.some(group=>group.rows.length>3)" link type="primary" @click="more=!more">{{ more?'收起':'查看全部草稿' }}</el-button>
    <p v-if="feedback" role="alert">{{ feedback }}</p>
  </section>
</template>
<script setup>
import { ref, computed, watch } from 'vue'
import { drafts } from '@/api/assessmentDrafts'
import { wizardPath, names, steps, classSteps, classEntry, showTime } from './wizard'
const props=defineProps({kind:String,courseId:Number,classId:Number,refreshing:Boolean})
const error=ref(''),feedback=ref(''),rows=ref([]),more=ref(false),busy=ref(false)
const groups=computed(()=>props.classId ? [
  {label:'本班草稿',rows:rows.value.filter(row=>row.classId!=null)},
  {label:'待选班草稿',rows:rows.value.filter(row=>row.classId==null)},
] : [{label:'',rows:rows.value}])
const title=row=>row.payload?.name?.trim()||('未命名'+names[row.kind])
let run=0
async function load() {
  const current=++run
  error.value=''
  try {
    const data=await drafts.list({kind:props.kind,courseId:props.courseId||undefined,classId:props.classId||undefined,
      includeUnassigned:props.classId ? true : undefined})
    if(current===run)rows.value=data.filter(row=>row.status==='EDITING' && (!props.kind||row.kind===props.kind)
      && (!props.courseId || Number(row.courseId)===props.courseId)
      && (!props.classId || (row.classId==null ? row.payload?.classId==null : Number(row.classId)===props.classId)))
  } catch { if(current===run)error.value='暂时无法读取草稿' }
}
async function abandon(row) {
  if(!window.confirm('确定放弃「'+title(row)+'」？放弃后不可恢复。'))return
  feedback.value=''
  busy.value=true
  try { await drafts.discard(row.id,row.revision) }
  catch(e){feedback.value=e.message}
  finally {busy.value=false;await load()}
}
watch(()=>[props.kind,props.courseId,props.classId,props.refreshing],()=>{
  run++
  rows.value=[]
  more.value=false
  if(!props.refreshing)load()
},{immediate:true})
</script>
<style scoped>
.draft-tasks{background:var(--surface-base);border:1px solid var(--line-subtle);border-radius:16px;padding:18px 22px;color:var(--text-body)}
h3{font-size:14px;margin:16px 0 2px;color:var(--text-strong)}
header,li,a{display:flex;align-items:center;gap:14px}
h2{font-size:17px;margin:0;color:var(--text-strong)}
ul{list-style:none;margin:6px 0 0;padding:0}
li+li{border-top:1px solid var(--line-subtle)}
a{padding:12px 0;flex:1;min-width:0;color:var(--text-strong);text-decoration:none}
a>div{flex:1;min-width:0;overflow-wrap:anywhere}
small,header span{display:block;color:var(--text-subtle);font-size:13px}
small{margin-top:5px}
.kind{background:var(--surface-accent);border-radius:6px;padding:5px 9px}
.kind,.step,a:hover strong{color:var(--accent);font-size:14px}
@media(max-width:660px){a{flex-wrap:wrap;gap:8px}a>div{flex-basis:65%}.draft-tasks{padding:14px}.step{font-size:13px}}
</style>
