<template>
  <div class="document-processing-status" :data-testid="`processing-status-${documentIdOf(document)}`" aria-live="polite">
    <div class="status-summary">
      <span class="status-label" :class="tagType">{{ label }}</span>
      <span v-if="total > 0 && completed != null" class="count">可用{{ unit }}：{{ completed }}/{{ total }}</span>
    </div>
    <el-progress v-if="active" :percentage="percentage" :stroke-width="6" />
    <p v-if="missing.length" class="processing-warning">缺失{{ unit }}：{{ missing.join('、') }}</p>
    <div v-if="textOnly" class="processing-detail">
      关键词检索可用
      <template v-if="vectorIssue">
        <strong class="processing-warning"> · 向量索引未就绪</strong>
        <div v-if="canWrite">联系管理员检查向量服务，恢复后重建索引。</div>
      </template>
      <template v-else> · 未启用语义向量</template>
    </div>
    <p v-if="pendingEdits.length" class="processing-warning">已保存 {{ pendingEdits.length }} {{ unit }}修改，检索仍使用原内容</p>
    <p v-if="error" class="processing-error">{{ error }}</p>
    <p v-else-if="failureMessage" class="processing-error">{{ failureMessage }}</p>
    <div v-if="canWrite" class="processing-actions">
      <el-button v-if="active && jobId" size="small" :disabled="busy || cancelRequested" :loading="busy" @click="$emit('cancel')">{{ cancelRequested ? '等待取消' : '取消处理' }}</el-button>
      <el-button v-if="!active && pendingEdits.length" size="small" type="primary" :disabled="busy" @click="$emit('apply-edits')">更新检索内容</el-button>
      <el-button v-if="!active && missing.length" size="small" :disabled="busy" @click="$emit('retry', { pages: missing, forceOcr: false })">重试失败{{ unit }}</el-button>
      <el-button v-if="!active && ['FAILED','PARTIAL'].includes(phase)" size="small" :disabled="busy" @click="$emit('retry', { pages: [], forceOcr: false })">重新解析全部</el-button>
      <el-button v-if="!active && hasIndex && vectorIssue" size="small" :disabled="busy" @click="$emit('reindex')">重建向量索引</el-button>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { documentIdOf, jobIdOf, isPagedDocument, processingStage, processingDocumentState, isProcessingActive, pageNumbers, processingError, processingVersionOf } from '@/utils/documentProcessing'
const props = defineProps({ document: { type: Object, required: true }, job: { type: Object, default: null }, canWrite: Boolean, busy: Boolean, error: { type: String, default: '' } })
defineEmits(['cancel', 'retry', 'reindex', 'apply-edits'])
const phase = computed(() => processingStage(props.document, props.job))
const state = computed(() => processingDocumentState(props.document, props.job))
const active = computed(() => isProcessingActive(props.document, props.job))
const jobId = computed(() => props.job?.jobId || props.job?.id || jobIdOf(props.document))
const cancelRequested = computed(() => !!(props.job?.cancelRequested || props.job?.cancel_requested))
const unit = computed(() => {
  const activeVersion = Number(props.document.document_version || props.document.documentVersion || 1)
  if (processingVersionOf(props.document, props.job) !== activeVersion) return '位置'
  return isPagedDocument(props.document) ? '页' : '段'
})
const total = computed(() => Number(props.job?.totalPages ?? props.job?.total_pages ?? props.document.page_count ?? 0))
const completed = computed(() => {
  const count = props.job?.completedPages ?? props.job?.completed_pages
  if (count != null) return count
  // A legacy course document may have a current index but no surviving job.
  // Only infer coverage from the backend's explicit list for the active version.
  if (props.job || props.error || unit.value === '位置' || !hasIndex.value ||
      !['COMPLETED','PARTIAL'].includes(phase.value) || !Array.isArray(props.document.unindexed_pages)) return null
  const pages = missing.value
  if (pages.some(page => page > total.value) || (phase.value === 'PARTIAL' && !pages.length)) return null
  return total.value - pages.length
})
const missing = computed(() => pageNumbers(props.job?.failedPages ?? props.document.unindexed_pages))
const pendingEdits = computed(() => pageNumbers(props.document.pending_edit_pages))
const percentage = computed(() => Math.max(0, Math.min(100, Number(props.job?.progress ?? props.document.parse_progress ?? 0) || 0)))
const hasIndex = computed(() => !!props.document.active_index_version || Number(props.document.chunk_count) > 0)
// A completed processing job does not imply that vector generation succeeded.
const vectorStatus = computed(() => props.document.embedding_status ?? props.document.embeddingStatus)
const vectorIssue = computed(() => ['provider_unavailable', 'configuration_incomplete'].includes(vectorStatus.value))
const textOnly = computed(() => ['COMPLETED', 'PARTIAL'].includes(phase.value) &&
  ['READY', 'PARTIAL'].includes(state.value) && Number(props.document.chunk_count) > 0 &&
  (vectorIssue.value || vectorStatus.value === 'not_configured'))
const failureMessage = computed(() => processingError(props.job?.errorCode || props.job?.error_code || props.document.error_code))
const label = computed(() => {
  if (active.value && cancelRequested.value) return '正在取消，等待当前处理结束'
  if (!active.value && state.value === 'PARTIAL') return '部分可用'
  if (textOnly.value) return '正文可以使用'
  return { QUEUED: '排队等待处理', PARSING: '正在提取原文', OCR: '正在识别图中文字', CHUNKING: '正在整理出处片段', EMBEDDING: '正在建立检索索引', COMPLETED: '可以使用', FAILED: '处理失败', CANCELLED: '已取消', PARTIAL: '部分可用' }[phase.value] || '状态待确认'
})
const tagType = computed(() => phase.value === 'FAILED' ? 'danger' : phase.value === 'CANCELLED' ? 'info' : state.value === 'PARTIAL' || active.value ? 'warning' : state.value === 'READY' ? 'success' : 'info')
</script>

<style scoped>
.document-processing-status { min-width: 0; }
.status-summary { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 10px; }
.status-label { display: inline-flex; align-items: center; gap: 6px; }
.status-label::before { content: ''; width: 7px; height: 7px; flex: none; background: currentColor; border-radius: 50%; }
.status-label.success { color: var(--positive); }
.status-label.warning { color: var(--caution); }
.status-label.danger { color: var(--critical); }
.count { color: var(--text-subtle); font-variant-numeric: tabular-nums; }
.document-processing-status .el-progress { margin-top: 10px; max-width: 230px; }
.processing-detail,.processing-warning,.processing-error { margin: 6px 0; font-size: 13px; line-height: 1.6; white-space: normal; }
.processing-detail { color: var(--text-subtle); }.processing-warning { color: var(--caution); }.processing-error { color: var(--critical); }
.processing-actions:empty {display:none;}.processing-actions { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }.processing-actions .el-button + .el-button { margin-left: 0; }
</style>
