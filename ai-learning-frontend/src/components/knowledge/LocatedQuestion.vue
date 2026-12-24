<template>
  <section class="located" data-testid="located-question" aria-label="按题号核对">
    <div class="locator-top">
      <strong>题库原题 · {{ question ? '第 '+question.id+' 题' : '按题号核对' }}</strong>
      <el-button link type="primary" @click="close">返回题目列表</el-button>
    </div>
    <p v-if="loading" role="status">正在读取题库…</p>
    <QuestionEvidence v-else-if="question" :question="question" />
    <div v-else role="alert">题目不可用，请核对课程和题号。<el-button link @click="load">重新读取</el-button></div>
  </section>
</template>
<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/store/user'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { positiveId } from '@/views/teacher/courseHandoff'
import { requireSuccess } from '@/utils/apiHelpers'
import request from '@/utils/request'
import QuestionEvidence from './QuestionEvidence.vue'

const props=defineProps({courseId:[Number,String]})
const route=useRoute(), router=useRouter(), user=useUserStore()
const question=ref(null)
const { loading, guarded }=useGuardedLoad(()=>{ question.value=null })
function load() {
  question.value=null
  return guarded(async current=>{
    const courseId=positiveId(props.courseId), id=positiveId(route.query.questionId)
    if (!id || !courseId || courseId!==route.query.courseId || !user.isTeacher) return
    const { data }=requireSuccess(await request.get('/api/questions/'+id,{silentError:true}))
    if (current() && id===positiveId(data.id) && courseId===positiveId(data.courseId) &&
        String(data.teacherId)===String(user.userId)) question.value=data
  })
}
watch(()=>[props.courseId, route.query.courseId, route.query.questionId, user.userId],load,{immediate:true})
function close() {
  const courseId=positiveId(props.courseId)
  router.replace({name:'QuestionList', query:courseId?{courseId}:{}})
}
</script>
<style scoped>
.located{background:var(--surface-base);border:1px solid var(--line-accent);border-radius:14px;padding:18px;}
.locator-top{color:var(--accent);display:flex;gap:10px;align-items:center;justify-content:space-between;flex-wrap:wrap;margin-bottom:12px;}
</style>
