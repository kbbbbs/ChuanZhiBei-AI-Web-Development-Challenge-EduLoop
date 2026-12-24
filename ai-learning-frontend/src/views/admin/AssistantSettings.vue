<template>
  <div class="workspace-page operations-page assistants">
    <PageHeader title="助手设置">
      <template #actions>
        <el-button @click="router.push('/settings/services')">返回服务总览</el-button>
        <el-button type="primary" @click="edit()">新增助手配置</el-button>
      </template>
    </PageHeader>
    <div class="settings-toolbar">
      <el-input
        v-model="keyword"
        placeholder="搜索名称或编码"
        clearable
        @change="load"
        aria-label="搜索名称或编码"
      />
      <el-button :loading="loading" @click="load">刷新</el-button>
      <span v-if="!loading && !error">当前列表 {{ agents.length }} 个助手</span>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <section v-loading="loading" aria-label="助手定义" class="agents">
      <p v-if="!loading && !error && !agents.length">{{ keyword ? '未找到匹配助手，请修改关键词。' : '还没有助手定义。' }}</p>
      <article v-for="row in agents" :key="row.id" class="surface-card" :aria-label="row.name">
        <header>
          <div><h2>{{ row.name }}</h2><code>{{ row.code }}</code></div>
          <StatusBadge :tone="Number(row.status) === 1 ? 'positive' : 'neutral'"
                       :label="Number(row.status) === 1 ? '已启用' : '已停用'" />
        </header>
        <dl>
          <div><dt>定义中的模型</dt><dd>{{ row.model || '默认生成模型' }}</dd></div>
          <div><dt>工具声明</dt><dd>{{ declarationText(row.enabledTools) }}</dd></div>
        </dl>
        <footer>
          <el-button type="primary" plain @click="inspect(row)">核对工具</el-button>
          <el-button @click="edit(row)">编辑</el-button>
          <el-button :loading="changing === row.id" :disabled="changing != null" text @click="toggle(row)">
            {{ Number(row.status) === 1 ? '停用' : '启用' }}
          </el-button>
        </footer>
      </article>
    </section>
    <el-dialog v-model="showTools" :title="(selected?.name || '助手')+' · 工具核对'" width="min(580px, 94vw)" destroy-on-close>
      <div class="summary">
        <p v-if="inspecting" role="status">正在核对工具目录…</p>
        <ErrorNotice v-else-if="summaryError" title="工具目录暂不可用" message="定义已保留，稍后可重试。"
                     retry-label="重新核对" @retry="inspect(selected)" />
        <template v-else-if="summary">
          <p>定义中填写了 {{ summary.declaredCount }} 项<span v-if="summary.unregisteredCount">，其中 {{ summary.unregisteredCount }} 项未注册</span>。</p>
          <p v-if="!summary.enabled">此助手已停用，当前没有启用工具。</p>
          <template v-else>
            <p>运行时目录合并同名工具和别名，并按平台规则补充默认能力。实际执行还需核对当前用户权限，学生对话不启用平台工具。</p>
            <h3>读取工具 · {{ summary.reads.length }}</h3>
            <div class="tool-list">
              <code v-for="tool in summary.reads" :key="tool">{{ tool }}</code>
              <span v-if="!summary.reads.length">无读取工具</span>
            </div>
            <h3>操作计划 · {{ summary.plans.length }}</h3>
            <div class="tool-list">
              <span v-for="plan in summary.plans" :key="plan">{{ plan }}</span>
              <span v-if="!summary.plans.length">无操作计划</span>
            </div>
          </template>
        </template>
      </div>
      <template #footer><el-button @click="showTools=false">关闭</el-button></template>
    </el-dialog>
    <el-dialog
      v-model="visible"
      :title="form.id ? '编辑助手配置' : '新增助手配置'"
      width="min(700px, 95vw)"
      :close-on-click-modal="false"
    >
      <el-form label-position="top">
        <el-form-item label="编码" required
          ><el-input v-model="form.code" maxlength="64"
        /></el-form-item>
        <el-form-item label="名称" required
          ><el-input v-model="form.name" maxlength="100"
        /></el-form-item>
        <el-form-item label="描述"
          ><el-input v-model="form.description" maxlength="255"
        /></el-form-item>
        <el-form-item label="系统提示词"
          ><el-input v-model="form.systemPrompt" type="textarea" :rows="5"
        /></el-form-item>
        <el-form-item label="模型"
          ><el-input
            v-model="form.model"
            placeholder="留空使用模型设置中的生成模型"
        /></el-form-item>
        <el-form-item label="温度"
          ><el-input-number
            v-model="form.temperature"
            :min="0"
            :max="2"
            :step="0.1"
        /></el-form-item>
        <el-form-item label="启用工具"
          ><el-input
            v-model="form.enabledTools"
            type="textarea"
            :rows="3"
            placeholder='["course_search"]'
        /></el-form-item>
        <el-form-item label="状态"
          ><el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
        /></el-form-item>
      </el-form>
      <el-alert
        v-if="saveError"
        :title="saveError"
        type="error"
        :closable="false"
      />
      <template #footer
        ><el-button @click="visible = false">取消</el-button
        ><el-button
          type="primary"
          :loading="saving"
          :disabled="!form.code.trim() || !form.name.trim()"
          @click="save"
          >保存</el-button
        ></template
      >
    </el-dialog>
  </div>
