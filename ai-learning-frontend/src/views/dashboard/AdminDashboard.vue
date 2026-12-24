<template>
  <div class="role-dashboard admin-dashboard">
    <header class="overview-title">
      <h1>平台管理工作台</h1>
      <nav aria-label="管理操作">
        <small v-if="busy">读取中…</small>
        <small v-else-if="hasFailure">部分数据暂不可用</small>
        <small v-else>数据更新于 {{ stamp }}</small>
        <button type="button" :disabled="busy" @click="refresh">
          <el-icon :class="{'is-loading':busy}"><Refresh /></el-icon>刷新数据
        </button>
      </nav>
    </header>

    <section aria-label="AI 服务状态" :aria-busy="services.busy">
      <header>
        <h2>AI 服务状态</h2>
        <router-link to="/settings/services">AI 服务管理中心 <el-icon><ArrowRight /></el-icon></router-link>
      </header>
      <div v-if="services.failed" class="warning" role="alert">
        <p>配置状态暂时无法读取，未发起检测。</p>
        <button type="button" @click="load('services')">重试读取服务状态</button>
      </div>
      <template v-else>
        <p v-if="!services.busy" class="service-note">
          <strong v-if="issues" class="attention">{{ issues }} 项配置需核对</strong>
          <strong v-else>4 项服务已配置</strong>
          <span>本页未检测服务可用性。可在服务管理中心手动检测。</span>
        </p>
        <ul class="services">
          <li v-for="item in modelRoles" :key="item.role">
            <h3>{{ item.title }}</h3>
            <span :class="{attention:!item.canProbe && !services.busy}">{{ item.config }}</span>
            <small v-if="item.origin">{{ item.origin }}</small>
          </li>
        </ul>
      </template>
    </section>

    <section class="reviews" aria-label="教师入驻审核" :aria-busy="queue.busy">
      <div v-if="queue.failed" class="warning" role="alert">
        <p>暂时无法读取教师申请</p>
        <button type="button" @click="load('reviews')">重试</button>
      </div>
      <p v-else-if="queue.busy && !queue.rows.length">正在读取教师申请…</p>
      <template v-else-if="queue.rows.length">
        <header>
          <h2>教师入驻审核 <span class="count">{{ countText(queue.total) }}</span></h2>
          <router-link :to="pending">查看全部 <el-icon><ArrowRight /></el-icon></router-link>
        </header>
        <ul class="applicants">
          <li v-for="applicant in queue.rows" :key="applicant.id">
            <router-link :to="{path:pending.path,query:{...pending.query,applicationId:applicant.id}}">
              <strong>{{ applicant.name }}</strong>
              <small>{{ formatDateTime(applicant.created) }} 申请</small>
              <span>查看详情</span>
            </router-link>
          </li>
        </ul>
      </template>
      <header v-else class="empty">
        <span>暂无待审核教师申请</span>
        <router-link to="/teacher-applications">审核记录 <el-icon><ArrowRight /></el-icon></router-link>
      </header>
    </section>

    <section aria-label="平台概览">
      <header>
        <h2>平台概览</h2>
        <router-link to="/operation-logs">操作日志 <el-icon><ArrowRight /></el-icon></router-link>
      </header>
      <div class="metrics">
        <div v-for="stat in statistics" :key="stat.key" :aria-busy="stat.busy">
          <router-link :to="stat.path">
            <span>{{ stat.title }}</span>
            <strong>{{ countText(stat.total) }}</strong>
          </router-link>
          <button v-if="stat.failed" type="button" :aria-label="'重试读取'+stat.title" @click="load(stat.key)">重试</button>
        </div>
      </div>
    </section>

    <nav class="resources" aria-label="运营入口">
      <div v-for="group in groups" :key="group.label" class="group">
        <h3>{{ group.label }}</h3>
        <div class="actions">
          <router-link v-for="[path,label] in group.links" :key="path" :to="path">
            {{ label }}
            <small v-if="path==='/categories' && state.categories.total!=null">{{ countText(state.categories.total) }}</small>
          </router-link>
          <button v-if="group.label==='课程与考核' && state.categories.failed" type="button" @click="load('categories')">重试读取课程分类</button>
        </div>
      </div>
    </nav>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ArrowRight, Refresh } from '@element-plus/icons-vue'
