<template>
  <section
    class="course-graph"
    data-testid="course-knowledge-graph"
    aria-label="课程知识图谱"
  >
    <header class="graph-head">
      <div>
        <h2>知识图谱</h2>
        <p v-if="graph.nodes.length">
          {{ graph.nodes.length }} 个知识点 ·
          {{ graph.relations.length }} 条关系
        </p>
      </div>
      <div class="graph-actions">
        <el-button @click="showExample = true">算法双语示例</el-button>
        <el-button
          v-if="canManage && !running"
          type="primary"
          :loading="submitting"
          @click="generate"
          >{{ generateLabel }}</el-button
        >
        <el-button v-if="canManage && running" :loading="stopping" @click="stop"
          >停止生成</el-button
        >
      </div>
    </header>

    <el-alert
      v-if="error"
      :title="error"
      type="error"
      :closable="false"
      show-icon
    >
      <el-button v-if="!forbidden" link @click="load">重新加载</el-button>
    </el-alert>
    <p v-if="running" class="graph-status" role="status">
      正在逐片段处理全部可用课程资料<span v-if="progressTotal"
        >，已处理 {{ progressCurrent }}/{{ progressTotal }} 个资料片段</span
      >。可以离开页面，稍后返回查看。
    </p>
    <el-alert
      v-else-if="jobError"
      :title="jobError"
      type="warning"
      :closable="false"
      show-icon
    />
    <p v-if="!running && retryable && savedChunks" class="graph-status">
      已保存 {{ savedChunks }}/{{ progressTotal }} 个资料片段，可继续生成。
    </p>
    <el-alert
      v-if="graph.stale"
      title="部分课程资料已更新，当前图谱仅展示仍可访问的来源。"
      type="info"
      :closable="false"
    />
    <p v-if="sourceSummary" class="graph-source-summary">{{ sourceSummary }}</p>

    <div v-loading="loading" class="graph-content">
      <el-empty
        v-if="!loading && !error && !graph.nodes.length"
        :description="emptyDescription"
      />
      <template v-if="graph.nodes.length">
        <div class="graph-controls">
          <el-input
            v-model="search"
            clearable
            placeholder="搜索知识点"
            aria-label="搜索知识点"
          />
          <el-select v-model="layout" aria-label="图谱布局" @change="arrange">
            <el-option label="环形布局" value="circle" />
            <el-option label="网格布局" value="grid" />
          </el-select>
          <el-button @click="resetView">重置视图</el-button>
          <el-button v-if="selectedId" link @click="selectedId = ''"
            >清除节点筛选</el-button
          >
        </div>
        <div v-if="search.trim()" class="search-matches">
          <el-button
            v-for="node in matchingNodes"
            :key="node.id"
            size="small"
            @click="selectNode(node.id)"
            >{{ node.label }}</el-button
          >
          <span v-if="!matchingNodes.length">未找到匹配知识点</span>
        </div>
        <div class="graph-layout">
          <div class="graph-stage" aria-label="知识点关系画布">
            <VueFlow
              ref="flow"
              v-model:nodes="flowNodes"
              :edges="flowEdges"
              :min-zoom="0.1"
              :max-zoom="3"
              fit-view-on-init
              :nodes-draggable="true"
              :pan-on-drag="true"
              @node-click="selectNode($event.node.id)"
              @pane-click="selectedId = ''"
            />
          </div>
          <aside class="graph-details">
            <template v-if="selectedNode">
              <h3>{{ selectedNode.label }}</h3>
              <p class="node-description">
                {{ selectedNode.description || '查看关联关系与参考资料。' }}
              </p>
              <el-button type="primary" plain @click="askAboutNode"
                >围绕此知识点提问</el-button
              >
              <RagCitations
                :course-id="courseId"
                :citations="selectedNode.citations || []"
              />
            </template>
            <h3>{{ selectedNode ? '关联关系' : '关系明细' }}</h3>
            <el-empty
              v-if="!visibleRelations.length"
              description="暂无关联关系"
              :image-size="45"
            />
            <article
              v-for="relation in visibleRelations"
              :key="
                relation.id ||
                `${relation.source}-${relation.target}-${relation.label}`
              "
              class="relation-row"
            >
              <button @click="selectNode(relation.source)">
                {{ nodeLabel(relation.source) }}
              </button>
              <span>{{ relation.label || '关联' }} →</span>
              <button @click="selectNode(relation.target)">
                {{ nodeLabel(relation.target) }}
              </button>
              <RagCitations
                v-if="selectedNode"
                :course-id="courseId"
                :citations="relation.citations || []"
              />
            </article>
          </aside>
        </div>
      </template>
    </div>

    <el-dialog
      v-model="showExample"
      title="算法双语示例"
      width="min(1250px, 96vw)"
      destroy-on-close
    >
      <p class="example-note">
        此预设示例用于体验图谱交互。当前课程生成结果展示在课程知识图谱中。
      </p>
      <AlgorithmBilingualGraph />
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { VueFlow } from '@vue-flow/core'
import '@vue-flow/core/dist/style.css'
import '@vue-flow/core/dist/theme-default.css'
import { useUserStore } from '@/store/user'
import { useAssistant } from '@/composables/useAssistant'
import {
  cancelCourseGraph,
  generateCourseGraph,
  getCourseGraph,
} from '@/api/courseGraph'
import AlgorithmBilingualGraph from './AlgorithmBilingualGraph.vue'
import RagCitations from './RagCitations.vue'

