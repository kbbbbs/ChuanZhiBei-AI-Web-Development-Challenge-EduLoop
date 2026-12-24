<template>
  <section aria-label="互动课件班级学情">
    <header class="heading">
      <h2>互动学情</h2>
      <label v-if="periods.length">统计期间
        <select aria-label="发布期间" v-model="periodId" @change="loadReport">
          <option v-if="!periods.some(p => !p.closedAt)" :value="null">本期 · 未开放</option>
          <option v-for="period in periods" :key="period.id" :value="period.id">
            {{ period.closedAt ? '历史' : '本期' }} · 第 {{ period.pointerVersion }} 次开放
          </option>
        </select>
      </label>
    </header>
    <p v-if="error" role="alert">{{ error }} <el-button link type="primary" @click="changeClass">重新读取</el-button></p>
    <p v-if="loading" role="status">正在读取班级学情…</p>
    <template v-else-if="report && !error">
      <p v-if="historical" class="muted">按该期间关闭时的名册统计，查看历史数据不会更改本班教学内容。</p>
      <p v-if="!report.activities.length" class="empty">{{ historical ? '该历史期间暂无互动课件' : '本期暂无互动课件' }}</p>
      <section v-else aria-label="活动总体统计">
        <h3 class="outcome">{{ outcome.headline }}</h3>
        <div v-if="outcome.unanswered != null && report.rosterSize" class="people" :class="{continuous:report.rosterSize>30}" aria-hidden="true">
          <template v-if="report.rosterSize<=30">
            <i v-for="n in report.rosterSize" :key="n" :class="{active:n<=outcome.answered}"></i>
          </template>
          <i v-else class="active" :style="{width:(100*outcome.answered/report.rosterSize)+'%'}"></i>
        </div>
        <p class="muted">
          <template v-if="outcome.unanswered">{{ outcome.unanswered }} 人尚未作答。</template>
          <template v-if="outcome.unanswered == null">统计名册 {{ report.rosterSize }} 人。</template>
          参与和完成按名册人数计算<span v-if="hasQuestions">，正确率只统计该活动已作答的学生</span>。
        </p>
        <section v-for="group in groups" :key="group.release" class="lesson-section">
          <div class="heading">
            <h3>{{ group.title || '课时活动' }}</h3>
            <router-link v-if="!historical && group.lessonId" :to="{query:{courseId,tab:'content',lessonId:group.lessonId}}">查看教学内容</router-link>
          </div>
          <table :aria-label="group.title || '互动活动'">
            <thead>
              <tr><th scope="col">活动</th><th scope="col">参与</th><th scope="col">完成</th><th scope="col">首次答对</th><th scope="col">最近答对</th><th scope="col">作答次数</th></tr>
            </thead>
            <tbody>
              <tr v-for="activity in group.activities" :key="activityKey(activity)">
                <th scope="row">{{ activity.title }}</th>
                <td v-for="metric in metricRows(activity,report.rosterSize)" :key="metric.label">
                  <span v-if="metric.rate != null" role="meter" :aria-label="metric.label" aria-valuemin="0" aria-valuemax="100"
                    :aria-valuenow="percentValue(metric.rate)" :aria-valuetext="percentage(metric.rate)" :title="percentage(metric.rate)">
                    {{ metric.fraction }}
                  </span>
                  <span v-else>{{ metric.fraction }}</span>
                </td>
                <td>{{ activity.attempts == null ? '—' : activity.attempts + ' 次' }}</td>
              </tr>
            </tbody>
          </table>
          <template v-for="activity in group.activities" :key="activityKey(activity)">
            <div v-if="activity.attempts != null" class="responses">
              <strong v-if="group.gradedCount>1">{{ activity.title }}</strong>
              <p class="muted" v-for="(choice,index) in activity.firstMistakes" :key="index">
                首答错项「{{ choice.label }}」<span>{{ choice.count }} 人选择，其中 {{ choice.corrected }} 人最近答对。</span>
              </p>
              <button class="detail-link" type="button" @click="openAttempts(activity)"
                :aria-expanded="!!selected && activityKey(selected)===activityKey(activity)">查看作答明细</button>
            </div>
          </template>
          <details class="rates">
            <summary>比例和版本口径</summary>
            <div v-for="activity in group.activities" :key="activityKey(activity)">
              <strong>{{ activity.title }}</strong>
              <p><template v-for="metric in metricRows(activity,report.rosterSize)" :key="metric.label">
                <span v-if="!metric.correctness || activity.attempts != null">{{ metric.label }} {{ percentage(metric.rate) }}</span>
              </template></p>
              <small>课时版本 {{ activity.lessonReleaseId }} · 活动 {{ activity.activityId }} · 版本 {{ activity.activityVersion }}</small>
            </div>
          </details>
        </section>
        <p class="muted note">互动记录不计入正式成绩。</p>
      </section>
    </template>
    <section v-if="selected" ref="details" tabindex="-1" class="attempt-view" aria-label="个人作答明细">
      <div class="heading">
        <h3>{{ selected.title }} · 作答明细</h3>
        <el-button text :icon="Close" @click="closeAttempts">收起明细</el-button>
      </div>
      <div class="heading">
        <label>学生
          <select v-model="studentId" @change="loadAttempts(false)">
            <option :value="null">全部学生</option>
            <option v-for="learner in report.learners" :key="learner.studentId" :value="learner.studentId">
              {{ learner.displayName || '学生 ' + learner.studentId }}
            </option>
          </select>
        </label>
        <span v-if="!detailLoading && !detailError && items.length" class="muted">{{ nextBefore ? '已加载' : '共' }} {{ items.length }} 次作答</span>
      </div>
      <p v-if="detailError" role="alert">{{ detailError }}</p>
      <R19AttemptRows v-if="items.length || !detailLoading && !detailError" :attempts="items" :learners="learnerNames" :complete="!nextBefore" />
      <el-button v-if="nextBefore || detailError" size="small" :loading="detailLoading" @click="loadAttempts(!!nextBefore)">
        {{ detailError ? '重新读取' : '查看更多作答' }}
      </el-button>
      <p v-else-if="detailLoading" role="status">正在读取作答…</p>
    </section>
  </section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { Close } from '@element-plus/icons-vue'
