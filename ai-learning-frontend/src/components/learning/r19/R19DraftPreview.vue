<template>
  <section v-if="localPreview">
    <el-button @click="closePreview">返回原备课</el-button>
    <PreparationSourcePreview :target="localPreview" />
  </section>
  <section v-show="!localPreview" ref="draftElement" class="draft" aria-label="互动课时草稿" data-testid="r19-draft">
    <p v-if="missingTarget" role="status">原活动或小节已调整，请在当前课时重新定位。</p>
    <p v-if="loading" aria-live="polite">正在读取课时草稿…</p>
    <p v-if="error" role="alert">{{ error }} <el-button link type="primary" @click="load">重新读取</el-button></p>
    <p v-else-if="!loading && !draft">这个课时尚无可预览正文。</p>
    <template v-if="draft">
      <div v-if="!previewOnly" class="review-bar">
        <div class="draft-toolbar revision">
          <el-tag round :type="payload.reviewed ? 'success' : 'warning'">{{ payload.reviewed ? '已确认' : '待审核' }}</el-tag>
          <span>修订 {{ snapshot.revision }}</span>
          <span>{{ draft.sections.length }} 小节 · {{ activityCount }} 活动</span>
        </div>
        <div v-if="!readOnly" class="draft-toolbar">
          <el-button text :icon="Plus" @click="openEdit('添加小节', { type: 'insert-section', afterId: draft.sections.at(-1)?.id })">添加小节</el-button>
          <el-dropdown trigger="click">
            <el-button text>课时操作<el-icon><ArrowDown /></el-icon></el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item :icon="EditPen" @click="openEdit('课时标题', { type: 'rename-lesson', initial: draft })">改标题</el-dropdown-item>
                <el-dropdown-item :icon="MagicStick" @click="openRewrite('lesson', null, draft.title)">改写课时</el-dropdown-item>
                <el-dropdown-item :icon="Clock" @click="openHistory">历史恢复</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button v-if="!payload.reviewed" type="primary" :icon="Check" :disabled="hasFailures || busy" :loading="saving" @click="review">确认本课时</el-button>
        </div>
      </div>
      <p v-if="writeError && !editVisible" role="alert">{{ writeError }}</p>
      <section v-for="(section, index) in draft.sections" :key="section.id" class="draft-section" :data-section-id="section.id" tabindex="-1">
        <div class="block-heading">
          <h3>{{ section.title }}</h3>
          <div v-if="!readOnly && !previewOnly" class="draft-toolbar" role="group" :aria-label="section.title + '小节编辑'">
            <el-button text :icon="EditPen" @click="openEdit('编辑小节', { type: 'edit-section', targetId: section.id, initial: section })">编辑小节</el-button>
            <el-button text type="primary" :icon="Plus" @click="openEdit('添加活动', { type: 'insert-activity', sectionId: section.id, afterId: section.activities.at(-1)?.id })">添加活动</el-button>
            <el-dropdown trigger="click">
              <el-button text :icon="MoreFilled" aria-label="更多小节操作" title="更多小节操作" />
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item :icon="MagicStick" @click="openRewrite('section', section.id, section.title)">改写小节</el-dropdown-item>
                  <el-dropdown-item :icon="ArrowUp" :disabled="index === 0" @click="moveSection(section, index, -1)">上移小节</el-dropdown-item>
                  <el-dropdown-item :icon="ArrowDown" :disabled="index === draft.sections.length - 1" @click="moveSection(section, index, 1)">下移小节</el-dropdown-item>
                  <el-dropdown-item divided :icon="Delete" :disabled="draft.sections.length < 2" @click="remove('delete-section', section)">删除小节</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </div>
        <el-alert v-if="section.notice" :title="section.notice" type="warning" :closable="false" />
        <div class="draft-markdown" v-html="renderMarkdown(section.markdown, { allowRemoteImages: false })" />
        <R19SourceList :origins="section.origins" :disabled="saving"
          @locate="target => openSource({ ...target, sectionId: section.id })" />
        <article v-for="activity in section.activities" :key="activity.id" class="draft-activity" tabindex="-1" :data-activity-id="activity.id" :data-testid="`r19-draft-activity-${activity.id}`">
          <div class="block-heading">
            <h4>{{ activity.title }}</h4>
            <div v-if="!readOnly && !previewOnly" class="draft-toolbar" role="group" :aria-label="activity.title + '活动编辑'">
              <el-button :icon="EditPen" type="primary" plain @click="openEdit('编辑活动', { type: 'edit-activity', targetId: activity.id, initial: activity })">编辑活动</el-button>
              <el-dropdown trigger="click">
                <el-button text :icon="MoreFilled" aria-label="更多活动操作" title="更多活动操作" />
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item :icon="MagicStick" @click="openRewrite('activity', activity.id, activity.title)">改写活动</el-dropdown-item>
                    <el-dropdown-item :icon="Rank" @click="openEdit('移动活动', { type: 'move-activity', targetId: activity.id, sectionId: section.id })">移动活动</el-dropdown-item>
                    <el-dropdown-item divided :icon="Delete" @click="remove('delete-activity', activity)">删除活动</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </div>
          <p v-if="activity.reason && !previewOnly" class="activity-reason">{{ activity.reason }}</p>
          <R19SourceList :origins="activity.origins" :disabled="saving"
            @locate="target => openSource({ ...target, sectionId: section.id, activityId: activity.id })" />
          <template v-if="activity.status === 'GENERATED' && activity.block">
            <R19ActivityContent :key="snapshot.revision" :block="activity.block" :limits="payload.limits"
              :initial-outputs="payload.initialOutputs?.[activity.id]"
              :preview-answer="(answer, signal) => tryAnswer(activity.id, answer, signal)" />
          </template>
          <p v-else-if="activity.status === 'PENDING' && busy" aria-live="polite">此活动正在生成。</p>
          <template v-else>
            <p role="status">{{ activity.errors?.[0]?.message || '此活动尚未生成完成。' }}</p>
            <el-button v-if="!readOnly" :disabled="busy || !activity.componentId" size="small" @click="emit('retry', activity.id, snapshot.revision)">
              重试此活动
            </el-button>
          </template>
        </article>
      </section>
      <R19DraftEditDialog v-model="editVisible" :title="editTitle" :project-id="projectId" :action="editAction"
        :sections="draft.sections" :components="payload.components" :saving="saving" :error="writeError" @submit="saveForm" />
      <R19DraftChangeDialog v-model="changeVisible" :project-id="projectId" :lesson-key="lessonKey" :label="changeLabel"
        :rewrite="rewriteRequest" :restore="restoreRequest" :components="payload.components" @changed="refreshAfterChange" />
      <el-dialog v-model="historyVisible" title="草稿历史" width="min(620px, calc(100% - 24px))" destroy-on-close>
        <p v-if="historyLoading">正在读取历史修订…</p>
        <p v-else-if="historyError" role="alert">{{ historyError }}</p>
        <p v-else-if="!history.length">当前课时还没有早期修订。</p>
        <el-form v-else label-position="top">
          <el-form-item label="历史修订">
            <el-select v-model="historyRevision" aria-label="历史修订" @change="historyActivity = ''">
              <el-option v-for="item in history" :key="item.revision" :value="item.revision" :label="`修订 ${item.revision} · ${item.title}`" />
            </el-select>
          </el-form-item>
          <el-form-item label="恢复范围">
            <el-select v-model="historyActivity" aria-label="恢复范围">
              <el-option value="" label="整个课时" />
              <el-option v-for="item in selectedHistory?.activities" :key="item.id" :value="item.id" :label="item.title" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="historyActivity" label="插入位置（可选）">
            <el-select v-model="historySection" aria-label="恢复到小节" @change="historyAfter = ''">
              <el-option value="" label="保留当前或原位置" />
              <el-option v-for="item in draft.sections" :key="item.id" :value="item.id" :label="item.title" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="historyActivity && historySection" label="放在">
            <el-select v-model="historyAfter" aria-label="恢复插入位置">
              <el-option value="" label="讲解正下方" />
              <el-option v-for="item in historyAnchors" :key="item.id" :value="item.id" :label="item.title + '之后'" />
            </el-select>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="historyVisible = false">关闭</el-button>
          <el-button type="primary" :disabled="!historyRevision" @click="openRestore">预览恢复</el-button>
        </template>
      </el-dialog>
    </template>
  </section>
