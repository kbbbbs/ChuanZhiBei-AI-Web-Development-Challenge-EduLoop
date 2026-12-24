import { getCourses } from '@/utils/course'
import { getTeachingClasses } from '@/api/teachingClass'
import { createTeachingContext } from './teachingContext.js'

const context = createTeachingContext({ getCourses, getTeachingClasses })

export function useTeachingContext() {
  return context
}

export function resetTeachingContext() {
  context.reset()
}
