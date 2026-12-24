import { getRecords, getTotal, requireSuccess } from '../../utils/apiHelpers.js'

// Route IDs are positive Java Integer values. Do not coerce repeated or blank query parameters.
function positiveId(value) {
  if (!['number', 'string'].includes(typeof value) || !/^[1-9]\d*$/.test(value)) return null
  return Number(value) <= 2147483647 ? Number(value) : null
}

export function learningLocation({ params, query }) {
  const courseId = positiveId(params.courseId)
  const classId = positiveId(query.classId)
  const lessonId = positiveId(query.lessonId)
  if (!courseId || (query.classId !== undefined && !classId) || (query.lessonId !== undefined && !lessonId)) return null
  return { courseId, classId, lessonId }
}

export function learningTarget(name, { courseId, classId, lessonId }) {
  return { name, params: { courseId }, query: lessonId ? { classId, lessonId } : { classId } }
}

export function selectPathNode(path, lessonId) {
  if (lessonId) return path.find(node => node.unlocked && Number(node.id) === lessonId)
  return path.find(node => node.unlocked && Number(node.progress || 0) < 100)
    || path.findLast(node => node.unlocked)
}

export async function readStudentClasses(get, isCurrent = () => true) {
  const classes = new Map()
  let seen = 0
  for (let pageNum = 1; isCurrent(); pageNum++) {
    const { data } = requireSuccess(await get('/teaching-classes/my', { params: { pageNum, pageSize: 100 } }))
    if (!isCurrent()) return []
    const records = getRecords(data)
    for (const row of records) {
      const id = positiveId(row?.id)
      const courseId = positiveId(row?.courseId)
      if (!id || !courseId || Number(row.status ?? 1) !== 1 || row.courseOpen === false) continue
      classes.set(id, { ...row, id, courseId })
    }
    seen += records.length
    if (seen >= getTotal(data)) break
    if (!records.length) throw new Error('班级列表不完整')
  }
  return [...classes.values()]
}

// /experience validates student membership for this exact course and class. Legacy courses
// omit release metadata. For versioned lessons, also check the IDs echoed in the response.
export function requireClassExperience(response, { courseId, classId }) {
  const { data } = requireSuccess(response)
  const matches = item => (item.courseId == null || positiveId(item.courseId) === courseId)
    && (item.classId == null || positiveId(item.classId) === classId)
  if (!classId || !data || !matches(data)) throw new Error('课程与班级不匹配')
  for (const chapter of data.textbook || []) {
    for (const { id, r19 } of chapter.lessons || []) {
      if (r19 && (!matches(r19) || Number(r19.lessonId) !== Number(id)
        || (r19.courseReleaseId != null && r19.courseReleaseId !== data.courseReleaseId))) {
        throw new Error('课时与班级或发布版本不匹配')
      }
    }
  }
  return data
}

// Keep only the last opened location on this device. Neither a visit nor a
// local cache entry is evidence of progress, completion or authorization.
function recentKey(userId) {
  return 'eduloop:recent-lesson:student:' + positiveId(userId)
}

function locator(value) {
  const courseId = positiveId(value?.courseId)
  const classId = positiveId(value?.classId)
  const lessonId = positiveId(value?.lessonId)
  if (courseId && classId && lessonId) return { courseId, classId, lessonId }
}

export function rememberLesson(userId, location, experience, storage) {
  const target = locator(location)
  if (!positiveId(userId) || !target || !selectPathNode(experience.path || [], target.lessonId)) return
  if ((experience.classId != null && positiveId(experience.classId) !== target.classId)
    || (experience.courseId != null && positiveId(experience.courseId) !== target.courseId)) return
  try {
    const cache = storage ?? globalThis.localStorage
    cache.setItem(recentKey(userId), JSON.stringify({ ...target, courseReleaseId: experience.courseReleaseId ?? null }))
  } catch { /* Storage is optional. */ }
}

export function readRecent(userId, storage) {
  if (!positiveId(userId)) return null
  try {
    const saved = JSON.parse((storage ?? globalThis.localStorage).getItem(recentKey(userId)))
    const target = locator(saved)
    return target ? { ...target, courseReleaseId: saved.courseReleaseId ?? null } : null
  } catch { return null }
}

export async function checkRecent(get, classes, saved) {
  // With a single open class the server can identify the next lesson on a new
  // device. Never infer a recent class from the order of a multi-class list.
  if (!saved && classes.length !== 1) return null
  const target = saved ? locator(saved) : { courseId: classes[0].courseId, classId: classes[0].id }
  const row = target && classes.find(item => item.id === target.classId && item.courseId === target.courseId)
  if (!row) return { status: 'unavailable' }
  const info = { ...target, className: row.className }
  try {
    const response = await get('/courses/' + target.courseId + '/experience', {
      params: { classId: target.classId }, silentError: true,
    })
    if (['403', '404'].includes(String(response?.code))) return { status: 'unavailable' }
    const experience = requireClassExperience(response, target)
    const path = experience.path || []
    const node = selectPathNode(path, target.lessonId)
    if (!saved && !node) return null
    if (!node || !positiveId(node.id) || (saved && (experience.courseReleaseId ?? null) !== saved.courseReleaseId))
      return { ...info, status: 'updated' }
    return { ...info, lessonId: Number(node.id), title: node.title, courseTitle: experience.overview?.title,
      status: 'ready', fromProgress: !saved, total: path.length,
      newCourse: path.every(item => !Number(item.progress)),
      completed: path.filter(item => Number(item.progress) === 100).length }
  } catch (error) {
    if ([403, 404].includes(error?.response?.status)) return { status: 'unavailable' }
    return { status: 'failed' }
  }
}
