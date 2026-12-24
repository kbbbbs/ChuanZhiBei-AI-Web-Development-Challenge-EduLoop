<template>
  <div class="document-actions">
    <el-button link type="primary" @click="emit('preview')">查看出处</el-button>
    <el-button v-if="canWrite" link @click="emit('review')">查看与修改</el-button>
    <el-button v-else link @click="emit('review')">查看内容</el-button>
    <el-dropdown trigger="click" placement="bottom-end">
      <el-button link :aria-label="(document.title || document.file_name) + '的更多操作'">
        更多<el-icon aria-hidden="true"><ArrowDown /></el-icon>
      </el-button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item @click="details = true">索引详情</el-dropdown-item>
          <el-dropdown-item @click="emit('download')">下载</el-dropdown-item>
          <template v-if="canWrite">
            <el-dropdown-item v-if="!active && !retryInRow" :disabled="busy" divided
              @click="emit('retry',{pages:[], forceOcr:false})">重新解析全部</el-dropdown-item>
            <el-dropdown-item v-if="!active && hasIndex && !reindexInRow" :disabled="busy"
              @click="emit('reindex')">重建向量索引</el-dropdown-item>
            <el-dropdown-item divided :disabled="busy" @click="emit('remove')">删除</el-dropdown-item>
          </template>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
    <el-dialog v-if="details" v-model="details" title="索引详情" width="min(440px, 92vw)" append-to-body>
      <strong class="index-name">{{ document.title || document.file_name }}</strong>
      <dl class="index-details">
        <dt>资料版本</dt><dd>{{ document.document_version ?? document.documentVersion ?? '未知' }}</dd>
        <dt>索引版本</dt><dd>{{ document.active_index_version || '暂无' }}</dd>
        <dt>出处片段</dt><dd>{{ document.chunk_count ?? '未知' }}</dd>
        <dt>向量索引</dt><dd>{{ indexLabel }}</dd>
      </dl>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { ArrowDown } from '@element-plus/icons-vue'
import { isProcessingActive, processingStage } from '@/utils/documentProcessing'

const props = defineProps({
  document: { type:Object, required:true }, job:Object, busy:Boolean, canWrite:Boolean,
})
const emit = defineEmits(['preview','review','download','remove','retry','reindex'])
const details = ref(false)
const active = computed(() => isProcessingActive(props.document, props.job))
const hasIndex = computed(() => !!props.document.active_index_version || Number(props.document.chunk_count) > 0)
const retryInRow = computed(() => ['FAILED','PARTIAL'].includes(processingStage(props.document, props.job)))
const embedding = computed(() => props.document.embedding_status ?? props.document.embeddingStatus)
const reindexInRow = computed(() =>
  ['provider_unavailable','configuration_incomplete'].includes(embedding.value))
const indexLabel = computed(() => ({
  indexed:'已建立', pending:'处理中', not_configured:'未启用',
  configuration_incomplete:'配置不完整', provider_unavailable:'服务暂不可用',
})[embedding.value] || '状态待确认')
</script>

<style scoped>
.document-actions { display:grid; grid-template-columns:repeat(3,max-content); gap:14px; align-items:center; }
.document-actions .el-button { margin:0; padding:0; min-height:32px; font-size:14px; }
.document-actions .el-icon { margin-left:3px; }
.index-name { display:block; color:var(--text-strong); overflow-wrap:anywhere; }
.index-details { display:grid; grid-template-columns:6em minmax(0,1fr); gap:14px; margin:20px 0 4px; }
.index-details dt { color:var(--text-subtle); }
.index-details dd { margin:0; overflow-wrap:anywhere; }
@container (max-width: 760px) {
  .document-actions { justify-content:space-between; gap:6px; }
  .document-actions .el-button { min-height:40px; }
}
</style>
