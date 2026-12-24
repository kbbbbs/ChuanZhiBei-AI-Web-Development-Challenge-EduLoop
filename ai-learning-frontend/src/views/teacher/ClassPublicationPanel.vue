<template>
  <section class="publication-panel" data-testid="r19-publication-panel" aria-label="教学内容预览">
    <p v-if="loading" role="status">正在读取课程版本…</p>
    <template v-else-if="screen">
      <header class="version-bar">
        <div class="version-info">
          <template v-if="screen.current">
            <span>本班正在使用</span>
            <strong>{{ screen.current.title }}</strong>
            <span>{{ scale(screen.current) }}</span>
          </template>
          <span v-else>本班暂未发布教学内容</span>
        </div>
        <div class="actions">
          <label for="course-draft">课程草稿</label>
          <select id="course-draft" v-model="projectId" aria-label="选择版本" :disabled="busy || !screen.versions.length" @change="changeVersion">
            <option value="">{{ screen.current ? '本班当前版本' : '选择完整课程草稿' }}</option>
            <option v-for="item in screen.versions" :key="item.projectId" :value="item.projectId">{{ label(item) }}</option>
          </select>
          <el-button v-if="screen.versions.length" type="primary" aria-label="发布" :title="'发布到'+group.className"
            :loading="busy" :disabled="!canPublish" @click="publish">发布到{{ group.className }}</el-button>
          <router-link v-else :to="preparation()">前往智能备课</router-link>
        </div>
        <p v-if="group.status===0" class="switch-note" role="status">教学班已结束，不能更新教学内容。</p>
        <p v-else-if="selected && !problem" class="switch-note" role="status">
          草稿预览 · {{ scale(selected) }}。发布后仅本班切换整份课程，其他班不变。
        </p>
        <p v-else-if="notice" class="switch-note" role="status">{{ notice }}</p>
        <p v-else-if="!problem && !success && !screen.versions.length">暂无其他可发布的完整课程草稿。</p>

      </header>
    </template>
    <p v-if="success" role="status" class="success">{{ success }}</p>
    <p v-if="problem" role="alert" class="problem">
      {{ problem }}
      <router-link v-if="repairId" :to="preparation(repairId)">前往智能备课处理</router-link>
      <el-button v-else-if="!screen || !preview" text type="primary" :disabled="loading || busy" @click="load()">重新读取</el-button>
    </p>
    <p v-if="reading" class="waiting" role="status">正在加载课时内容…</p>
    <ClassVersionReader v-else-if="preview" :key="preview.versionKey || 'initial'" :course-title="courseTitle" :class-id="classId"
      :textbook="preview.textbook" :try-answer="tryAnswer" :bookmark="bookmark"
      @reading="bookmark = $event" />
    <el-empty v-else-if="screen && !shown && !problem" description="本班还未发布课程，请先选择版本预览。" />
  </section>
</template>

<script setup>
import { computed, ref, shallowRef, onBeforeUnmount, watch } from 'vue'
import request from '@/utils/request'
import { useConfirm } from '@/composables/useConfirm'
import { requireSuccess } from '@/utils/apiHelpers'
import ClassVersionReader from './ClassVersionReader.vue'
import { matchingLesson } from './classReadingPosition'

const props = defineProps({
  group: { type: Object, required: true },
  courseId: { type: Number, required: true },
  courseTitle: String,
  initialProjectId: String,
  initialLessonId: String,
})
const { confirmSubmit } = useConfirm()
const emit = defineEmits(['busy','opened'])
// The parent remounts this panel when the class or linked preparation changes.
const courseId = props.courseId
const classId = props.group.id
const path = '/courses/' + courseId + '/r19/publications/classes/' + classId
const preparation = id => ({path:'/courses/'+courseId, query:{tab:'preparation',projectId:id,prepStep:id?2:undefined}})
const scale = version => version.chapterCount + ' 章 · ' + version.lessonCount + ' 课时'
const duplicateNames = computed(() => {
  const seen = new Set(), duplicates = new Set()
  for (const version of [screen.value?.current, ...(screen.value?.versions || [])]) {
    if (!version) continue
    if (seen.has(version.title)) duplicates.add(version.title)
    seen.add(version.title)
  }
  return duplicates
})
function label(version) {
  if (!duplicateNames.value.has(version.title)) return version.title
  return version.title + ' · ' + (version.createdAt?.slice(0,16).replace('T',' ') || '草稿 '+version.projectId)
}
const describe = error => error.response?.data?.msg || error.message || '读取失败，请稍后再试。'