</template>
<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import PageHeader from '@/components/ui/PageHeader.vue'
import StatusBadge from '@/components/ui/StatusBadge.vue'
import ErrorNotice from '@/components/ui/ErrorNotice.vue'
import {
  getAgentDefinitions,
  getAgentToolSummary,
  addAgentDefinition,
  updateAgentDefinition,
  updateAgentDefinitionStatus,
} from '@/api/agent'
import { assistantError } from '@/composables/useAssistant'
import { unwrapAssistant } from '@/api/assistant'
const router = useRouter()
const selected = ref(null)
const changing = ref(null)
const summary = ref(null)
const showTools = ref(false)
const summaryError = ref(false)
const inspecting = ref(false)
let checkSequence = 0
let loadSequence = 0

function declarationText(raw) {
  try {
    const names = JSON.parse(raw || '[]')
    if (Array.isArray(names) && names.every(name=>typeof name==='string' && name.trim())) return names.length+' 项'
  } catch { /* Handle malformed historic definitions without displaying raw JSON. */ }
  return '请核对格式'
}

async function inspect(row) {
  const sequence = ++checkSequence
  selected.value = row
  summary.value = null
  summaryError.value = false
  inspecting.value = true
  showTools.value = true
  try {
    const result = unwrapAssistant(await getAgentToolSummary(row.id))
    if (sequence !== checkSequence) return
    if (String(result?.definitionId) !== String(row.id) || !Array.isArray(result.reads)
        || !Array.isArray(result.plans) || typeof result.enabled !== 'boolean') throw new Error()
    summary.value = result
  } catch {
    if (sequence === checkSequence) summaryError.value = true
  } finally {
    if (sequence === checkSequence) inspecting.value = false
  }
}
const agents = ref([]),
  keyword = ref(''),
  loading = ref(false),
  error = ref(''),
  visible = ref(false),
  saving = ref(false),
  saveError = ref('')
const defaults = () => ({
  id: null,
  code: '',
  name: '',
  description: '',
  systemPrompt: '',
  model: '',
  temperature: 0.7,
  enabledTools: '[]',
  status: 1,
  knowledgeBaseIds: '[]',
})
const form = reactive(defaults())
async function load() {
  const sequence = ++loadSequence
  loading.value = true
  error.value = ''
  try {
    const data = unwrapAssistant(
      await getAgentDefinitions({ keyword: keyword.value }),
    )
    if (sequence !== loadSequence) return
    agents.value = Array.isArray(data) ? data : data?.records || []
  } catch (e) {
    if (sequence === loadSequence) {
      agents.value = []
      error.value = '无法读取助手定义，请刷新重试。'
    }
  } finally {
    if (sequence === loadSequence) loading.value = false
  }
}
function edit(row) {
  Object.assign(form, defaults(), row || {})
  saveError.value = ''
  visible.value = true
}
async function save() {
  saving.value = true
  saveError.value = ''
  try {
    const tools = JSON.parse(form.enabledTools || '[]')
    if (!Array.isArray(tools) || tools.some((tool) => typeof tool !== 'string'))
      throw new Error('启用工具须为工具名称数组')
    const payload = {
      ...form,
      code: form.code.trim(),
      name: form.name.trim(),
      enabledTools: JSON.stringify(tools),
    }
    if (form.id) await updateAgentDefinition(form.id, payload)
    else await addAgentDefinition(payload)
    visible.value = false
    await load()
  } catch (e) {
    saveError.value = assistantError(e)
  } finally {
    saving.value = false
  }
}
async function toggle(row) {
  if (changing.value != null) return
  const enabled = Number(row.status) === 1
  try {
    await ElMessageBox.confirm(enabled ? '停用后该助手将不再可用。' : '启用后将按保存的设置提供服务。',
      (enabled ? '停用' : '启用') + '「'+row.name+'」？',
      { confirmButtonText: enabled ? '确认停用' : '确认启用', cancelButtonText:'取消' })
  } catch { return }
  changing.value = row.id
  try {
    await updateAgentDefinitionStatus(row.id, enabled ? 0 : 1)
    await load()
  } catch (e) {
    error.value = '助手状态未能确认，请刷新后核对。'
  } finally {
    changing.value = null
  }
}
onMounted(load)
</script>
<style scoped>
.assistants {width:min(100%,1240px);margin:auto;color:var(--text-body)}
.settings-toolbar {
  display: flex;
  align-items:center;
  font-size:var(--text-sm);
  color:var(--text-subtle);
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}
.settings-toolbar .el-input {
  width: min(100%,300px);
}
.agents {min-height:130px;display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,350px),1fr));gap:16px}
.agents article {padding:20px;min-width:0;display:flex;flex-direction:column;gap:18px;overflow-wrap:anywhere}
.agents header, .agents footer {display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.agents header {justify-content:space-between}
.agents h2,.summary h3 {color:var(--text-strong);font-size:17px;margin:0 0 6px}
.agents code, .agents dt {color:var(--text-subtle);font-size:13px}
.agents dl {display:grid;gap:10px;font-size:14px;margin:0}
.agents dl div {display:flex;align-items:baseline;justify-content:space-between;gap:14px}
.agents dt {flex:none}
.agents dd {margin:0;text-align:right}
.agents footer {margin-top:auto;padding-top:14px;border-top:1px solid var(--line-subtle)}
.agents footer .el-button {margin:0}
.summary {line-height:1.75;overflow-wrap:anywhere;color:var(--text-body)}
.summary p {margin:0 0 10px}
.summary h3 {font-size:15px;margin-top:20px}
.tool-list {display:flex;gap:8px;flex-wrap:wrap}
.tool-list>* {font-size:13px;min-width:0;padding:4px 9px;border-radius:8px;background:var(--surface-sunken)}
</style>
