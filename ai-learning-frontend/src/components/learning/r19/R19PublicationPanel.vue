<template>
  <div class="publication-panel" data-testid="r19-publication-panel">
    <el-alert v-if="receipt" type="success" :title="receipt" show-icon @close="receipt = ''" />
    <p v-if="problem" role="alert">{{ problem }}
      <el-button v-if="!preview" link type="primary" :disabled="loading || busy" @click="load">重新读取</el-button>
    </p>
    <p v-if="loading">正在读取课件版本…</p>
    <section v-else-if="preview" class="release-preview" data-testid="r19-publication-preview">
      <h3>确认{{ preview.label }}</h3>
      <p>教学班：{{ preview.data.classIds.length ? classNames(preview.data.classIds) : '仅保存课程候选' }}</p>
      <p v-if="unchangedClasses.length" class="unchanged-classes">保持原版本：{{ unchangedClasses.join('、') }}</p>
      <ul v-if="preview.data.lessons?.length">
        <li v-for="lesson in preview.data.lessons" :key="lesson.lessonKey">
          <strong>{{ lesson.title }}</strong> · 修订 {{ lesson.revision }}
          <span v-if="preview.data.replacements?.[lesson.lessonKey]">
            · 替换 {{ existingLessonLabel(preview.data.replacements[lesson.lessonKey]) }}
          </span>
        </li>
      </ul>
      <p v-if="preview.data.courseReleaseId">课程版本 {{ short(preview.data.courseReleaseId) }}</p>
      <div class="release-actions">
        <el-button :disabled="busy" @click="preview = null; problem = ''">返回调整</el-button>
        <el-button type="primary" :loading="busy" @click="commit">确认{{ preview.label }}</el-button>
      </div>
    </section>
    <el-tabs v-else-if="application" v-model="activeTab">
      <el-tab-pane label="应用草稿" name="apply">
        <el-alert v-if="application.blockers.length" title="请返回互动课时处理以下问题" type="warning" :closable="false">
          <ul><li v-for="issue in application.blockers" :key="issue">{{ issue }}</li></ul>
        </el-alert>
        <div class="release-grid">
          <div class="application-options">
            <div v-if="!application.blockers.length" class="check-result">
              <el-icon :size="20"><CircleCheckFilled /></el-icon>
              <strong>共 {{ draftLessons.length }} 个课时，均已确认</strong>
            </div>
            <p>默认只保存课程候选，不改变学生看到的内容。预览后还需要确认。</p>
            <details v-if="application.existingLessons.length">
              <summary>替换已有课时</summary>
              <el-form label-position="top">
                <el-form-item v-for="lesson in draftLessons" :key="lesson.lessonKey" :label="lesson.title">
                  <el-select v-model="mapping[lesson.lessonKey]" clearable placeholder="追加或沿用已关联的课时">
                    <el-option v-for="target in application.existingLessons" :key="target.id" :value="target.id"
                      :label="target.chapterTitle + ' · ' + target.title" />
                  </el-select>
                </el-form-item>
              </el-form>
            </details>
            <el-checkbox v-model="publishOnApply" :disabled="busy || !application.classes.length" @change="selectedClasses = []">应用并发布到选定班级</el-checkbox>
            <p v-if="!application.classes.length">当前没有可选的教学班，可以先保存课程候选。</p>
            <el-checkbox-group v-if="publishOnApply" v-model="selectedClasses" class="class-list">
              <el-checkbox v-for="group in application.classes" :key="group.id" :value="group.id">{{ group.name }}</el-checkbox>
            </el-checkbox-group>
            <div class="release-actions">
              <el-button type="primary" :disabled="application.blockers.length > 0 || (publishOnApply && !selectedClasses.length)"
                :loading="busy" @click="previewApply">{{ application.courseId ? '预览应用' : '预览创建课程候选' }}</el-button>
            </div>
          </div>
          <div v-if="activeProjectClasses.length" class="active-classes" data-testid="r19-active-classes">
            <strong>正在使用本项目课件的教学班</strong>
            <ul>
              <li v-for="group in activeProjectClasses" :key="group.id">
                <span>{{ group.name }}</span>
                <code>版本 {{ short(activeByClass[group.id]) }}</code>
              </li>
            </ul>
            <span>只需选择本次要更新的班级。</span>
          </div>
        </div>
      </el-tab-pane>
      <el-tab-pane v-if="publication" label="班级发布与回滚" name="publish">
        <el-form label-position="top">
          <el-form-item label="操作">
            <el-radio-group v-model="mode" @change="publicationClasses = []">
              <el-radio value="publish">发布指定版本</el-radio>
              <el-radio value="rollback">回滚到历史版本</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="课程版本">
            <el-select v-model="releaseId" aria-label="课程版本" @change="publicationClasses = []">
              <el-option v-for="release in availableReleases" :key="release.id" :value="release.id"
                :label="(release.state === 'BASELINE' ? '原课时基线 ' : '候选版本 ') + short(release.id)" />
            </el-select>
          </el-form-item>
          <el-form-item label="目标教学班">
            <el-checkbox-group v-model="publicationClasses" class="class-list">
              <el-checkbox v-for="group in allowedClasses" :key="group.id" :value="group.id">
                {{ group.name }} · {{ activeByClass[group.id] ? short(activeByClass[group.id]) : '尚未开放' }}
              </el-checkbox>
            </el-checkbox-group>
          </el-form-item>
          <el-button type="primary" :disabled="!releaseId || !publicationClasses.length" :loading="busy" @click="previewPublication">预览{{ mode === 'rollback' ? '回滚' : '发布' }}</el-button>
          <el-button v-if="canWithdraw" text type="danger" :loading="busy" @click="withdraw">撤回未发布候选</el-button>
        </el-form>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessageBox } from 'element-plus'
