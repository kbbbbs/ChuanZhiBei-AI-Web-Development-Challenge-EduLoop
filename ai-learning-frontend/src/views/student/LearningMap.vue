<template>
  <div class="learning-map workspace-page" v-loading="loading">
    <StudentClassSwitch :location="location" :unavailable="loadFailed" />
    <PageHeader
      v-if="location?.classId"
      :eyebrow="overview.title || '课程学习'"
      title="章节与课时"
    >
      <template #actions>
        <el-button type="primary" :disabled="!continueNode" @click="openLesson(continueNode)">继续学习</el-button>
        <el-button @click="router.push({ name: 'LearningRoutes' })">全部课时进度</el-button>
      </template>
    </PageHeader>

    <ErrorNotice
      v-if="loadFailed"
      title="章节与课时未加载"
      message="请确认班级是否开放，或稍后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadExperience"
    />

    <template v-else-if="location?.classId && !loading">
    <p v-if="location.lessonId && !continueNode" role="alert">该课时不存在或尚未解锁，请在目录中重新选择。</p>
    <section class="study-list" aria-label="按章节选择课时">
      <div class="study-totals">
        <span>已完成 <strong>{{ doneCount }} / {{ experience.path.length }}</strong> 课时</span>
        <span>已解锁 {{ unlockedCount }} 课时</span>
        <span v-if="overview.estimatedMinutes || estimatedMinutes">约 {{ overview.estimatedMinutes || estimatedMinutes }} 分钟</span>
      </div>
      <details v-if="overview.outcomes?.length || overview.finalProject || overview.tagline">
        <summary>课程目标</summary>
        <p v-if="overview.tagline">{{ overview.tagline }}</p>
        <p v-for="outcome in overview.outcomes" :key="outcome">{{ outcome }}</p>
        <p v-if="overview.finalProject">{{ overview.finalProject }}</p>
      </details>

      <AppEmpty v-if="!experience.path.length && !loading" description="这门课还没有发布章节课时，请等待教师完善课程内容" />

      <div v-else class="route-map">
        <section v-for="chapter in chapterGroups" :key="chapter.title" class="chapter-lane" :aria-label="chapter.title">
          <div class="chapter-title">
            <span>{{ chapter.index }}</span>
            <div>
              <strong>{{ chapter.title }}</strong>
              <small>{{ chapter.nodes.length }} 个课时</small>
            </div>
          </div>

          <div class="node-chain">
            <button
              v-for="node in chapter.nodes"
              :key="node.id"
              class="map-node"
              :class="{ locked: !node.unlocked, done: node.progress >= 100, active: node.id === continueNode?.id }"
              type="button"
              :aria-disabled="!node.unlocked"
              :aria-current="node.id === continueNode?.id ? 'step' : undefined"
              @click="openLesson(node)"
            >
              <div class="node-copy">
                <strong>{{ node.unlocked ? node.title : '尚未解锁' }}</strong>
                <small>{{ node.unlocked ? node.summary : prerequisite(node) }}</small>
              </div>
              <span class="node-status">{{ !node.unlocked ? '锁定' : node.progress >= 100 ? '已完成' : node.id === continueNode?.id ? '当前课时' : (node.progress || 0) + '%' }}</span>
            </button>
          </div>
        </section>
      </div>
    </section>
    </template>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { useUserStore } from '@/store/user'
import request from '@/utils/request'
import StudentClassSwitch from './StudentClassSwitch.vue'
import { learningLocation, learningTarget, requireClassExperience, selectPathNode } from './studentLearningContext'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const location = computed(() => learningLocation(route))
const emptyExperience = () => ({ overview: {}, path: [], textbook: [], experiments: [], challenges: [], codeLabs: [] })
const experience = ref(emptyExperience())
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  experience.value = emptyExperience()
})

const overview = computed(() => experience.value.overview || {})
const unlockedCount = computed(() => experience.value.path.filter(node => node.unlocked).length)
const doneCount = computed(() => experience.value.path.filter(node => Number(node.progress) >= 100).length)
const estimatedMinutes = computed(() => Math.round(experience.value.path.reduce((sum, node) => sum + Number(node.duration || 0), 0) / 60))
const continueNode = computed(() => selectPathNode(experience.value.path, location.value?.lessonId))

function prerequisite(node) {
  const path = experience.value.path
  const previous = path[path.indexOf(node) - 1]
  return previous?.unlocked && previous.title ? '完成「' + previous.title + '」后解锁' : '请先完成前一课时'
}

const chapterGroups = computed(() => {
  const groups = []
  const byTitle = new Map()
  for (const node of experience.value.path) {
    const title = node.chapterTitle || '课程路径'
    if (!byTitle.has(title)) {
      const group = { title, nodes: [], index: groups.length + 1 }
      groups.push(group)
      byTitle.set(title, group)
    }
    byTitle.get(title).nodes.push(node)
  }
  return groups
})

const loadExperience = () => guarded(async (isCurrent) => {
  experience.value = emptyExperience()
  const target = location.value
  if (!user.isStudent || route.name !== 'LearningMap' || !target?.classId) return
  const res = await request.get(`/courses/${target.courseId}/experience`, { params: { classId: target.classId } })
  if (!isCurrent()) return
  experience.value = { ...emptyExperience(), ...requireClassExperience(res, target) }
})

const openLesson = async node => {
  if (!location.value?.classId || loading.value || loadFailed.value) return
  if (!node?.unlocked) {
    ElMessage.info(prerequisite(node))
    return
  }
  const target = { ...location.value, lessonId: node.id }
  // Preserve the selected node in the map's own browser-history entry.
  if (location.value.lessonId !== Number(node.id)) {
    const owner = user.userId
    const failure = await router.replace(learningTarget('LearningMap', target))
    if (failure || owner !== user.userId || route.name !== 'LearningMap') return
  }
  router.push(learningTarget('CourseLearn', target))
}

watch([() => user.userId, () => user.roleCode, () => location.value?.courseId, () => location.value?.classId],
  loadExperience, { immediate: true })
</script>

<style scoped src="./studyList.css"></style>
<style scoped>
.study-totals {align-items:baseline; padding-block:16px; font-size:14px}
summary {color:var(--accent);cursor:pointer;min-height:36px}
.chapter-lane {display:grid;grid-template-columns:minmax(180px,23%) minmax(0,1fr);gap:18px;border-top:1px solid var(--line-default)}
.chapter-title {padding-block:18px;display:flex;gap:10px;align-items:baseline;color:var(--text-strong);overflow-wrap:anywhere}
.chapter-title > span {color:var(--accent);font-weight:600}
.chapter-title small,.node-copy small {display:block;color:var(--text-subtle);font-size:14px;line-height:1.7}
.map-node {
  display:flex; gap:12px; justify-content:space-between; align-items:center; width:100%;
  min-height:60px; padding:12px; text-align:left; font:inherit; background:none;
  border:0; color:var(--text-strong); cursor:pointer; overflow-wrap:anywhere;
}
.map-node + .map-node {border-top:1px solid var(--line-subtle)}
.map-node.active, .map-node:not(.locked):hover {background:var(--surface-accent)}
.node-status {color:var(--accent);font-size:14px;flex:none}
.done .node-status {color:var(--positive)}
.map-node.locked,.locked .node-status {cursor:not-allowed;color:var(--text-subtle)}
@media(max-width:720px) {
  .chapter-lane {grid-template-columns:minmax(0,1fr);gap:0}
  .chapter-title {padding-block:14px}
  .chapter-title small {display:inline;margin-left:10px}
}
</style>