import request from '@/utils/request'
import { requireSuccess } from '@/utils/apiHelpers'
import R19AttemptRows from './R19AttemptRows.vue'
import { classOutcome, metricRows, lessonGroups } from './classReport'

const props = defineProps({ courseId: {type:Number,required:true}, classId: {type:Number,required:true} })
const periodId = ref(null)
const report = shallowRef(null)
const loading = ref(false)
const error = ref('')
const selected = shallowRef(null)
const details = ref(null)
const studentId = ref(null)
const items = ref([])
const nextBefore = ref(null)
const detailLoading = ref(false)
const detailError = ref('')
let pending
let activeDetails
const periods = computed(() => report.value?.periods || [])
const historical = computed(() => Boolean(periods.value.find(p => p.id===periodId.value)?.closedAt))
const outcome = computed(() => classOutcome(report.value))
const groups = computed(() => lessonGroups(report.value.activities))
const hasQuestions = computed(() => report.value.activities.some(a => a.attempts != null))
const learnerNames = computed(() => Object.fromEntries((report.value?.learners || []).map(row => [row.studentId, row.displayName])))
const path = () => `/courses/${props.courseId}/r19`
const classPath = () => path() + '/classes/' + props.classId
const rateFormat = new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 1 })
const percentage = value => value == null ? '—' : rateFormat.format(value)
const percentValue = rate => Math.round(rate * 1000) / 10
const activityKey = row => `${row.lessonReleaseId}:${row.activityId}:${row.activityVersion}`
const errorMessage = failure => failure?.response?.data?.msg || '这部分数据暂时无法读取。'

function changeClass() {
  periodId.value = null
  report.value = null
  loadReport()
}

async function loadReport() {
  pending?.abort()
  activeDetails?.abort()
  selected.value = null
  const run = pending = new AbortController()
  error.value = ''
  loading.value = true
  try {
    const { data } = requireSuccess(await request.get(classPath() + '/analytics', {
      params: { periodId: periodId.value }, signal: run.signal, silentError: true,
    }))
    if (run.signal.aborted) return
    const period = data.periods.find(row => row.id === data.periodId)
    if (periodId.value != null && period?.id !== periodId.value) throw new Error('发布期间已变化')
    // Older servers may default to a closed period even when no period was requested.
    if (periodId.value == null && period?.closedAt) {
      report.value = { periods: data.periods, activities: [] }
    } else {
      report.value = data
      periodId.value = data.periodId
    }
  } catch (failure) {
    if (!run.signal.aborted) {
      report.value = null
      error.value = errorMessage(failure)
    }
  } finally {
    if (run === pending) loading.value = false
  }
}

