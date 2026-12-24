<template>
  <div class="recommendation-page workspace-page">
    <PageHeader title="智能推荐">
      <template #actions>
        <span class="rule">按规则评分推荐</span>
        <el-button type="primary" :loading="loading" @click="loadRecommendations">
          <el-icon class="el-icon--left"><Refresh /></el-icon>
          刷新
        </el-button>
      </template>
    </PageHeader>

    <ErrorNotice
      v-if="loadFailed"
      title="推荐未加载"
      message="推荐服务暂时不可用，请稍后重试。"
      retry-label="重新加载"
      :busy="loading"
      @retry="loadRecommendations"
    />

    <section class="filter-row" aria-label="筛选推荐">
      <div role="radiogroup" aria-label="推荐类型" class="types">
        <label v-for="(label,type) in types" :key="type">
          <input type="radio" name="recommend" :value="type" v-model="recommendType" @change="loadRecommendations" />
          {{ label }}
        </label>
      </div>
      <small v-if="profileTags.length">{{ profileTags.join(' · ') }}</small>
    </section>
    <div v-loading="loading" class="study-list">
      <AppEmpty v-if="!loading && !items.length && !loadFailed" description="暂无推荐结果" />
      <article v-for="item in visibleItems" :key="item.id" class="study-line">
        <div class="study-copy">
          <small>{{ types[item.type] }}<template v-if="item.subtitle"> · {{ item.subtitle }}</template></small>
          <h2>{{ item.title }}</h2>
          <p>{{ item.reason || item.description }}</p>
          <details v-if="scoreFactors(item,item.type).length || (item.description && item.description !== item.reason)">
            <summary>查看详情</summary>
            <p v-if="item.reason && item.description !== item.reason">{{ item.description }}</p>
            <p>{{ scoreFactors(item,item.type).map(f=>f.label+' '+f.value).join(' · ') }}</p>
          </details>
        </div>
        <div class="study-actions">
          <small v-if="item.score != null">推荐分 {{ Math.round(item.score) }}</small>
          <el-button v-if="canVisit(item)" @click="router.push(item.targetUrl)">{{ item.actionText || '查看' }}</el-button>
          <span v-else>目标暂不可用</span>
        </div>
      </article>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import AppEmpty from '@/components/AppEmpty.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
import { useGuardedLoad } from '@/composables/useGuardedLoad'
import { getMyRecommendations } from '@/api/recommendation'
import { requireSuccess } from '@/utils/apiHelpers'

const router = useRouter()
const recommendType = ref('all')
const { loading, loadFailed, guarded } = useGuardedLoad(() => {
  items.value = []
  profileTags.value = []
})
const items = ref([])
const profileTags = ref([])
const types = { all:'全部', course:'课程', lesson:'课时', exercise:'练习', paper:'论文' }
const visibleItems = computed(() => items.value.filter(item => recommendType.value === 'all' || item.type === recommendType.value))
function canVisit(item) {
  if (typeof item.targetUrl !== 'string' || !item.targetUrl.startsWith('/') || item.targetUrl.startsWith('//')) return false
  const target = router.resolve(item.targetUrl)
  return target.matched.length && !target.path.includes('..') && !target.path.includes('\\') &&
    !['NotFound','Forbidden'].includes(target.name)
}

function loadRecommendations() {
  return guarded(async (isCurrent) => {
    const res = requireSuccess(await getMyRecommendations({
      type: recommendType.value,
      limit: 24
    }))
    if (!isCurrent()) return
    const data = res.data || {}
    items.value = Array.isArray(data.items) ? data.items : []
    profileTags.value = Array.isArray(data.profileTags) ? data.profileTags : []
  })
}

function scoreFactors(item, type) {
  const meta = item.meta || {}
  const factors = []
  if (type === 'course') {
    if (meta.rating) factors.push({ label: '评分', value: meta.rating })
    if (meta.studentCount !== undefined) factors.push({ label: '学习人数', value: meta.studentCount })
    if (meta.difficulty) factors.push({ label: '难度', value: meta.difficulty })
  } else if (type === 'lesson') {
    if (meta.progress !== undefined) factors.push({ label: '进度', value: `${meta.progress}%` })
    if (meta.duration) factors.push({ label: '时长', value: `${Math.max(1, Math.round(Number(meta.duration) / 60))} 分钟` })
  } else if (type === 'exercise') {
    if (meta.difficulty) factors.push({ label: '难度', value: meta.difficulty })
    if (meta.courseId) factors.push({ label: '课程', value: `#${meta.courseId}` })
  } else if (type === 'paper') {
    if (meta.citationCount !== undefined) factors.push({ label: '引用', value: meta.citationCount })
    if (meta.year) factors.push({ label: '年份', value: meta.year })
  }
  return factors.slice(0, 4)
}

onMounted(() => {
  loadRecommendations()
})
</script>

<style scoped src="./studyList.css"></style>
<style scoped>
.filter-row, .types {display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.filter-row {justify-content:space-between}
.rule, .filter-row small {font-size:14px;color:var(--text-subtle)}
.types label {min-height:44px;display:flex;align-items:center;gap:5px;cursor:pointer}
.types input {margin:0;accent-color:var(--accent)}
.types label:has(:checked) {color:var(--accent);font-weight:600}
@media(max-width:480px) {
  .types {gap:2px;justify-content:space-between;width:100%;font-size:14px}
  .types label {gap:2px}
}
</style>
