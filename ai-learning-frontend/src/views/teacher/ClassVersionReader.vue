<template>
  <div v-if="lesson" class="class-reader">
    <aside class="lesson-sidebar-col">
      <el-button class="mobile-directory" :icon="Reading" :aria-expanded="expanded" @click="expanded=!expanded">
        {{ expanded ? '收起课程目录' : '选择课时' }}
      </el-button>
      <LessonOutline v-model="chapterId" :chapters="textbook" :title="courseTitle" :current-id="lesson.id"
        preview :class="{ expanded }" @select="selectLesson" />
    </aside>
    <div ref="main" class="lesson-main-col">
      <article class="lesson-main-card" :key="lesson.id">
        <header class="lesson-header">
          <div class="lesson-context">
            <span>第 {{ position + 1 }} 课时</span>
            <span v-if="activities">{{ activities }} 个互动活动</span>
            <span v-else>{{ video ? '视频学习' : '课文阅读' }}</span>
          </div>
          <h1>{{ lesson.title }}</h1>
        </header>
        <div class="lesson-content">
          <template v-if="hasVideo">
            <p v-if="loadingVideo" role="status">正在读取视频…</p>
            <PlyrVideoPlayer v-else-if="directVideo" :src="video" />
            <el-button v-else-if="video" tag="a" :href="video" target="_blank" rel="noopener noreferrer">打开学习视频</el-button>
            <p v-else role="status">该视频暂时无法播放</p>
          </template>
          <R19StudentLesson v-if="lesson.r19" preview :packet="lesson.r19"
            :preview-answer="(blockId, answer, signal) => tryAnswer(lesson.id, blockId, answer, signal)" />
          <LessonPageRenderer v-else-if="page" preview :lesson="lesson" :page="page" :resolve-url="resolveResourceUrl" />
          <el-empty v-else-if="!hasVideo" description="该课时暂无可预览的内容" />
        </div>
        <div class="lesson-actions">
          <el-button :disabled="position <= 0" @click="selectLesson(lessons[position-1])">上一课时</el-button>
          <el-button type="primary" :disabled="position >= lessons.length-1" @click="selectLesson(lessons[position+1])">下一课时</el-button>
        </div>
      </article>
    </div>
  </div>
  <el-empty v-else description="这个版本暂时没有课时" />
</template>

<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { Reading } from '@element-plus/icons-vue'
import LessonOutline from '@/components/learning/LessonOutline.vue'
import LessonPageRenderer from '@/components/learning/LessonPageRenderer.vue'
import { lessonPage } from '@/components/learning/lessonPage'
import R19StudentLesson from '@/components/learning/r19/R19StudentLesson.vue'
import PlyrVideoPlayer from '@/components/player/PlyrVideoPlayer.vue'
import { resolveResourceUrl } from '@/utils/backendUrl'
import { getLessonPlayback } from '@/api/videoResource'
import { readingIndex } from './classReadingPosition'