function openAttempts(activity) {
  if (selected.value && activityKey(selected.value) === activityKey(activity)) return closeAttempts()
  selected.value = activity
  studentId.value = null
  loadAttempts(false)
  nextTick(() => { details.value?.focus(); details.value?.scrollIntoView({ block: 'nearest' }) })
}

function closeAttempts() {
  activeDetails?.abort()
  selected.value = null
}

async function loadAttempts(more) {
  activeDetails?.abort()
  const run = activeDetails = new AbortController()
  if (!more) {
    items.value = []
    nextBefore.value = null
  }
  detailError.value = ''
  detailLoading.value = true
  try {
    const { lessonReleaseId, activityId, activityVersion } = selected.value
    const { data } = requireSuccess(await request.get(classPath() + '/attempts', {
      params: { periodId: periodId.value, lessonReleaseId, activityId, activityVersion, studentId: studentId.value,
        before: more ? nextBefore.value : undefined },
      signal: run.signal, silentError: true,
    }))
    if (run.signal.aborted) return
    items.value = [...items.value, ...data.attempts]
    nextBefore.value = data.nextBefore
  } catch (failure) {
    if (!run.signal.aborted) detailError.value = errorMessage(failure)
  } finally {
    if (run === activeDetails) detailLoading.value = false
  }
}

function cancel() { pending?.abort(); activeDetails?.abort(); selected.value = null }
watch(() => [props.courseId, props.classId], changeClass, { immediate:true })
onBeforeUnmount(cancel)
</script>

<style scoped>
section {min-width:0;overflow-wrap:anywhere}
.heading,.heading label {display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.heading {justify-content:space-between}
.heading label {font-size:14px;color:var(--text-subtle);max-width:100%}
select {height:36px;max-width:100%;min-width:0;border:1px solid var(--line-default);background:var(--surface-base);
  color:var(--text-strong);font:inherit;padding:0 10px;border-radius:6px}
h2,h3 {margin:0;font-weight:650;color:var(--text-strong);line-height:1.5}
h2 {font-size:19px}
h3 {font-size:17px}
.outcome {margin-top:16px;font-size:22px}
.people {display:flex;gap:4px;margin:10px 0 8px;width:min(300px,100%);height:7px}
.people i {flex:1;background:var(--line-subtle);border-radius:2px}
.people .active {background:var(--accent)}
.people.continuous {background:var(--line-subtle)}
.people.continuous i {flex:none}
.muted,.empty,.rates {font-size:14px;color:var(--text-subtle);line-height:1.65}
.empty {margin:20px 0;padding:20px 0;text-align:center}
.muted {margin:8px 0}
.lesson-section {margin-top:24px}
table {border-collapse:collapse;width:100%;text-align:center;margin:10px 0;table-layout:fixed;font-variant-numeric:tabular-nums}
th,td {padding:10px 7px;border-bottom:1px solid var(--line-subtle);font-weight:400;font-size:15px;line-height:1.5}
thead th {background:var(--surface-canvas);color:var(--text-secondary);font-size:14px}
th:first-child {width:26%;text-align:left}
.responses {margin:12px 0}
a,.detail-link {font-size:14px;color:var(--accent);text-decoration:none}
.detail-link {border:0;background:transparent;padding:6px 0;cursor:pointer;display:block}
a:hover,.detail-link:hover {text-decoration:underline}
.rates summary {cursor:pointer;width:fit-content}
.rates div {margin-top:10px}
.rates p {margin:3px 0}
.rates span {display:inline-block;margin-right:16px;font-variant-numeric:tabular-nums}
.rates small,.note {font-size:13px}
.note {margin:16px 0 0}
.attempt-view {margin-top:20px;scroll-margin-block:16px}
.attempt-view .heading {margin-bottom:10px}
@media(max-width:720px) {
  h2 {font-size:18px}
  h3 {font-size:16px}
  .outcome {font-size:19px}
  .heading label,.muted,.rates,.detail-link,a {font-size:13px}
  th,td,thead th {font-size:12px;padding:8px 2px}
  th:first-child {width:22%}
  thead th:nth-child(2),thead th:nth-child(3) {width:12%}
  thead th {text-wrap:balance}
  select {padding:0 6px;font-size:13px}
}
</style>