</template>

<script setup>
import request from '@/utils/request'
import { computed, nextTick, ref, shallowRef, watch } from 'vue'
import { ElMessageBox } from 'element-plus'
import { ArrowDown, ArrowUp, Check, Clock, Delete, EditPen, MagicStick, MoreFilled, Plus, Rank } from '@element-plus/icons-vue'
import { editPreparationInteractiveDraft, getPreparationInteractiveDraft, getPreparationInteractiveHistory, reviewPreparationInteractiveDraft } from '@/api/preparation'
import { requireSuccess } from '@/utils/apiHelpers'
import { renderMarkdown } from '@/utils/markdown'
import R19ActivityContent from './R19ActivityContent.vue'
import R19SourceList from './R19SourceList.vue'
import PreparationSourcePreview from '@/views/teacher/PreparationSourcePreview.vue'
import R19DraftChangeDialog from './R19DraftChangeDialog.vue'
import R19DraftEditDialog from './R19DraftEditDialog.vue'

const props = defineProps({ projectId: Number, lessonKey: String, revision: Number, busy: Boolean, readOnly: Boolean, previewOnly: Boolean, canCheckMaterials: Boolean, returnTarget: Object })

async function tryAnswer(activityId, answer, signal) {
  const path = `/api/preparations/${props.projectId}/r19/drafts/${encodeURIComponent(props.lessonKey)}/preview/answer`
  return requireSuccess(await request.post(path, { activityId, revision: snapshot.value.revision, answer }, { signal, silentError: true })).data
}
const emit = defineEmits(['retry', 'changed', 'materials'])
// Standalone and setup drafts do not have a course workspace to return through.
const localPreview = shallowRef(null)
let opener
function openSource(target) {
  if (props.canCheckMaterials) {
    emit('materials', { ...target, preview: 'source' })
    return
  }
  opener = document.activeElement
  localPreview.value = target
}
async function closePreview() {
  localPreview.value = null
  await nextTick()
  opener?.focus()
  opener = null
}
watch(() => [props.projectId, props.lessonKey, props.revision], () => {
  localPreview.value = null
  opener = null
})
const draftElement = ref(null)
const missingTarget = ref(false)
const payload = shallowRef(null)
const snapshot = computed(() => payload.value?.snapshot)
const draft = computed(() => snapshot.value?.draft)
let located = null
watch([draft, () => props.returnTarget], async ([content, target]) => {
  if (!content || !target || located === target || !(target.activityId || target.sectionId)) return
  located = target
  await nextTick()
  if (content !== draft.value || !draftElement.value) return
  const entry = [...draftElement.value.querySelectorAll(target.activityId ? '[data-activity-id]' : '[data-section-id]')]
    .find(el => target.activityId ? el.dataset.activityId === target.activityId : el.dataset.sectionId === target.sectionId)
  missingTarget.value = !entry
  entry?.focus({ preventScroll: true })
  entry?.scrollIntoView({ block: 'center' })
}, { flush: 'post' })
const activityCount = computed(() => draft.value?.sections.reduce((n, section) => n + section.activities.length, 0) || 0)
const loading = ref(false)
const error = ref('')
const reload = ref(0)
const load = () => { reload.value++ }
const hasFailures = computed(() => draft.value?.sections.some(section => section.activities.some(activity => activity.status !== 'GENERATED')))
const editVisible = ref(false)
const editTitle = ref('')
const editAction = shallowRef(null)
const editRevision = ref(null)
const saving = ref(false)
const writeError = ref('')
const changeVisible = ref(false)
const changeLabel = ref('')
const rewriteRequest = shallowRef(null)
const restoreRequest = shallowRef(null)
const historyVisible = ref(false)
const historyLoading = ref(false)
const historyError = ref('')
const history = shallowRef([])
const historyRevision = ref(null)
const historyActivity = ref('')
const historySection = ref('')
const historyAfter = ref('')
const selectedHistory = computed(() => history.value.find(item => item.revision === historyRevision.value))
const historyAnchors = computed(() => draft.value?.sections.find(item => item.id === historySection.value)?.activities
  .filter(item => item.id !== historyActivity.value) || [])

