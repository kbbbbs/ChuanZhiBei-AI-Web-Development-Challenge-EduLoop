<template>
  <section ref="preview" class="preparation-source-preview" aria-label="资料出处" tabindex="-1" data-testid="preparation-source-preview">
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="!file" role="status">正在核对资料与版本…</p>
    <template v-else>
      <div class="source-header">
        <h2>{{ file.title || file.file_name || '资料出处' }}</h2>
        <span>版本 {{ file.documentVersion }}<template v-if="page"> · 第 {{ page }} 页</template> · 只读</span>
      </div>
      <details v-if="excerpt" class="source-excerpt" :open="!page || excerpt.length <= 180">
        <summary>备课引用片段</summary>
        <p>{{ excerpt }}</p>
      </details>
      <DocumentPageReview v-if="page" :document="file" :initial-page="page" source-preview />
      <p v-else role="status">原文片段没有可核对的页码，仅展示授权片段。</p>
    </template>
  </section>
</template>

<script setup>
import { onMounted, ref, shallowRef, watch } from 'vue'
import DocumentPageReview from '@/components/knowledge/DocumentPageReview.vue'
import { currentCourseLibrary, listCourseLibraryDocuments, getDocument, getReferencedChunk, unwrapRag, ragList } from '@/api/rag'
import { documentIdOf } from '@/utils/documentProcessing'
import { documentContext, positiveId } from './courseHandoff'

const props = defineProps({ courseId: Number, target: { type: Object, required: true } })
const preview = ref(null)
const file = shallowRef(null)
const page = ref(null)
const excerpt = ref('')
const error = ref('')
onMounted(() => {
  preview.value?.focus({ preventScroll: true })
  preview.value?.scrollIntoView({ block: 'nearest' })
})

watch([() => props.courseId, () => props.target], async ([courseId, target], _, onCleanup) => {
  const request = new AbortController()
  onCleanup(() => request.abort())
  file.value = null
  page.value = null
  excerpt.value = ''
  error.value = ''
  const source = documentContext(target)
  const { documentId, documentVersion, sourcePage, sourceChunkId } = source
  if (!documentVersion || !(sourcePage || sourceChunkId)) {
    error.value = '原出处缺少可核对的版本、页码或片段，请返回原备课更换引用。'
    return
  }
  try {
    let row
    if (courseId) {
      const kb = unwrapRag(await currentCourseLibrary(courseId))
      if (request.signal.aborted) return
      if (kb?.id) row = ragList(await listCourseLibraryDocuments(kb.id)).find(item => documentIdOf(item) === documentId)
    } else {
      row = unwrapRag(await getDocument(documentId))
    }
    if (request.signal.aborted) return
    if (!row || documentIdOf(row) !== documentId) {
      error.value = '资料已移除或不可访问，请返回原备课更换引用。'
      return
    }
    if (String(row.document_version ?? row.documentVersion) !== documentVersion) {
      error.value = '资料已更新，原出处版本不可用，请返回原备课核对。'
      return
    }
    const hit = sourceChunkId ? await getReferencedChunk(source, request.signal) : null
    if (request.signal.aborted) return
    excerpt.value = hit?.content?.trim() || ''
    page.value = Number(positiveId(hit?.page) || sourcePage) || null
    if (!page.value && !excerpt.value) {
      error.value = '授权片段为空，且没有可核对的原页。'
      return
    }
    // A pending replacement can have a different processing_version. Only pass the cited version.
    file.value = { id: documentId, documentVersion, title: row.title || hit?.title, file_name: row.file_name }
  } catch {
    if (!request.signal.aborted) error.value = '原出处已不可用或当前账号无权访问，请返回原备课核对。'
  }
}, { immediate: true })
</script>

<style scoped>
.preparation-source-preview { min-width: 0; padding: clamp(12px, 2vw, 24px); border: 1px solid var(--line-subtle); border-radius: var(--radius-lg); background: var(--surface-base); overflow-wrap: anywhere; }
.preparation-source-preview:focus { outline: none; }
.source-header { display: flex; flex-wrap: wrap; align-items: baseline; justify-content: space-between; gap: 8px 16px; margin-bottom: 16px; }
.source-header h2 { font-size: 18px; margin: 0; }
.source-header span { color: var(--text-subtle); font-size: 13px; }
.source-excerpt { margin-bottom: 20px; padding: 12px 16px; border-radius: var(--radius-md); background: var(--surface-accent); }
.source-excerpt summary { cursor: pointer; color: var(--accent); font-weight: 600; }
.source-excerpt p { white-space: pre-wrap; line-height: 1.75; margin: 8px 0 0; }
</style>