const screen = shallowRef(null)
const preview = shallowRef(null)
const projectId = ref('')
const notice = ref('')
const bookmark = shallowRef(null)
const selected = computed(() => screen.value?.versions.find(v => v.projectId === projectId.value))
const shown = computed(() => selected.value || screen.value?.current)
const loading = ref(false)
const reading = ref(false)
const busy = ref(false)
const problem = ref('')
const success = ref('')
const repairId = ref(null)
const canPublish = computed(() => !!(selected.value && preview.value?.textbook.some(ch=>ch.lessons?.length))
  && props.group.status !== 0 && !busy.value && !reading.value && !repairId.value)
let command = null
let disposed = false
let pending

function params() {
  const {pointerVersion} = screen.value
  return selected.value ? {pointerVersion, projectId:projectId.value, versionKey:selected.value.versionKey} : {pointerVersion}
}

function checked(response) {
  if (String(response?.code) !== '200') throw Object.assign(Error(response?.msg || '请求失败'),{code:response?.code})
  return response.data
}

async function readPreview(switching = false) {
  pending?.abort()
  preview.value = null
  reading.value = false
  if (!shown.value) return
  const controller = new AbortController()
  pending = controller
  reading.value = true
  try {
    const data = checked(await request.get(path+'/preview',{params:params(),signal:controller.signal,silentError:true}))
    if (controller.signal.aborted) return
    if (data?.classId!==classId || data.courseId!==courseId || data.pointerVersion!==screen.value.pointerVersion ||
        (data.versionKey??null)!==(shown.value.versionKey??null) || !Array.isArray(data.textbook) ||
        (selected.value && data.projectId!==projectId.value)) {
      throw Error('预览与所选版本不一致，请重新读取。')
    }
    if (switching) bookmark.value = matchingLesson(data.textbook,bookmark.value)
    preview.value = data
  } catch(error) {
    if (controller.signal.aborted) return
    problem.value = describe(error)
    if (Number(error.response?.status || error.code)===422) repairId.value=projectId.value
  } finally {
    if (pending===controller) reading.value = false
  }
}

function changeVersion() {
  command = null
  repairId.value = null
  problem.value = success.value = notice.value = ''
  return readPreview(true)
}

async function tryAnswer(lessonId, activityId, answer, signal) {
  if (!preview.value || disposed) throw Error('请重新选择课时。')
  return checked(await request.post(path+'/preview/answer', {lessonId,activityId,answer},
    {params:params(),signal,silentError:true}))
}

async function load({ initial = false, publishedKey } = {}) {
  pending?.abort()
  preview.value = screen.value = null
  loading.value = true
  projectId.value = problem.value = notice.value = ''
  command = repairId.value = null
  try {
    const {data} = requireSuccess(await request.get(path,{silentError:true}))
    if (disposed) return
    if (data?.courseId !== courseId || data.classId !== classId || !Array.isArray(data.versions)) {
      throw Error('版本与当前教学班不匹配，请重新读取。')
    }
    screen.value = data
    if (!publishedKey || data.current?.versionKey !== publishedKey) bookmark.value = null
    if (initial && props.initialProjectId) {
      const draft = data.versions.find(v => String(v.projectId) === props.initialProjectId)
      if (draft) projectId.value = draft.projectId
      else if (String(data.current?.projectId) !== props.initialProjectId) {
        notice.value = data.current ? '指定草稿不可用，已显示本班当前教学内容。' : '指定草稿不可用，请选择其他完整课程草稿。'
      }
    } else if (initial && props.initialLessonId) {
      bookmark.value = {id: props.initialLessonId}
    }
  } catch (error) {
    problem.value = describe(error)
  } finally {
    loading.value = false
  }
  if (!disposed && screen.value) await readPreview()
}