const props = defineProps({ courseId: { type: Number, required: true } })
const user = useUserStore(),
  router = useRouter(),
  assistant = useAssistant()
const graph = ref({ nodes: [], relations: [], canManage: false })
const loading = ref(false),
  submitting = ref(false),
  stopping = ref(false)
const error = ref(''),
  forbidden = ref(false),
  search = ref(''),
  selectedId = ref('')
const layout = ref('circle'),
  flow = ref(null),
  flowNodes = ref([]),
  showExample = ref(false)
let version = 0,
  timer = null,
  controller = null
const job = computed(() => graph.value.job || {})
const running = computed(() =>
  ['RUNNING', 'PENDING', 'QUEUED', 'GENERATING'].includes(
    String(job.value.status || graph.value.status || '').toUpperCase(),
  ),
)
const canManage = computed(
  () => user.isTeacher && graph.value.canManage === true,
)
const retryable = computed(() => ['FAILED', 'INTERRUPTED', 'CANCELLED'].includes(job.value.status))
const savedChunks = computed(() => Number(job.value.savedChunks || 0))
const generateLabel = computed(() => retryable.value
  ? (savedChunks.value ? '继续生成' : '重新生成')
  : (graph.value.nodes.length ? '更新知识图谱' : '生成知识图谱'))
const emptyDescription = computed(() => {
  if (running.value) return '图谱生成中'
  if (!canManage.value) return '当前课程暂无已开放的知识图谱'
  if (retryable.value && savedChunks.value) return '已保存部分进度，点击继续生成完成知识图谱。'
  if (retryable.value) return '上次生成未完成，点击重新生成。'
  if (job.value.status === 'COMPLETED') return '已处理全部可用资料，未提取到知识点，可更新资料后重新生成。'
  return '点击生成知识图谱，使用课程中已处理完成的资料。'
})
const jobError = computed(() =>
  ['FAILED', 'INTERRUPTED', 'CANCELLED'].includes(
    String(job.value.status).toUpperCase(),
  )
    ? job.value.error ||
      job.value.errorMessage ||
      (job.value.status === 'CANCELLED'
        ? '图谱生成已停止，可以重新生成。'
        : '图谱生成未完成，请重新生成。')
    : '',
)
const progressCurrent = computed(() =>
  Number(
    job.value.currentChunk ?? job.value.current_chunk ?? job.value.current ?? 0,
  ),
)
const progressTotal = computed(() =>
  Number(
    job.value.totalChunks ?? job.value.total_chunks ?? job.value.total ?? 0,
  ),
)
const sourceSummary = computed(() => {
  if (!graph.value.generatedAt && !graph.value.nodes.length) return ''
  const summary = graph.value.sourceSummary
  if (typeof summary === 'string') return summary
  if (!summary || typeof summary !== 'object') return ''
  const included =
    summary.includedChunks ?? summary.included_chunks ?? summary.included ?? 0
  const available =
    summary.availableChunks ??
    summary.available_chunks ??
    summary.available ??
    included
  const docs =
    summary.includedDocuments ?? summary.includedDocs ?? summary.included_docs
  const processing =
    summary.processingDocuments ??
    summary.processingDocs ??
    summary.processing_docs ??
    0
  return `${docs == null ? '' : `已使用 ${docs} 份资料，`}已覆盖片段 ${included}/${available}${summary.truncated ? '，本次采用部分片段生成' : ''}${processing ? `，另有 ${processing} 份资料正在处理` : ''}`
})
const selectedNode = computed(() =>
  graph.value.nodes.find(
    (node) => String(node.id) === String(selectedId.value),
  ),
)
const matchingNodes = computed(() =>
  graph.value.nodes
    .filter((node) =>
      `${node.label} ${node.description || ''}`
        .toLowerCase()
        .includes(search.value.trim().toLowerCase()),
    )
    .slice(0, 30),
)
const visibleRelations = computed(() =>
  graph.value.relations.filter(
    (relation) =>
      !selectedId.value ||
      String(relation.source) === String(selectedId.value) ||
      String(relation.target) === String(selectedId.value),
  ),
)
const nodeLabel = (id) =>
  graph.value.nodes.find((node) => String(node.id) === String(id))?.label ||
  '知识点'
