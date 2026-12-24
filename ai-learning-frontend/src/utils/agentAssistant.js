import { computed, ref } from 'vue'
import { useNarrowScreen } from '@/composables/useNarrowScreen'

// Keep one launcher, outside pages where floating controls can cover table or editor actions.
export function useAssistantInHeader(route, user) {
  const narrow = useNarrowScreen()
  return computed(() => ['Home', 'AssessmentCreate'].includes(route.name) ||
    (user.isTeacher && (['TeachingClassList', 'TeachingClassDetail', 'QuestionList', 'PaperList', 'HomeworkPaperList', 'CourseLibraries',
      'LessonPreparation', 'IntelligentResourceGen'].includes(route.name) ||
      (route.name === 'CourseDetail' && ['materials','preparation'].includes(route.query?.tab)))) ||
    (narrow.value && user.isAdmin && !route.meta?.hideChrome &&
      !['AgentChat', 'KnowledgeBase'].includes(route.name)))
}

// The teacher workbench and the floating window share a single conversation.
export const assistantPanelOpen = ref(false)
export const lessonChatExpanded = ref(false)
export const AGENT_ASSISTANT_OPEN_EVENT = 'agent-assistant:open'

export function openAgentAssistant(options = {}) {
  const detail = typeof options === 'string' ? { prompt: options } : options
  window.dispatchEvent(new CustomEvent(AGENT_ASSISTANT_OPEN_EVENT, { detail }))
}
