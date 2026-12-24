<template>
  <div class="teacher-kb-page">
    <PageHeader v-if="!embedded"
      eyebrow="AI 备课"
      title="知识库管理"
      description="整理教学资料，明确共享范围，查看原文出处并进行问答与出题。"
    />
    <NativeKnowledgeWorkspace manage :course-id="courseId" :course-title="courseTitle"
      :workspace-tab="workspaceTab" :embedded="embedded" @select="library=$event" @generate="tasks?.open()" />
    <QuestionTaskDialog v-if="canGenerate" ref="tasks" :key="`${courseId}:${library.id}`"
      :library="library" :course-id="courseId" />
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useUserStore } from '@/store/user'
import NativeKnowledgeWorkspace from '@/components/knowledge/NativeKnowledgeWorkspace.vue'
import QuestionTaskDialog from '@/components/knowledge/QuestionTaskDialog.vue'
import PageHeader from '@/components/ui/PageHeader.vue'

const props = defineProps({ courseId: Number, courseTitle: String, workspaceTab: String, embedded: Boolean })
const user = useUserStore()
const library = ref(null)
const tasks = ref(null)
const canGenerate = computed(() => props.courseId && library.value?.id && !library.value.read_only &&
  user.isTeacher && String(library.value.owner_id) === String(user.userId))
</script>

<style scoped>
.teacher-kb-page {
  display: flex;
  flex-direction: column;
  width: min(100%, 1320px);
  margin: 0 auto;
}
</style>