const flowEdges = computed(() =>
  graph.value.relations.map((relation, index) => ({
    id: String(relation.id || `relation-${index}`),
    source: String(relation.source),
    target: String(relation.target),
    label: relation.label || '关联',
    style: {
      stroke: 'var(--accent)',
      opacity:
        !selectedId.value ||
        relation.source === selectedId.value ||
        relation.target === selectedId.value
          ? 1
          : 0.2,
    },
    labelStyle: { fill: 'var(--text-body)', fontSize: '11px' },
  })),
)

function arrange() {
  const nodes = graph.value.nodes
  const columns = Math.ceil(Math.sqrt(nodes.length))
  const extent =
    (Math.floor(Math.sqrt(Math.max(0, nodes.length - 1) / 8)) + 1) * 250
  flowNodes.value = nodes.map((node, index) => {
    const ring = Math.floor(Math.sqrt(index / 8))
    const ringStart = 8 * ring * ring
    const ringCount = Math.min(8 * (2 * ring + 1), nodes.length - ringStart)
    const radius = (ring + 1) * 250
    const angle = ((index - ringStart) * 2 * Math.PI) / ringCount
    const position =
      layout.value === 'grid'
        ? { x: (index % columns) * 230, y: Math.floor(index / columns) * 110 }
        : {
            x: extent + radius * Math.cos(angle),
            y: extent + radius * Math.sin(angle),
          }
    return {
      id: String(node.id),
      label: node.label,
      data: { label: node.label },
      position,
    }
  })
  nextTick(resetView)
}
function resetView() {
  flow.value?.fitView({ padding: 0.2, duration: 200 })
}
function selectNode(id) {
  selectedId.value = String(id)
  nextTick(() =>
    flow.value?.fitView({
      nodes: [String(id)],
      padding: 0.4,
      minZoom: 0.8,
      maxZoom: 1.2,
      duration: 200,
    }),
  )
}
function askAboutNode() {
  if (!selectedNode.value) return
  assistant.stateFor({ courseId: props.courseId }).draft =
    `请结合本课程资料解释“${selectedNode.value.label}”，并说明它与相关知识点的关系。`
  router.push({
    path: '/knowledge-base',
    query: { courseId: String(props.courseId) },
  })
}
function schedule() {
  clearTimeout(timer)
  if (running.value) timer = setTimeout(() => load(false), 1200)
}
async function load(initial = true) {
  clearTimeout(timer)
  const current = version,
    courseId = props.courseId
  controller?.abort()
  controller = new AbortController()
  if (initial) loading.value = true
  error.value = ''
  forbidden.value = false
  try {
    const result = await getCourseGraph(courseId, { signal: controller.signal })
    if (current !== version || courseId !== props.courseId) return
    const previous = JSON.stringify(graph.value.nodes)
    graph.value = {
      ...result,
      nodes: Array.isArray(result.nodes) ? result.nodes : [],
      relations: Array.isArray(result.relations) ? result.relations : [],
    }
    if (JSON.stringify(graph.value.nodes) !== previous) arrange()
    if (!selectedNode.value) selectedId.value = ''
    schedule()
  } catch (problem) {
    if (current !== version || problem.code === 'ERR_CANCELED') return
    graph.value = { nodes: [], relations: [], canManage: false }
    flowNodes.value = []
    selectedId.value = ''
    error.value =
      problem?.response?.data?.msg ||
      problem.message ||
      '知识图谱读取失败，请重试'
    forbidden.value =
      String(problem?.response?.status || problem.code) === '403'
  } finally {
    if (current === version) loading.value = false
  }
}
async function generate() {
  const current = version,
    courseId = props.courseId
  submitting.value = true
  error.value = ''
  try {
    const requestId =
      globalThis.crypto?.randomUUID?.() ||
      `${Date.now()}-${Math.random().toString(36).slice(2)}`
    const created = await generateCourseGraph(courseId, requestId)
    if (current !== version || courseId !== props.courseId) return
    graph.value = { ...graph.value, job: created.job || created }
    await load(false)
  } catch (problem) {
    if (current === version)
      error.value =
        problem?.response?.data?.msg ||
        problem.message ||
        '无法开始生成，请重试'
  } finally {
    if (current === version) submitting.value = false
  }
}
async function stop() {
  if (!job.value.id) return
  const current = version,
    courseId = props.courseId,
    jobId = job.value.id
  stopping.value = true
  try {
    await cancelCourseGraph(courseId, jobId)
    if (current === version && courseId === props.courseId) await load(false)
  } catch (problem) {
    if (current === version)
      error.value =
        problem?.response?.data?.msg || problem.message || '停止失败，请重试'
  } finally {
    if (current === version) stopping.value = false
  }
}
watch(
  () => props.courseId,
  () => {
    version++
    selectedId.value = ''
    search.value = ''
    submitting.value = false
    stopping.value = false
    graph.value = { nodes: [], relations: [], canManage: false }
    flowNodes.value = []
    load()
  },
  { immediate: true },
)
onBeforeUnmount(() => {
  version++
  clearTimeout(timer)
  controller?.abort()
})
</script>