const props = defineProps({
  textbook: {type: Array, required: true},
  courseTitle: String,
  bookmark: Object,
  classId: {type: Number, required: true},
  tryAnswer: {type: Function, required: true},
})
const emit = defineEmits(['reading'])
const lessons = computed(() => props.textbook.flatMap(ch => ch.lessons || []))
const position = ref(readingIndex(lessons.value, props.bookmark))
const chapterId = ref(props.textbook.find(ch => ch.lessons?.includes(lessons.value[position.value]))?.id)
const expanded = ref(false)
const main = ref(null)
const lesson = computed(() => lessons.value[position.value])
const activities = computed(() => lesson.value?.r19?.content?.lesson?.blocks?.filter(b=>b.type==='activity').length)
const hasVideo = computed(() => ['video_url','video_link','video_file'].includes(lesson.value?.resourceType))
const loadingVideo = ref(false)
const playUrl = ref('')
const video = computed(() => hasVideo.value ? resolveResourceUrl(playUrl.value || lesson.value.videoUrl || lesson.value.resourceUrl) : '')
watch(lesson, async (item, previous, onCleanup) => {
  if (item) {
    const chapter = props.textbook.find(ch => ch.lessons?.includes(item))?.title
    emit('reading',{id:item.id,position:position.value,title:item.title,chapter})
  }
  playUrl.value = ''
  loadingVideo.value = false
  if (!hasVideo.value || !item.videoResourceId || item.id <= 0) return
  let active = true
  onCleanup(() => { active = false })
  loadingVideo.value = true
  try {
    const {data} = await getLessonPlayback(item.id, props.classId)
    if (active && data?.status === 'READY' && String(data.videoResourceId) === String(item.videoResourceId)) {
      playUrl.value = data.playUrl || ''
    }
  } catch {
    // The snapshot can still have a directly playable resource.
  } finally {
    if (active) loadingVideo.value = false
  }
}, {immediate:true})
const directVideo = computed(() => /\.(mp4|webm|mov|m3u8)(?:$|[?#])/i.test(video.value))
const page = computed(() => hasVideo.value && !lesson.value.content && !lesson.value.page?.blocks?.length
  ? null : lessonPage(lesson.value))

async function selectLesson(next) {
  const index = lessons.value.findIndex(l => l.id === next?.id)
  if (index < 0) return
  position.value = index
  chapterId.value = props.textbook.find(ch => ch.lessons?.some(l => l.id === next.id))?.id
  expanded.value = false
  await nextTick()
  const top = main.value?.getBoundingClientRect().top
  if (top < 60 || top > window.innerHeight * 0.7) main.value?.scrollIntoView({block:'start'})
}
</script>

<style scoped>
.class-reader {display:grid;align-items:start;grid-template-columns:clamp(218px,23%,280px) minmax(0,1fr);border-top:1px solid var(--line-subtle)}
.lesson-sidebar-col {position:sticky;top:0;max-height:calc(100dvh - var(--topbar-height) - 40px);overflow:auto;scrollbar-width:thin;padding:16px 16px 12px 0}
.lesson-sidebar-card {--el-card-padding:0;border:0!important;box-shadow:none!important;border-radius:0!important}
.lesson-sidebar-card :deep(.el-card__header) {border:0;padding:0 0 14px}
.lesson-sidebar-card :deep(.lesson-item) {border-radius:5px}
.lesson-main-col,.lesson-sidebar-col {min-width:0}
.lesson-main-col {border-inline-start:1px solid var(--line-subtle);align-self:stretch;padding:24px clamp(20px,3vw,56px)}
.lesson-main-card {max-width:880px;margin-inline:auto}
.lesson-header {color:var(--text-strong);font-weight:600;margin-bottom:20px}
.lesson-context {display:flex;gap:12px;flex-wrap:wrap;color:var(--text-subtle);font-size:13px;margin-bottom:10px;font-weight:400}
.lesson-context span+span {border-inline-start:1px solid var(--line-default);padding-inline-start:12px}
h1 {margin:0;font-size:clamp(1.2rem,1.6vw,1.6rem);line-height:1.4;overflow-wrap:anywhere}
.lesson-content {min-width:0;display:grid;grid-template-columns:minmax(0,1fr);gap:16px}
.lesson-actions {display:flex;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-top:24px;padding-top:20px;border-top:1px solid var(--line-subtle)}
.lesson-actions :deep(.el-button+.el-button) {margin-left:0}
.mobile-directory {display:none}
@media(max-width:920px) {
  .class-reader {grid-template-columns:minmax(0,1fr);gap:12px}
  .lesson-sidebar-col {position:static;max-height:350px;padding:12px 0 0}
  .lesson-main-col {padding:10px 0 0;border:0}
  .lesson-sidebar-card {margin-top:12px}
  .lesson-sidebar-card:not(.expanded) {display:none}
  .mobile-directory {display:flex;width:100%}
}
</style>