const problemMessage = problem => problem?.response?.data?.msg || problem?.message || '当前修改未保存，请重试。'

function openEdit(title, action) {
  writeError.value = ''
  editTitle.value = title
  editAction.value = action
  editRevision.value = snapshot.value.revision
  editVisible.value = true
}

async function saveOperation(operation, expectedRevision = snapshot.value.revision) {
  if (saving.value) return false
  saving.value = true
  writeError.value = ''
  try {
    const response = await editPreparationInteractiveDraft(props.projectId, props.lessonKey, { expectedRevision, operations: [operation] })
    payload.value = requireSuccess(response).data
    emit('changed')
    return true
  } catch (problem) {
    writeError.value = problemMessage(problem)
    if (problem?.response?.status === 409) load()
    return false
  } finally { saving.value = false }
}

async function saveForm(operation) {
  if (await saveOperation(operation, editRevision.value)) editVisible.value = false
}

async function remove(type, item) {
  const expectedRevision = snapshot.value.revision
  try { await ElMessageBox.confirm(`从本课时草稿移除「${item.title}」？`, '删除内容', { type: 'warning' }) }
  catch { return }
  await saveOperation({ type, targetId: item.id }, expectedRevision)
}

function moveSection(item, index, offset) {
  const anchor = draft.value.sections[index + offset - (offset < 0 ? 1 : 0)]
  saveOperation({ type: 'move-section', targetId: item.id, afterId: anchor?.id || null })
}

async function review() {
  if (saving.value) return
  saving.value = true
  writeError.value = ''
  try {
    payload.value = requireSuccess(await reviewPreparationInteractiveDraft(props.projectId, props.lessonKey, snapshot.value.revision)).data
    emit('changed')
  } catch (problem) {
    writeError.value = problemMessage(problem)
    if (problem?.response?.status === 409) load()
  } finally { saving.value = false }
}