async function publish() {
  if (!canPublish.value) return
  busy.value = true
  problem.value = success.value = ''
  try {
    const previous = screen.value.current
    const next = selected.value
    const summary = version => version ? '「' + label(version) + '」' + scale(version) : '尚未发布'
    if (!command) {
      const confirmed = await confirmSubmit(
        '将「' + props.group.className + '」的整份课程从' + summary(previous) + '切换为' + summary(next) +
        '。' + (props.group.courseOpen ? '' : '同时向本班开放课程。') + '其他班级的版本和权限保持不变。',
        { title: '发布到' + props.group.className, confirmButtonText: '确认发布', closeOnClickModal: false }
      )
      if (!confirmed || disposed || selected.value !== next || props.group.status === 0) return
    }
    // If only the receipt was lost, retry the same operation without publishing twice.
    command ??= {projectId: projectId.value, versionKey: selected.value.versionKey,
      pointerVersion: screen.value.pointerVersion, requestId: crypto.randomUUID()}
    const res = await request.post(path,command,{silentError:true})
    if (disposed) return
    if (String(res.code)!=='200') throw Object.assign(Error(res.msg || '发布失败'),{code:res.code})
    if (res.data?.classId !== classId || res.data.courseId !== courseId || !res.data.courseReleaseId ||
        (res.data.versionKey != null && res.data.versionKey !== command.versionKey) ||
        (res.data.projectId != null && res.data.projectId !== command.projectId)) {
      throw Error('未能核对发布结果，请重新读取。')
    }
    emit('opened',classId)
    const publishedKey = command.versionKey
    await load({publishedKey})
    if (screen.value?.current?.versionKey === publishedKey) {
      success.value = '发布成功，已更新「' + props.group.className + '」。'
    } else if (!problem.value) problem.value = '已收到回执，当前版本不一致，请重新读取核对。'
  } catch (error) {
    if (disposed) return
    const status = Number(error.response?.status || error.code)
    if (status === 422) repairId.value = projectId.value
    if ([400,403,404,409,410].includes(status)) await load()
    if (!problem.value) problem.value = describe(error)
  } finally {
    busy.value = false
  }
}

watch(busy, value => emit('busy',value), {flush:'sync'})
load({initial:true})
onBeforeUnmount(() => {disposed = true; pending?.abort(); emit('busy',false)})
</script>

<style scoped>
.publication-panel {display:grid;grid-template-columns:minmax(0,1fr);gap:16px;margin-bottom:60px;overflow-wrap:anywhere}
.version-bar {display:grid;grid-template-columns:minmax(0,1fr);gap:12px}
.version-info,.actions {display:flex;align-items:center;gap:8px 14px;min-width:0;flex-wrap:wrap}
.version-info {line-height:1.6;color:var(--text-secondary);font-size:14px}
.version-info strong {color:var(--positive);display:flex;align-items:center;gap:7px}
.version-info strong::before {content:'';width:7px;height:7px;flex:none;background:currentColor;border-radius:50%}
.actions label {font-weight:600;color:var(--text-strong);font-size:15px}
.actions .el-button,.actions a {margin-left:auto}
.actions .el-button {height:auto;min-height:38px;max-width:100%;white-space:normal;line-height:1.4;border-radius:6px}
select {min-width:0;width:min(48%,480px);height:38px;padding:0 12px;border:1px solid var(--line-default);border-radius:6px;
  background:var(--surface-base);font:inherit;font-size:14px;color:var(--text-body);text-overflow:ellipsis;cursor:pointer}
select:disabled {cursor:default;opacity:1}
select:focus-visible {outline:2px solid var(--accent);outline-offset:2px}
p {margin:0;color:var(--text-secondary);line-height:1.6;font-size:14px}
a {color:var(--accent);font-size:14px;white-space:nowrap;text-decoration:none}
a:hover {text-decoration:underline}
.switch-note {color:var(--el-color-warning-dark-2)}
.problem {background:var(--el-color-warning-light-9);color:var(--el-color-warning-dark-2);padding:12px;border-radius:6px}
.waiting {text-align:center;padding:44px}
.success {color:var(--positive)}
@media(max-width:760px) {
  .version-bar {gap:9px}
  .version-info,.actions {gap:8px}
  .actions .el-button,select {width:100%}
  select {padding-inline:6px;font-size:16px}
  select,.actions .el-button {min-height:44px}
}
</style>
