// Only copy known identifiers between course tabs. Never follow a supplied URL.
export function positiveId(value) {
  if (typeof value !== 'number' && typeof value !== 'string') return
  if (/^[1-9]\d*$/.test(String(value)) && Number.isSafeInteger(Number(value))) return String(value)
}
const key = value => typeof value === 'string' && /^[\p{L}\p{N}_.:-]{1,160}$/u.test(value) ? value : undefined
const present = data => Object.fromEntries(Object.entries(data).filter(([, value]) => value != null))

export function courseListPath(query) {
  const target = query.returnTo
  return typeof target === 'string' && /^\/courses(?:\?[^#]*)?$/.test(target) ? target : '/courses'
}

export function libraryContext(query) {
  if (query.from !== 'course-libraries') return {}
  return present({
    from: 'course-libraries', libraryPage: positiveId(query.libraryPage),
    libraryTitle: typeof query.libraryTitle === 'string' && query.libraryTitle ? query.libraryTitle.slice(0,100) : undefined,
  })
}

export function libraryTarget(query) {
  const { libraryPage, libraryTitle } = libraryContext(query)
  return { name: 'CourseLibraries', query: present({title: libraryTitle, page: Number(libraryPage)>1 ? libraryPage : undefined}) }
}

export function preparationContext(data) {
  const projectId = positiveId(data?.projectId)
  if (!projectId) return {}
  const step = String(data.prepStep)
  return present({
    projectId, prepStep: /^[0-4]$/.test(step) ? step : undefined,
    lessonKey: step === '2' ? key(data.lessonKey) : undefined,
    activityId: step === '2' ? key(data.activityId) : undefined,
    sectionId: step === '2' ? key(data.sectionId) : undefined,
  })
}

export function documentContext(data) {
  const documentId = key(data?.documentId)
  if (!documentId) return {}
  const documentVersion = positiveId(data.documentVersion)
  const sourceChunkId = documentVersion && typeof data.sourceChunkId === 'string'
    && /^[a-z0-9][a-z0-9_-]{0,79}$/.test(data.sourceChunkId) ? data.sourceChunkId : undefined
  return present({ documentId, documentVersion, sourceChunkId, sourcePage: sourceChunkId ? undefined : positiveId(data.sourcePage) })
}

export function workspaceQuery(query, tab, current, target) {
  // On leaving the editor only its saved identity is authoritative, including
  // when the teacher changed drafts without changing the URL.
  const preparation = preparationContext(current === undefined ? query : current)
  const source = tab === 'materials' ? documentContext(target === undefined ? query : target) : {}
  if (tab === 'materials' && target?.preview === 'source' && preparation.projectId) source.preview = 'source'
  const list = courseListPath(query)
  return { tab, ...libraryContext(query), ...(list === '/courses' ? {} : { returnTo: list }), ...preparation, ...source }
}
