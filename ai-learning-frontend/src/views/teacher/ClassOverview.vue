<template>
  <div class="overview">
    <section class="overview-head" aria-label="班级概览">
      <div class="stats">
        <router-link v-for="item in metrics" :key="item.tab"
          :to="{query:{courseId,tab:item.tab}}" :class="item.tab" :aria-label="item.label+'，'+(counts[item.tab] ?? '读取中')">
          <span>{{ item.label }}</span><strong>{{ counts[item.tab] ?? '…' }}</strong>
          <el-icon class="arrow"><ArrowRight /></el-icon>
        </router-link>
      </div>
      <p v-if="failed" role="alert">部分数据未能读取。<el-button link type="primary" @click="reload">重新加载</el-button></p>
    </section>
    <R19ClassAnalytics class="analytics" :course-id="courseId" :class-id="classId" />
    <footer>
      <router-link :to="{path:'/grade-analysis',query:{courseId}}">综合学情分析</router-link>
      <router-link :to="{path:'/questions',query:{courseId}}">查看题库</router-link>
      <router-link :to="{path:'/grade-analysis',query:{courseId},hash:'#report'}">查看已有报告</router-link>
    </footer>
  </div>
</template>

<script setup>
import { onBeforeUnmount, reactive, ref } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'
import { getRecords, requireSuccess } from '@/utils/apiHelpers'
import request from '@/utils/request'
import R19ClassAnalytics from '@/components/learning/r19/R19ClassAnalytics.vue'

const props=defineProps({courseId:{type:Number,required:true},classId:{type:Number,required:true}})
const metrics=[
  {tab:'students',label:'在班学生'},
  {tab:'homeworks',label:'作业场次'},
  {tab:'exams',label:'考试场次'},
]
const counts=reactive({})
const failed=ref(false)
let active
function reload(){
  active?.abort()
  const {signal}=active=new AbortController()
  failed.value=false
  for(const {tab} of metrics){
    const isRoster=tab==='students'
    counts[tab]=null
    const path=isRoster?'/class-students/class/'+props.classId:'/api/'+tab
    request.get(path,{params:isRoster?{}:{classId:props.classId},signal,silentError:true}).then(response=>{
      if(signal.aborted)return
      const data=requireSuccess(response).data
      const rows=getRecords(data)
      counts[tab]=rows.filter(row=>isRoster?
        (row.classId==null||Number(row.classId)===props.classId) && Number(row.status??1)===1 :
        Number(row.classId)===props.classId).length
    }).catch(()=>{
      if(!signal.aborted){ counts[tab]='—'; failed.value=true }
    })
  }
}
reload()
onBeforeUnmount(()=>active?.abort())
</script>

<style scoped>
.overview {display:grid;gap:24px;grid-template-columns:minmax(0,1fr);padding-bottom:40px}
.stats {display:grid;grid-template-columns:repeat(3,minmax(0,1fr));align-items:center;background:var(--surface-canvas);border-radius:6px;padding:7px 0}
.stats a {display:flex;align-items:center;justify-content:center;gap:16px;color:var(--text-body);padding:6px;line-height:1.5}
.stats a+a {border-inline-start:1px solid var(--line-subtle)}
.stats strong {font-size:21px;font-weight:650;font-variant-numeric:tabular-nums;color:var(--text-strong)}
.stats a:hover,.stats a:hover strong,.stats a:hover .arrow {color:var(--accent)}
.arrow {color:var(--text-subtle)}
.analytics {min-width:0}
footer {display:flex;align-items:center;gap:12px 22px;flex-wrap:wrap;border-top:1px solid var(--line-subtle);padding:16px 0}
a {font-size:14px;color:var(--accent);text-decoration:none}
footer a:hover {text-decoration:underline}
footer a:first-child {margin-right:auto}
@media(max-width:720px) {
  .stats a {padding:4px 0;gap:6px;font-size:13px;flex-wrap:wrap}
  .stats strong {font-size:17px}
  .arrow {display:none}
  footer {gap:12px}
  footer a {font-size:13px}
}
</style>
