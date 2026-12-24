<template>
  <section v-if="groups.length" aria-label="已开放的互动课件" class="live-courseware">
    <header>
      <el-icon aria-hidden="true"><Reading /></el-icon>
      <div>
        <h3>已开放的互动课件</h3>
        <p>互动课件按教学班开放，和常规章节目录分开管理。</p>
      </div>
    </header>
    <article v-for="group in groups" :key="group.id">
      <div>
        <strong>{{ group.names.join('、') }}</strong>
        <small>当前版本 · {{ String(group.id).slice(-8) }}</small>
      </div>
      <el-button type="primary" plain @click="openProject(group.projectId)">查看备课项目</el-button>
    </article>
  </section>
  <p v-else-if="failed" class="status" role="status">暂时无法读取班级开放情况。<el-button link type="primary" @click="load">重新加载</el-button></p>
  <slot v-else-if="ready" />
  <p v-else class="status" role="status">正在核对班级课件…</p>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Reading } from '@element-plus/icons-vue'
import request from '@/utils/request'
import { requireSuccess } from '@/utils/apiHelpers'

const props = defineProps({ courseId: { type: Number, required: true } })
const router = useRouter()
const groups = ref([])
const ready = ref(false)
const failed = ref(false)

function openProject(projectId) {
  router.push({ path: `/courses/${props.courseId}`, query: { tab: 'preparation', projectId } })
}

async function load() {
  failed.value = false
  try {
    const { data } = requireSuccess(await request.get(`/courses/${props.courseId}/r19/publications`, { silentError: true }))
    const active = new Map((data?.active || []).map(item => [item.classId, item.releaseId]))
    groups.value = (data?.releases || [])
      .filter(item => item.projectId && !['BASELINE', 'WITHDRAWN'].includes(item.state))
      .map(item => ({
        id: item.id,
        projectId: item.projectId,
        names: (data.classes || []).filter(row => active.get(row.id) === item.id).map(row => row.name),
      }))
      .filter(item => item.names.length)
    ready.value = true
  } catch {
    failed.value = true
  }
}
onMounted(load)
</script>

<style scoped>
.live-courseware { width: min(100%, 580px); padding: clamp(16px, 3vw, 32px); overflow-wrap: anywhere; }
header, article { display: flex; align-items: center; gap: 14px; }
header { margin-bottom: 20px; }
header .el-icon { flex: none; background: var(--surface-accent); color: var(--accent); font-size: 23px; width: 46px; height: 46px; border-radius: 14px; }
h3 { margin: 0; font-size: 18px; color: var(--text-strong); }
p, small { display: block; margin: 5px 0 0; color: var(--text-subtle); font-size: 13px; line-height: 1.6; }
article { padding: 18px 0; border-top: 1px solid var(--line-subtle); justify-content: space-between; flex-wrap: wrap; }
strong { color: var(--text-strong); font-size: 15px; }
.status { padding: 20px; }
</style>
