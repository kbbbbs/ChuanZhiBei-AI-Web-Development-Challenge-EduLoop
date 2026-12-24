import { watch } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '@/store/user'
import { useTeachingContext } from './useTeachingContext'

// Only carry an explicit, validated link into a list. The user can still clear
// the local search without changing the teaching selection on the dashboard.
export function useAssessmentScope(names, field, apply) {
  const route = useRoute()
  const user = useUserStore()
  const context = useTeachingContext()
  watch([() => route.name, () => route.query[field], () => route.query.courseId,
    () => field === 'classId' ? route.query.sessionId : undefined], async ([name, value, ,session], previous, onCleanup) => {
    if (!names.includes(name)) return
    // Clearing a focused row is a local search action, keep the user's filters.
    if (session == null && previous?.[3] != null && previous[0] === name &&
        previous[1] === value && previous[2] === route.query.courseId) return
    if (!user.isTeacher || value == null) return apply(null)
    if (field === 'courseId') apply(null, true)
    let cancelled = false
    onCleanup(() => { cancelled = true })
    await context.sync(user, { courseId: route.query.courseId, classId: route.query.classId })
    if (cancelled) return
    const selected = context[field]
    const valid = context.ready && !context.invalidLink && selected && String(selected) === value
    apply(valid ? selected : null, !valid)
  }, { immediate: true })
}