function openRewrite(scope, targetId, title) {
  changeLabel.value = title
  restoreRequest.value = null
  rewriteRequest.value = {
    scope, lessonKey: props.lessonKey, targetId, expectedRevisions: { [props.lessonKey]: snapshot.value.revision },
  }
  changeVisible.value = true
}

async function openHistory() {
  historyVisible.value = true
  historyLoading.value = true
  history.value = []
  historyRevision.value = null
  historyActivity.value = ''
  historySection.value = ''
  historyAfter.value = ''
  historyError.value = ''
  try {
    const response = requireSuccess(await getPreparationInteractiveHistory(props.projectId, props.lessonKey))
    history.value = response.data.filter(item => item.revision < snapshot.value.revision)
    historyRevision.value = history.value[0]?.revision || null
  } catch (problem) {
    historyError.value = problemMessage(problem)
  } finally { historyLoading.value = false }
}

function openRestore() {
  changeLabel.value = `恢复修订 ${historyRevision.value} 中的${historyActivity.value ? '所选活动' : '整个课时'}`
  rewriteRequest.value = null
  restoreRequest.value = {
    expectedRevision: snapshot.value.revision, restoreRevisionId: historyRevision.value,
    activityId: historyActivity.value || null, sectionId: historySection.value || null, afterId: historyAfter.value || null,
  }
  historyVisible.value = false
  changeVisible.value = true
}

function refreshAfterChange() { load(); emit('changed') }

watch(() => [props.projectId, props.lessonKey, props.revision, reload.value], async ([id, lesson, revision], previous, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  if (id !== previous?.[0] || lesson !== previous?.[1] || !revision) payload.value = null
  error.value = ''
  loading.value = Boolean(revision)
  if (!id || !lesson || !revision) return
  try {
    const response = requireSuccess(await getPreparationInteractiveDraft(id, lesson, controller.signal))
    if (!controller.signal.aborted) payload.value = response.data
  } catch {
    if (!controller.signal.aborted) {
      payload.value = null
      error.value = '课时草稿暂时无法读取。'
    }
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })
</script>

<style scoped>
.draft-activity:focus, .draft-section:focus { outline: 2px solid var(--accent); outline-offset: 4px; }
.draft { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--space-5); max-width: 100%; overflow-wrap: anywhere; }
.draft-toolbar, .review-bar, .block-heading { display: flex; align-items: center; gap: var(--space-1); flex-wrap: wrap; }
.review-bar, .block-heading { justify-content: space-between; }
.review-bar { padding-bottom: var(--space-3); border-bottom: 1px solid var(--line-subtle); gap: var(--space-2); }
.revision { gap: var(--space-3); font-size: var(--text-sm); color: var(--text-subtle); }
.draft-toolbar :deep(.el-button.is-text) { padding: 6px 8px; font-size: var(--text-sm); }
.draft-toolbar :deep(.el-button.is-text:not(.el-button--primary)) { color: var(--text-subtle); }
.draft-toolbar :deep(.el-button.is-text .el-icon) { font-size: 15px; }
.draft-toolbar :deep(.el-button + .el-button) { margin-left: 0; }
.draft-section { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--space-3); min-width: 0; }
.draft-section + .draft-section { padding-top: var(--space-4); border-top: 1px solid var(--line-subtle); }
h3, h4, p { margin: 0; }
.block-heading h3 { font-size: var(--text-xl); line-height: 1.5; }
.block-heading h4 { font-size: var(--text-lg); line-height: 1.5; }
.draft-activity { display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--space-3); min-width: 0; padding: clamp(12px, 1.5vw, 20px); border: 1px solid var(--line-accent); border-radius: var(--radius-lg); }
.activity-reason { font-size: var(--text-sm); color: var(--text-subtle); }
.draft-markdown { font-size: clamp(15px, 1.1vw, 16px); line-height: 1.92; color: var(--text-body); text-wrap: pretty; }
.draft-markdown :deep(> :first-child) { margin-block-start: 0; }
.draft-markdown :deep(> :last-child) { margin-block-end: 0; }
.draft-markdown :deep(img) { max-width: 100%; height: auto; }
.draft-markdown :deep(pre), .draft-markdown :deep(table) { max-width: 100%; overflow: auto; }
.draft-markdown :deep(table) { display: block; }
.draft :deep(.sources) { color: var(--text-subtle); font-size: var(--text-xs); }
.draft :deep(.sources > .el-button) { font-size: var(--text-sm); }
@media (max-width: 520px) {
  .review-bar .draft-toolbar:not(.revision) { width: 100%; }
  .draft-toolbar :deep(.el-button.is-text) { padding-inline: 5px; }
  .block-heading { gap: 4px; }
}
</style>
