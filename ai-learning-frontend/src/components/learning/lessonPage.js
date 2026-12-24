export function lessonPage(richLesson, fallback = richLesson) {
  if (richLesson?.page?.blocks?.length) return richLesson.page
  const fallbackContent = richLesson?.content || fallback?.content || fallback?.resourceUrl || ''
  if (!fallbackContent) return null
  return {
    title: richLesson?.title || fallback?.title,
    summary: String(fallbackContent).replace(/\s+/g, ' ').slice(0, 120),
    blocks: [{ type: 'markdown', title: '核心讲解', content: fallbackContent }]
  }
}
