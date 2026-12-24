<template>
  <section aria-label="作答筛选与记录" :aria-busy="loading">
    <el-checkbox v-model="onlyClass" @change="load(false)">仅查看当前教学班</el-checkbox>
    <el-checkbox v-if="lessonReleaseId" v-model="onlyVersion" @change="load(false)">仅查看当前课时版本</el-checkbox>
    <p v-if="error" role="alert">{{ error }}</p>
    <R19AttemptRows v-if="items.length || !loading && !error" :attempts="items" />
    <el-button v-if="nextBefore || error" size="small" :loading="loading" @click="load(!!nextBefore)">
      {{ error ? '重新读取' : '查看更多作答' }}
    </el-button>
    <p v-else-if="loading" role="status">正在读取作答历史…</p>
  </section>
</template>

<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import request from '@/utils/request'
import { requireSuccess } from '@/utils/apiHelpers'
import R19AttemptRows from './R19AttemptRows.vue'

const props = defineProps({ courseId: Number, classId: Number, lessonReleaseId: String })
const items = ref([])
const nextBefore = ref(null)
const loading = ref(false)
const error = ref('')
const onlyClass = ref(true)
const onlyVersion = ref(true)
let pending

async function load(more) {
  pending?.abort()
  const run = new AbortController()
  pending = run
  if (!more) {
    items.value = []
    nextBefore.value = null
  }
  error.value = ''
  loading.value = true
  try {
    const { data } = requireSuccess(await request.get(`/courses/${props.courseId}/r19/my-attempts`, {
      params: {
        classId: onlyClass.value ? props.classId : undefined,
        lessonReleaseId: onlyVersion.value ? props.lessonReleaseId : undefined,
        before: more ? nextBefore.value : undefined,
      },
      signal: run.signal, silentError: true,
    }))
    if (run.signal.aborted) return
    items.value = [...items.value, ...data.attempts]
    nextBefore.value = data.nextBefore
  } catch {
    if (!run.signal.aborted) error.value = '作答历史暂时无法读取。'
  } finally {
    if (run === pending) loading.value = false
  }
}

watch(() => [props.classId, props.lessonReleaseId, props.courseId], () => {
  onlyClass.value = onlyVersion.value = true
  load(false)
}, { immediate: true })
onBeforeUnmount(() => pending?.abort())
</script>