import { getModelStatus } from '@/api/configuration'
import { capabilities } from '@/views/admin/serviceStatus'
import { countText, formatDateTime, loadExactPage, loadRecords } from './dashboardUtils'

const metrics = [
  {key:'users',title:'平台用户',path:'/users'},
  {key:'courses',title:'全部课程（含创建中）',path:'/courses',params:{box:'all'}},
  {key:'classes',title:'教学班',path:'/teaching-classes'},
  {key:'admins',title:'行政班',path:'/administrative-classes'},
]
const pending={path:'/teacher-applications',query:{status:0}}
const sources=[...metrics,
  {key:'reviews',path:pending.path,params:{status:0,pageSize:4}},
  {key:'services'},
  {key:'categories',path:'/categories'},
]
const groups=[
  {label:'用户与组织',links:[['/teacher-applications','教师审核'],['/notices','通知管理'],['/home-course-recommendations','首页推荐']]},
  {label:'课程与考核',links:[
    ['/categories','课程分类'],['/questions','题库管理'],['/homeworks','作业管理'],['/exams','考试管理'],
    ['/homework-papers','作业卷管理'],['/papers','考试卷管理'],['/grade-analysis','学情分析'],
  ]},
  {label:'校园服务',links:[['/paper-search','论文检索'],['/work-studies','岗位管理'],['/work-study-students','劳务名单']]},
]
const state=reactive(Object.fromEntries(sources.map(({key})=>[key,{busy:false,failed:false,total:null,rows:[]}])))
const statistics=computed(()=>metrics.map(item=>({...item,...state[item.key]})))
const queue=state.reviews
const services=state.services
const modelRoles=computed(()=>capabilities(services.rows, services.busy))
const issues=computed(()=>modelRoles.value.filter(item=>!item.canProbe).length)
const busy=computed(()=>Object.values(state).some(s=>s.busy))
const hasFailure=computed(()=>Object.values(state).some(s=>s.failed))
const stamp=ref('')
let active=true

async function load(key) {
  const target=state[key]
  if (target.busy) return
  const source=sources.find(item=>item.key===key)
  target.busy=true
  target.failed=false
  try {
    if (key==='services') {
      const roles=await getModelStatus()
      if(!active) return
      if(!Array.isArray(roles)) throw new Error('Missing model configuration')
      target.rows=roles
    } else if (key==='categories') {
      const entries=await loadRecords(source.path)
      if(!entries) throw new Error('Category list unavailable')
      target.total=entries.length
    } else {
      const {records,total}=await loadExactPage(source.path,{pageNum:1,pageSize:1,...source.params})
      if(!active) return
      if(!Number.isSafeInteger(total)) throw new Error('Missing total')
      if(key==='reviews') {
        const rows=records.filter(row=>row && Number.isSafeInteger(row.id) && row.id>0 &&
          (row.status==null || Number(row.status)===0))
        if((total>0 && !rows.length) || rows.length>total) throw new Error('Inconsistent application list')
        // Only retain fields displayed on the overview. Review actions live on the detail page.
        target.rows=rows.map(row=>({id:row.id,name:row.nickname||row.username||'申请 '+row.id,created:row.createTime}))
      }
      target.total=total
    }
  } catch {
    target.failed=true
    target.rows=[]
    target.total=null
  } finally {
    target.busy=false
    if(!busy.value && !hasFailure.value) stamp.value=new Date().toLocaleTimeString('zh-CN',{hour12:false})
  }
}
function refresh() {
  if (!busy.value) for(const source of sources) load(source.key)
}
onMounted(refresh)
onBeforeUnmount(()=>{active=false})
</script>

<style scoped src="./overview.css"></style>
<style scoped src="./adminDashboard.css"></style>
