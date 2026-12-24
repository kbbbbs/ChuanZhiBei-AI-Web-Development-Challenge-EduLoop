<template>
  <el-dialog :model-value="modelValue" :title="title" top="8vh" width="min(740px, calc(100% - 24px))"
    destroy-on-close @update:model-value="emit('update:modelValue', $event)">
    <el-form label-position="top" class="edit-form" :class="{ 'editing-activity': editingActivity }">
      <template v-if="action?.type === 'move-activity'">
        <el-form-item label="移动到小节">
          <el-select v-model="sectionId" aria-label="移动到小节" @change="afterId = ''">
            <el-option v-for="item in sections" :key="item.id" :value="item.id" :label="item.title" />
          </el-select>
        </el-form-item>
        <el-form-item label="放在">
          <el-select v-model="afterId" aria-label="活动插入位置">
            <el-option value="" label="讲解正下方" />
            <el-option v-for="item in anchors" :key="item.id" :value="item.id" :label="item.title + '之后'" />
          </el-select>
        </el-form-item>
      </template>
      <template v-else>
        <el-form-item label="标题" class="item-title"><el-input v-model="fields.title" maxlength="120" aria-label="编辑标题" /></el-form-item>
        <el-form-item v-if="action?.type?.endsWith('section')" label="小节讲解">
          <el-input v-model="fields.markdown" type="textarea" :rows="8" aria-label="小节讲解" />
        </el-form-item>
        <template v-if="editingActivity">
          <el-form-item label="组件" class="item-component">
            <el-select v-model="fields.componentId" aria-label="活动组件">
              <el-option v-for="item in components" :key="item.id" :value="item.id" :label="item.title" />
            </el-select>
          </el-form-item>
          <div v-if="fields.componentId === 'parameter-experiment' && parameters.length" class="parameter-fields">
            <el-form-item v-for="(parameter, index) in parameters" :key="parameter.id" :label="parameter.label + ' 初值'">
              <el-input-number
                :model-value="parameter.initial" :min="parameter.min" :max="parameter.max" :step="parameter.step"
                :aria-label="parameter.label + ' 初值'" :data-testid="`r19-edit-initial-${parameter.id}`"
                @update:model-value="value => changeInitial(index, value)"
              />
              <small>范围 {{ parameter.min }} 至 {{ parameter.max }} · 步长 {{ parameter.step }}</small>
            </el-form-item>
          </div>
          <el-form-item label="教学目标"><el-input v-model="fields.objective" aria-label="活动教学目标" /></el-form-item>
          <el-form-item label="学生操作说明"><el-input v-model="fields.instructions" type="textarea" :rows="2" /></el-form-item>
          <el-form-item label="替代说明"><el-input v-model="fields.fallback" type="textarea" :rows="2" /></el-form-item>
          <details :open="!action?.initial?.block">
            <summary>组件配置</summary>
            <el-button size="small" :disabled="!fields.componentId" :loading="loadingExample" @click="loadExample">载入组件样例</el-button>
            <el-form-item label="配置 JSON"><el-input v-model="fields.configText" type="textarea" :rows="8" aria-label="配置 JSON" /></el-form-item>
          </details>
        </template>
      </template>
    </el-form>
    <p v-if="error || inputError" role="alert" data-testid="r19-edit-error">{{ error || inputError }}</p>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存修改</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { getPreparationInteractiveComponent } from '@/api/preparation'
import { requireSuccess } from '@/utils/apiHelpers'

const props = defineProps({ modelValue: Boolean, projectId: Number, title: String, action: Object, sections: Array,
  components: Array, saving: Boolean, error: String })
