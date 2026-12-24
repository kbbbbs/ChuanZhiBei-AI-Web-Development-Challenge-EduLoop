<template>
  <el-dialog :model-value="modelValue" :title="restore ? '预览历史恢复' : '预览 AI 改写'" top="8vh" width="min(890px, calc(100% - 24px))"
    destroy-on-close @update:model-value="emit('update:modelValue', $event)">
    <p class="change-target">{{ label }}</p>
    <template v-if="!restore && !preview">
      <el-form label-position="top">
        <el-form-item v-if="targets?.length > 1" label="选择本章要改写的课时">
          <el-checkbox-group v-model="selected">
            <el-checkbox v-for="target in targets" :key="target.lessonKey" :value="target.lessonKey">{{ target.title }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="改写指令">
        <el-input v-model="instruction" type="textarea" :rows="4" maxlength="4000" show-word-limit aria-label="改写指令"
          placeholder="说明想改的内容，以及哪些讲解、参数或活动需要保留。" />
        </el-form-item>
        <el-form-item v-if="rewrite?.scope === 'activity'" label="指定组件">
          <el-select v-model="componentId" clearable placeholder="保留当前组件">
            <el-option v-for="component in components" :key="component.id" :label="component.title" :value="component.id" />
          </el-select>
        </el-form-item>
      </el-form>
    </template>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="preview?.status === 'RUNNING'" aria-live="polite">正在生成变更预览。现有草稿可继续查看。</p>
    <p v-if="preview?.stale" role="alert">所选草稿已更新。请关闭预览，核对当前内容后重试。</p>
    <div v-if="preview?.status === 'READY'" class="diff-scroll" data-testid="r19-draft-diff">
      <section v-for="row in preview.lessons" :key="row.lessonKey" class="diff-lesson">
        <h3>{{ row.before?.title || row.after.title }}</h3>
        <p v-if="row.protectedContent">此课时有教师修改或审核记录，请核对将被替换的内容。</p>
        <div class="diff-grid">
          <div v-for="side in ['before', 'after']" :key="side">
            <h4>{{ side === 'before' ? '当前草稿' : '拟采用内容' }}</h4>
            <template v-for="section in row[side]?.sections" :key="section.id">
              <h5>{{ section.title }}</h5>
              <p class="source-text">{{ section.markdown }}</p>
              <details v-for="activity in section.activities" :key="activity.id">
                <summary>{{ activity.title }}</summary>
                <p>{{ activity.block?.instructions || activity.errors?.[0]?.message }}</p>
                <pre v-if="activity.block?.config">{{ JSON.stringify(activity.block.config, null, 2) }}</pre>
              </details>
            </template>
          </div>
        </div>
      </section>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">关闭</el-button>
      <el-button v-if="!restore && !preview" type="primary" :loading="busy" :disabled="!instruction.trim() || (targets?.length && !selected.length)" @click="start">
        生成改写预览
      </el-button>
      <el-button v-if="preview?.status === 'READY'" type="primary" :loading="busy" :disabled="preview.stale" @click="apply">
        {{ restore ? '确认恢复' : '确认采用改写' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { applyPreparationInteractiveChange, getPreparationInteractiveChange, previewPreparationInteractiveRestore, previewPreparationInteractiveRewrite } from '@/api/preparation'
import { requireSuccess } from '@/utils/apiHelpers'

const props = defineProps({
  modelValue: Boolean, projectId: Number, lessonKey: String, label: String, restore: Object, rewrite: Object,
  initialInstruction: String, targets: Array, components: Array,
})
const emit = defineEmits(['update:modelValue', 'changed'])
const preview = shallowRef(null)
const selected = ref([])
const instruction = ref('')
const componentId = ref('')
const busy = ref(false)
const error = ref('')
let timer
let poll
let sequence = 0

function stop() {
  sequence++
  clearTimeout(timer)
  poll?.abort()
}

function showError(problem) {
  error.value = problem?.response?.data?.msg || problem?.message || '无法读取变更预览，请重试。'
}

function observe(data, run) {
  if (run !== sequence) return
  if (data.status === 'FAILED') {
    error.value = data.error || '生成改写预览失败。'
    preview.value = null
    return
  }
  preview.value = data
  if (data.status !== 'RUNNING') return
  timer = setTimeout(async () => {
    poll = new AbortController()
    try {
      observe(requireSuccess(await getPreparationInteractiveChange(props.projectId, data.token, poll.signal)).data, run)
    } catch (problem) {
      if (run === sequence) { showError(problem); preview.value = null }
    }
  }, 1400)
}

async function start() {
  const run = sequence
  const projectId = props.projectId
  busy.value = true
  error.value = ''
  try {
    let response
    if (props.restore) {
      response = await previewPreparationInteractiveRestore(projectId, props.lessonKey, props.restore)
    } else {
      const expectedRevisions = props.targets?.length
        ? Object.fromEntries(props.targets.filter(target => selected.value.includes(target.lessonKey)).map(target => [target.lessonKey, target.r19Revision]))
        : props.rewrite.expectedRevisions
      response = await previewPreparationInteractiveRewrite(projectId, {
        ...props.rewrite, expectedRevisions, instruction: instruction.value.trim(), componentId: componentId.value || null,
      })
    }
    observe(requireSuccess(response).data, run)
  } catch (problem) {
    if (run === sequence) showError(problem)
  } finally {
    if (run === sequence) busy.value = false
  }
}

async function apply() {
  const run = sequence
  busy.value = true
  error.value = ''
  try {
    const response = requireSuccess(await applyPreparationInteractiveChange(props.projectId, preview.value.token))
    if (run === sequence) {
      emit('changed', response.data)
      emit('update:modelValue', false)
    }
  } catch (problem) {
    if (run === sequence) {
      showError(problem)
      if (problem?.response?.status === 409) preview.value = { ...preview.value, stale: true }
    }
  } finally {
    if (run === sequence) busy.value = false
  }
}

watch(() => props.modelValue, open => {
  stop()
  if (!open) return
  preview.value = null
  error.value = ''
  busy.value = false
  instruction.value = props.initialInstruction || ''
  componentId.value = ''
  selected.value = props.targets?.map(target => target.lessonKey) || []
  if (props.restore) start()
})
onBeforeUnmount(stop)
</script>

<style scoped>
.change-target { margin-top: 0; line-height: 1.6; color: var(--text-subtle); overflow-wrap: anywhere; }
.diff-scroll { max-height: 52dvh; overflow: auto; }
.diff-lesson { border-top: 1px solid var(--el-border-color); margin-top: var(--space-3); }
.diff-grid { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: var(--space-3); }
.diff-grid > div { padding: var(--space-4); background: var(--surface-canvas); border-radius: var(--radius-md); min-width: 0; }
.diff-grid > div:last-child { background: var(--surface-accent); }
.diff-grid h4 { margin: 0; font-size: var(--text-lg); }
.diff-grid > div:last-child h4 { color: var(--accent); }
.diff-grid h5 { font-size: var(--text-md); margin-bottom: var(--space-2); }
.source-text { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; }
pre { overflow: auto; max-height: 280px; }
@media (max-width: 560px) { .diff-grid { grid-template-columns: 1fr; } }
</style>
