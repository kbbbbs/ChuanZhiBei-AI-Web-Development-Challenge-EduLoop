<template>
  <section aria-label="学生名单" class="roster">
    <header>
      <h2 v-if="!loading && !error">本班 {{ members.length }} 人</h2>
      <div class="tools">
        <el-input v-model="filter" clearable aria-label="筛选本班学生" placeholder="搜索姓名或账号" :prefix-icon="Search" />
        <el-button type="primary" :icon="Plus" :disabled="loading || !!error || busy" @click="openPicker">添加学生</el-button>
      </div>
    </header>
    <p v-if="loading" role="status">正在读取名单…</p>
    <p v-else-if="error" role="alert">{{ error }} <el-button link type="primary" @click="load">重试</el-button></p>
    <p v-else-if="!filtered.length" role="status">{{ members.length ? '没有符合条件的学生' : '暂无学生' }}</p>
    <template v-else>
      <table>
        <thead><tr><th>学生</th><th>账号</th><th class="wide">加入时间</th><th>操作</th></tr></thead>
        <tbody>
          <tr v-for="row in rows" :key="row.studentId">
            <td><strong>{{ display(row) }}</strong><small v-if="row.status===0">已停用</small></td>
            <td>{{ row.username || 'ID '+row.studentId }}</td>
            <td class="wide">{{ row.joinTime?.replace('T',' ').slice(0,16) || '—' }}</td>
            <td><el-button type="danger" link :disabled="!row.id || busy" @click="askRemoval(row)">移出本班</el-button></td>
          </tr>
        </tbody>
      </table>
      <el-pagination v-if="filtered.length>size" v-model:current-page="page" :page-size="size" :total="filtered.length" layout="prev, pager, next" :pager-count="5" small />
    </template>

    <el-dialog v-model="picking" title="添加学生" width="min(480px, 92vw)" append-to-body destroy-on-close
      :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy" @close="cancelSearch">
      <p class="context">加入「{{ className }}」</p>
      <form class="tools" @submit.prevent="search(1)">
        <el-input v-model="keyword" aria-label="查找学生" placeholder="输入学生姓名或账号" clearable :disabled="busy" @input="cancelSearch" />
        <el-button native-type="submit" :loading="searching" :disabled="!keyword.trim() || busy">搜索</el-button>
      </form>
      <p v-if="searched && !candidates.length && !notice" role="status">未找到符合条件的学生</p>
      <div v-for="user in candidates" :key="user.id" class="candidate">
        <div><strong>{{ user.nickname || user.username }}</strong><small>{{ user.username }}</small></div>
        <el-button size="small" :disabled="busy || joined.has(user.id)" @click="change(user)">
          {{ joined.has(user.id) ? '已在本班' : '加入本班' }}
        </el-button>
      </div>
      <el-pagination v-if="total>size" :current-page="resultPage" :page-size="size" :total="total" layout="prev, pager, next" :pager-count="5" small @current-change="search"/>
      <p v-if="notice" role="alert">{{ notice }}</p>
    </el-dialog>
    <el-dialog v-model="removing" title="移出学生" append-to-body width="min(420px, 92vw)"
      :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy">
      <p v-if="selected">要将「{{ display(selected) }}」（{{ selected.username || selected.studentId }}）移出「{{ className }}」吗？</p>
      <p>学生将失去本班的学习权限。账号和已有作答记录会保留。</p>
      <p v-if="notice" role="alert">{{ notice }}</p>
      <template #footer>
        <el-button :disabled="busy" @click="removing=false">取消</el-button>
        <el-button type="danger" :loading="busy" @click="change(selected,true)">确认移出</el-button>
      </template>
    </el-dialog>
  </section>
</template>
<script setup>
import { ref, computed, onBeforeUnmount, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Search } from '@element-plus/icons-vue'
import { getClassRoster, enrollStudent, withdrawStudent } from '@/api/teachingClass'
import { getRecords, getTotal, requireSuccess } from '@/utils/apiHelpers'
import request from '@/utils/request'

const props=defineProps({classId:{type:Number,required:true},className:String})
const members=ref([]), loading=ref(false), error=ref(''), filter=ref(''), page=ref(1)
const size=12
const display=row=>row.studentName || '学生 '+row.studentId
const joined=computed(()=>new Set(members.value.map(row=>row.studentId)))
const filtered=computed(()=>members.value.filter(row=>
  [display(row),row.username,String(row.studentId)].some(value=>value?.toLowerCase().includes(filter.value.trim().toLowerCase()))))