const emit = defineEmits(['update:modelValue', 'submit'])
const initialFields = () => ({ title: '', markdown: '', componentId: '', objective: '', instructions: '', fallback: '', configText: '' })
const fields = reactive(initialFields())
const sectionId = ref('')
const afterId = ref('')
const inputError = ref('')
const loadingExample = ref(false)
const editingActivity = computed(() => ['edit-activity','insert-activity'].includes(props.action?.type))
const config = computed(() => { try { return JSON.parse(fields.configText) } catch { return null } })
const parameters = computed(() => Array.isArray(config.value?.controls) ? config.value.controls : [])
const anchors = computed(() => props.sections?.find(item => item.id === sectionId.value)?.activities
  ?.filter(item => item.id !== props.action?.targetId) || [])

watch(() => props.modelValue, open => {
  if (!open) return
  const action = props.action || {}
  const source = action.initial || {}
  Object.assign(fields, initialFields(), {
    title: source.title || '', markdown: source.markdown || '', componentId: source.componentId || '',
    objective: source.objective || '', instructions: source.block?.instructions || '', fallback: source.block?.fallback || '',
    configText: source.block?.config ? JSON.stringify(source.block.config, null, 2) : '',
  })
  sectionId.value = action.sectionId || ''
  afterId.value = ''
  inputError.value = ''
})

function changeInitial(index, value) {
  if (value == null) return
  const next = JSON.parse(fields.configText)
  next.controls[index].initial = value
  fields.configText = JSON.stringify(next, null, 2)
}

async function loadExample() {
  loadingExample.value = true
  inputError.value = ''
  const selected = fields.componentId
  const action = props.action
  try {
    const result = requireSuccess(await getPreparationInteractiveComponent(props.projectId, selected)).data
    if (props.modelValue && props.action === action && selected === fields.componentId) {
      fields.configText = JSON.stringify(result.exampleConfig, null, 2)
    }
  } catch { inputError.value = '当前组件样例读取失败。' }
  finally { loadingExample.value = false }
}

function submit() {
  inputError.value = ''
  const { initial, ...operation } = props.action
  if (operation.type === 'move-activity') {
    if (!sectionId.value) { inputError.value = '请选择目标小节。'; return }
    emit('submit', { ...operation, sectionId: sectionId.value, afterId: afterId.value || null })
    return
  }
  if (!fields.title.trim()) { inputError.value = '请填写标题。'; return }
  if (editingActivity.value) {
    if (!config.value || typeof config.value !== 'object' || Array.isArray(config.value)) {
      inputError.value = '组件配置必须是 JSON 对象。'
      return
    }
    const { title, objective, instructions, fallback, componentId } = fields
    emit('submit', { ...operation, activity: { title, objective, instructions, fallback, componentId, componentVersion: 1, config: config.value } })
    return
  }
  emit('submit', { ...operation, title: fields.title, markdown: fields.markdown })
}
</script>

<style scoped>
.edit-form { max-height: 65dvh; overflow: auto; padding: 2px 10px 2px 2px; }
.editing-activity { display: grid; grid-template-columns: minmax(0, 1.75fr) minmax(0, 1fr); column-gap: var(--space-4); }
.editing-activity > * { min-width: 0; grid-column: 1 / -1; }
.editing-activity .item-title, .editing-activity .item-component { grid-column: auto; }
.parameter-fields { display: grid; grid-template-columns: repeat(auto-fit,minmax(min(100%,190px),1fr)); gap: var(--space-3); background: var(--surface-accent); border-radius: var(--radius-md); padding: var(--space-4); margin-bottom: var(--space-4); }
.parameter-fields :deep(.el-form-item) { min-width: 0; margin-bottom: 0; }
.parameter-fields :deep(.el-input-number) { width: 100%; max-width: 235px; }
.parameter-fields small { width: 100%; color: var(--text-subtle); margin-top: 6px; line-height: 1.5; }
.edit-form details { border-top: 1px solid var(--line-subtle); padding-top: var(--space-3); }
.edit-form details :deep(textarea) { font-family: var(--font-mono); }
.edit-form details :deep(.el-button) { margin-block: var(--space-2); }
summary { cursor: pointer; color: var(--el-color-primary); margin-block-end: var(--space-2); }
@media (max-width: 560px) { .editing-activity { grid-template-columns: minmax(0, 1fr); } }
</style>
