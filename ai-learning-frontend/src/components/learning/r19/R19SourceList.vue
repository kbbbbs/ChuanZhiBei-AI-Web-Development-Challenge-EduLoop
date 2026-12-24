<template>
  <div v-if="origins?.length" class="sources">
    <span v-if="origins.some(origin => origin.type === 'teaching-example')">自编教学示例</span>
    <span v-for="(origin, index) in references" :key="index" class="reference">
      <el-button v-if="origin.sourcePage || origin.sourceChunkId" link type="primary" :disabled="disabled" @click="emit('locate', origin)">
        查看资料出处{{ references.length > 1 ? index + 1 : '' }}
      </el-button>
      <span v-else>资料位置待核对</span>
    </span>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { documentContext } from '@/views/teacher/courseHandoff'

const props = defineProps({ origins: Array, disabled: Boolean })
const emit = defineEmits(['locate'])
const references = computed(() => (props.origins || []).filter(item => item.type === 'reference')
  .map(({ documentId, documentVersion, locator }) => documentContext({
    documentId, documentVersion,
    sourcePage: locator?.kind === 'page' ? locator.page : undefined,
    sourceChunkId: locator?.kind === 'chunk' ? locator.chunkId : undefined,
  })))
</script>

<style scoped>
.sources { display: flex; gap: 12px; align-items: center; max-width: 100%; overflow-x: auto; padding-block: 5px;
  font-size: var(--el-font-size-small); color: var(--el-text-color-secondary); }
.sources > span { flex: none; white-space: nowrap; }
.reference { display: inline-flex; align-items: center; padding-inline: 4px; }
.reference + .reference { border-inline-start: 1px solid var(--line-default); padding-inline-start: 12px; }
</style>