const rows=computed(()=>filtered.value.slice((page.value-1)*size,page.value*size))
watch(filter,()=>{page.value=1})
const lifetime=new AbortController()
const picking=ref(false), removing=ref(false), busy=ref(false), notice=ref(''), selected=ref(null)
const candidates=ref([]), keyword=ref(''), searching=ref(false), searched=ref(false), total=ref(0), resultPage=ref(1)
let searchRequest
async function load(){
  error.value=''
  loading.value=true
  try {
    members.value=await getClassRoster(props.classId,lifetime.signal)
    page.value=Math.min(page.value,Math.max(1,Math.ceil(filtered.value.length/size)))
  } catch {
    error.value='名单读取失败，请稍后重试。'
  } finally { loading.value=false }
}
function cancelSearch(){
  searchRequest?.abort()
  candidates.value=[]
  total.value=0
  notice.value=''
  searched.value=false
  searching.value=false
}
function openPicker(){
  cancelSearch()
  keyword.value=''
  picking.value=true
}
async function search(next){
  const term=keyword.value.trim()
  if (!term || busy.value) return
  cancelSearch()
  const run=searchRequest=new AbortController()
  searching.value=true
  try {
    const params={roleCode:'student',status:1,keyword:term,pageNum:next,pageSize:size}
    const {data}=requireSuccess(await request.get('/users',{params,signal:run.signal,silentError:true}))
    if(run.signal.aborted)return
    candidates.value=getRecords(data).filter(row=>(!row.roleCode || row.roleCode==='student') && row.status!==0)
    total.value=getTotal(data)
    resultPage.value=next
    searched.value=true
  } catch {
    if(!run.signal.aborted)notice.value='学生搜索失败，请重新搜索。'
  } finally { if(!run.signal.aborted)searching.value=false }
}
function askRemoval(row){
  notice.value=''
  selected.value=row
  removing.value=true
}
async function change(row,remove=false){
  if(!row || busy.value || lifetime.signal.aborted)return
  busy.value=true
  notice.value=''
  try{
    requireSuccess(await (remove ? withdrawStudent(props.classId,row.studentId,row.id) : enrollStudent(props.classId,row.id)))
    if(lifetime.signal.aborted)return
    picking.value=removing.value=false
    if(!remove){filter.value='';page.value=1}
    ElMessage.success(remove?'已移出本班':'已加入本班')
    await load()
  }catch(e){
    if(lifetime.signal.aborted)return
    notice.value=e.response?.data?.msg || (e.response ? '操作失败，请重新核对名单。' : e.message)
    await load()
  }finally{busy.value=false}
}
load()
onBeforeUnmount(()=>{lifetime.abort();cancelSearch()})
</script>
<style scoped>
header,.tools,.candidate {display:flex;align-items:center;gap:12px}
header,.candidate {justify-content:space-between}
header {flex-wrap:wrap;margin-bottom:16px}
h2 {font-size:16px;color:var(--text-strong);margin:0}
small,.context,th {color:var(--text-subtle);font-size:13px;font-weight:400}
small {display:block}
.tools {min-width:0}
.tools .el-input {flex:1;min-width:0}
header .tools {width:min(100%,370px)}
.candidate {padding:12px 0;border-bottom:1px solid var(--line-subtle);overflow-wrap:anywhere}
.context {margin-top:0}
[role=alert] {color:var(--el-color-danger)}
table {width:100%;border-collapse:collapse;font-size:15px;table-layout:fixed}
th,td {padding:12px 14px;text-align:left;overflow-wrap:anywhere;border-bottom:1px solid var(--line-subtle)}
th {background:var(--surface-sunken)}
th:last-child,td:last-child {text-align:right;width:88px}
td strong {font-weight:550;color:var(--text-strong)}
.el-pagination {margin-top:16px;justify-content:flex-end;flex-wrap:wrap}
@media(max-width:700px){
  .wide {display:none}
  th,td {padding:12px 4px}
  th:last-child,td:last-child {width:68px}
  .tools {gap:6px}
  .tools :deep(.el-input__wrapper) {min-height:44px;font-size:16px}
  .el-button {min-height:44px}
}
</style>