<style scoped>
.course-graph {
  min-width: 0;
}
.graph-head,
.graph-actions,
.graph-controls {
  display: flex;
  gap: 12px;
  align-items: center;
  flex-wrap: wrap;
}
.graph-head {
  justify-content: space-between;
  margin-bottom: 18px;
}
.graph-head h2 {
  margin: 0;
}
.graph-head p,
.graph-source-summary,
.graph-status,
.example-note {
  color: var(--text-muted);
}
.graph-actions .el-button + .el-button {
  margin-left: 0;
}
.graph-controls {
  margin: 18px 0;
}
.graph-controls .el-input {
  width: min(280px, 100%);
}
.graph-controls .el-select {
  width: 150px;
}
.graph-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 310px;
  gap: 18px;
}
.graph-stage {
  height: 570px;
  border: 1px solid var(--line-default);
  border-radius: var(--radius-lg);
  background: var(--surface-base);
}
.graph-details {
  min-width: 0;
  max-height: 570px;
  overflow: auto;
  padding: 16px;
  border: 1px solid var(--line-default);
  border-radius: var(--radius-lg);
  background: var(--surface-base);
}
.graph-details h3 {
  margin: 0 0 14px;
}
.graph-details h3:not(:first-child) {
  margin-top: 24px;
}
.node-description {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: 1.7;
}
.relation-row {
  margin: 12px 0;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line-default);
  overflow-wrap: anywhere;
}
.relation-row button {
  border: 0;
  background: transparent;
  color: var(--accent);
  padding: 3px;
  cursor: pointer;
  font: inherit;
}
.search-matches {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
:deep(.vue-flow__node-default) {
  background: var(--surface-base);
  color: var(--text-strong);
  border-color: var(--accent);
  border-radius: 9px;
  overflow-wrap: anywhere;
}
@media (max-width: 950px) {
  .graph-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .graph-stage {
    height: 460px;
  }
  .graph-details {
    max-height: none;
  }
}
@media (max-width: 600px) {
  .graph-head {
    align-items: flex-start;
  }
  .graph-controls {
    gap: 8px;
  }
  .graph-stage {
    height: 390px;
  }
  .graph-actions {
    gap: 6px;
  }
}
</style>