import { CircleCheckFilled } from '@element-plus/icons-vue'
import request from '@/utils/request'
import { requireSuccess } from '@/utils/apiHelpers'

const props = defineProps({ projectId: { type: Number, required: true } })
const emit = defineEmits(['busy', 'changed'])
const application = shallowRef(null)
const publication = shallowRef(null)
const preview = shallowRef(null)
const activeTab = ref('apply')
const loading = ref(false)
const busy = ref(false)
const problem = ref('')
const receipt = ref('')
const mapping = reactive({})
const publishOnApply = ref(false)
const selectedClasses = ref([])
const publicationClasses = ref([])
const releaseId = ref('')
const mode = ref('publish')
let sequence = 0
const appPath = () => `/api/preparations/${props.projectId}/r19`
const publishPath = () => `/courses/${application.value.courseId}/r19/publications`
const short = id => String(id).slice(-8)
const draftLessons = computed(() => application.value?.chapters.flatMap(chapter => chapter.lessons) || [])
const unchangedClasses = computed(() => (application.value?.classes || [])
  .filter(group => !preview.value?.data.classIds.some(id => Number(id) === Number(group.id)))
  .map(group => group.name))
const availableReleases = computed(() => publication.value?.releases.filter(release => release.state !== 'WITHDRAWN') || [])
const activeByClass = computed(() => Object.fromEntries((publication.value?.active || []).map(row => [row.classId, row.releaseId])))
const activeProjectClasses = computed(() => {
  const releaseIds = new Set(availableReleases.value.filter(item => item.projectId === props.projectId).map(item => item.id))
  return (publication.value?.classes || []).filter(group => releaseIds.has(activeByClass.value[group.id]))
})
const allowedClasses = computed(() => (publication.value?.classes || []).filter(item => mode.value !== 'rollback'
  || activeByClass.value[item.id] && publication.value.history[item.id]?.includes(releaseId.value)))
const canWithdraw = computed(() => mode.value === 'publish'
  && availableReleases.value.some(item => item.id === releaseId.value && item.projectId === props.projectId)
  && !Object.values(publication.value?.history || {}).some(values => values.includes(releaseId.value)))

function classNames(ids) {
  return ids.map(id => application.value.classes.find(item => item.id === id)?.name || String(id)).join('、')
}

function existingLessonLabel(id) {
  const lesson = application.value.existingLessons.find(item => item.id === id)
  return lesson ? lesson.chapterTitle + ' · ' + lesson.title : String(id)
}

function message(error) {
  problem.value = error?.response?.data?.msg || error?.message || '课程版本操作失败，请重试。'
}

async function load() {
  const run = ++sequence
  loading.value = true
  problem.value = ''
  try {
    const info = requireSuccess(await request.get(appPath() + '/application', { silentError: true })).data
    if (run !== sequence) return
    application.value = info
    const data = info.courseId && info.releases.length
      ? requireSuccess(await request.get(publishPath(), { silentError: true })).data
      : null
    if (run !== sequence) return
    publication.value = data
    if (!availableReleases.value.some(item => item.id === releaseId.value)) releaseId.value = availableReleases.value[0]?.id || ''
  } catch (error) { if (run === sequence) message(error) }
  finally { if (run === sequence) loading.value = false }
}

async function stage(path, options, label, target) {
  const run = sequence
  busy.value = true
  problem.value = ''
  receipt.value = ''
  try {
    const result = requireSuccess(await request.post(path, options, { silentError: true })).data
    if (run === sequence) preview.value = { data: result, label, target, requestId: crypto.randomUUID() }
  } catch (error) { if (run === sequence) message(error) }
  finally { if (run === sequence) busy.value = false }
}

