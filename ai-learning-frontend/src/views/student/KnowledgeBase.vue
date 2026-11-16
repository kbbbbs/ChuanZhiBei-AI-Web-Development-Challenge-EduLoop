<template>
  <div class="student-knowledge-page workspace-page">
    <PageHeader
      eyebrow="AI 学伴"
      title="智能学伴"
      description="查看课程资料、核实原文出处，让学习问答有据可查。"
    />
    <NativeKnowledgeWorkspace />
  </div>
</template>
<script setup>
import NativeKnowledgeWorkspace from '@/components/knowledge/NativeKnowledgeWorkspace.vue'
import PageHeader from '@/components/ui/PageHeader.vue'
</script>
