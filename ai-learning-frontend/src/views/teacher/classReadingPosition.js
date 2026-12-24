// Only restore an ordinal within the same published draft. Preview lesson IDs
// are negative, while the persisted lessons get their own positive IDs.
export function readingIndex(lessons, bookmark) {
  if (!bookmark) return 0
  const index = lessons.findIndex(lesson => String(lesson.id) === String(bookmark.id))
  if (index !== -1) return index
  const { position, title } = bookmark
  return Number.isInteger(position) && title && lessons[position]?.title === title ? position : 0
}

// Two drafts may reuse the same negative preview IDs for unrelated lessons.
export function matchingLesson(chapters, bookmark) {
  if (!bookmark?.chapter || !bookmark.title) return null
  const matches = chapters.filter(ch => ch.title === bookmark.chapter)
    .flatMap(ch => ch.lessons || []).filter(lesson => lesson.title === bookmark.title)
  return matches.length === 1 ? {id:matches[0].id} : null
}