function previewApply() {
  const replacements = Object.fromEntries(Object.entries(mapping).filter(([, value]) => value > 0))
  return stage(appPath() + '/apply-preview', { replacements, classIds: publishOnApply.value ? selectedClasses.value : [] },
    publishOnApply.value ? '应用并发布' : '应用', appPath() + '/apply')
}

function previewPublication() {
  const rollback = mode.value === 'rollback'
  const base = publishPath()
  return stage(base + '/preview', { releaseId: releaseId.value, classIds: publicationClasses.value, rollback },
    rollback ? '回滚' : '发布', rollback ? base + '/rollback' : base)
}

async function commit() {
  const plan = preview.value
  if (!plan || busy.value) return
  busy.value = true
  problem.value = ''
  try {
    const result = await request.post(plan.target,
      { previewToken: plan.data.previewToken, requestId: plan.requestId }, { silentError: true })
    if (String(result.code) !== '200') {
      const failure = new Error(result.msg || '请核对课件与资料状态')
      failure.code = result.code
      throw failure
    }
    const response = requireSuccess(result)
    receipt.value = plan.label + '成功，课程版本 ' + short(response.data.courseReleaseId)
    preview.value = null
    selectedClasses.value = []
    publicationClasses.value = []
    publishOnApply.value = false
    releaseId.value = response.data.courseReleaseId
    activeTab.value = 'publish'
    emit('changed', response.data)
    await load()
  } catch (error) {
    const status = Number(error.response?.status || error.code)
    if ([400, 403, 404, 409, 410, 422].includes(status)) {
      preview.value = null
      selectedClasses.value = []
      publicationClasses.value = []
      Object.keys(mapping).forEach(key => delete mapping[key])
      application.value = publication.value = null
      await load()
      if (!problem.value) problem.value = (error.response?.data?.msg || error.message) + '。请核对课时和班级后重新预览。'
    } else message(error) // Preserve the request ID when the write outcome is unknown.
  }
  finally { busy.value = false }
}

async function withdraw() {
  try { await ElMessageBox.confirm('从备课应用记录中撤回这个候选？', '撤回候选', { type: 'warning' }) }
  catch { return }
  busy.value = true
  receipt.value = ''
  try {
    requireSuccess(await request.post(appPath() + '/withdraw', null, { params: { releaseId: releaseId.value }, silentError: true }))
    await load()
  } catch (error) { message(error) }
  finally { busy.value = false }
}

// The parent keys this panel by project. Re-entering the step always starts a fresh check.
watch(busy, value => emit('busy', value), { flush: 'sync' })
onMounted(load)
onBeforeUnmount(() => { sequence++; emit('busy', false) })
</script>

<style scoped>
.publication-panel { min-width: 0; overflow-wrap: anywhere; }
.release-preview, .application-options, .active-classes { padding: var(--space-5); border-radius: var(--radius-lg); min-width: 0; line-height: 1.7; }
.release-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 350px), 1fr)); gap: var(--space-4); margin-top: var(--space-2); }
.release-preview, .application-options { border: 1px solid var(--line-subtle); }
.application-options p, .active-classes > span { color: var(--text-subtle); font-size: var(--text-sm); margin: var(--space-2) 0; }
.release-preview h3 { margin: 0; }
.release-preview li { padding-block: var(--space-1); }
.check-result { display: flex; align-items: center; gap: var(--space-2); color: var(--positive); font-size: var(--text-lg); }
.release-actions { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; margin-top: var(--space-3); }
.release-actions :deep(.el-button + .el-button) { margin-left: 0; }
.active-classes { background: var(--surface-canvas); }
.active-classes strong { font-size: var(--text-lg); }
.active-classes ul { list-style: none; margin-block: var(--space-3); padding: 0; }
.active-classes li { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: var(--space-1); padding-block: var(--space-2); border-bottom: 1px solid var(--line-default); }
.active-classes code { color: var(--text-subtle); font-size: var(--text-xs); font-family: var(--font-mono); }
.publication-panel :deep(.el-checkbox) { margin-block: var(--space-2); }
.class-list { display: flex; flex-wrap: wrap; gap: 0 var(--space-3); margin-block-end: var(--space-3); }
.class-list :deep(.el-checkbox) { margin-right: 0; white-space: normal; height: auto; }
.class-list :deep(.el-checkbox__label) { min-width: 0; }
details { margin-block: var(--space-3); }
summary { color: var(--el-color-primary); cursor: pointer; }
:deep(.el-form-item__content) { min-width: 0; }
:deep(.el-select) { max-width: 100%; }
</style>
