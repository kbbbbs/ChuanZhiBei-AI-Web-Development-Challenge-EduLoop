import { reactive } from 'vue'
import { getRecords, getTotal, requireSuccess, scopedTeacherParams } from '../utils/apiHelpers.js'

function idOf(value) {
  if (typeof value === 'string' && /^[1-9]\d*$/.test(value)) value = Number(value)
  return Number.isInteger(value) && value > 0 && value <= 2147483647 ? value : null
}

// A supplied but malformed ID must remain distinguishable from an omitted filter.
const linkId = value => value == null ? null : idOf(value) ?? 0

function ownedOptions(rows, teacherId, accepts) {
  const options = new Map()
  for (const row of rows) {
    const id = idOf(row?.id)
    if (!id || options.has(id)) continue
    // The endpoints are scoped server-side. Reject inconsistent owner fields too.
    if (row.teacherId !== undefined && idOf(row.teacherId) !== teacherId) continue
    if (accepts(row)) options.set(id, { ...row, id })
  }
  return [...options.values()]
}

export async function readTeachingPages(read, params, current = () => true) {
  const rows = []
  for (let pageNum = 1; current(); pageNum++) {
    const response = await read({ ...params, pageNum, pageSize: 100 })
    if (!current()) return []
    const { data } = requireSuccess(response)
    if (![data, data?.records, data?.content, data?.data].some(Array.isArray)) {
      throw new Error('列表格式错误')
    }
    const page = getRecords(data)
    rows.push(...page)
    if (!page.length || rows.length >= getTotal(data)) break
  }
  return rows
}

const blank = () => ({
  courseId: null, classId: null, courses: [], classes: [],
  loading: false, ready: false, error: '', invalidLink: false,
})

export function createTeachingContext({ getCourses, getTeachingClasses, storage }) {
  let teacherId = null
  let generation = 0
  let coursesLoaded = false
  let classesFor = null
  let lastLink = {}
  let pending = null

  const ctx = reactive({
    ...blank(),
    get course() { return this.courses.find(row => row.id === this.courseId) ?? null },
    get teachingClass() { return this.classes.find(row => row.id === this.classId) ?? null },
    sync, reset, selectCourse, selectClass,
    hasSavedSelection: user => user?.roleCode === 'teacher' && !!idOf(restore(idOf(user.userId)).courseId),
    retry: () => load(lastLink),
  })

  // Store IDs only. Restoring a tab must still validate both IDs against the server lists.
  const key = (id = teacherId) => 'eduloop:teaching-context:teacher:' + id
  function restore(owner = teacherId) {
    try {
      return JSON.parse((storage ?? globalThis.sessionStorage).getItem(key(owner))) || {}
    } catch {
      return {}
    }
  }

  function save() {
    if (!teacherId) return
    try {
      const { courseId, classId } = ctx
      const session = storage ?? globalThis.sessionStorage
      if (courseId) session.setItem(key(), JSON.stringify({ courseId, classId }))
      else session.removeItem(key())
    } catch {
      // A tab with disabled storage can still use the in-memory selection.
    }
  }

  function reset() {
    generation++
    pending = null
    lastLink = {}
    coursesLoaded = false
    classesFor = null
    Object.assign(ctx, blank())
    save()
    teacherId = null
  }

  function sync(user, link = {}) {
    const owner = user?.roleCode === 'teacher' && idOf(user.userId)
    if (!owner || owner !== teacherId) reset()
    if (!owner) return
    teacherId = owner
    return load(link)
  }

  function selectCourse(value) {
    if (value == null || value === '') {
      generation++
      pending = null
      classesFor = null
      Object.assign(ctx, blank(), { courses: ctx.courses, ready: coursesLoaded })
      save()
      return
    }
    const courseId = idOf(value)
    if (ctx.courses.some(row => row.id === courseId)) return load({ courseId, courseOnly: lastLink.courseOnly })
  }

  function selectClass(value) {
    const classId = idOf(value)
    if (value != null && value !== '' && !ctx.classes.some(row => row.id === classId)) return
    ctx.classId = classId
    ctx.invalidLink = false
    save()
  }

  function load(link) {
    if (!teacherId) return
    const courseId = linkId(link.courseId)
    const courseOnly = Boolean(link.courseOnly)
    const classId = courseOnly ? null : linkId(link.classId)
    if (pending && lastLink.courseId === courseId && lastLink.classId === classId && lastLink.courseOnly === courseOnly) return pending
    lastLink = { courseId, classId, courseOnly }
    const run = ++generation
    const current = () => run === generation
    const work = resolve(lastLink, current).finally(() => {
      if (current()) pending = null
    })
    pending = work
    return work
  }

  async function resolve(link, current) {
    const owner = { userId: teacherId, roleCode: 'teacher' }
    const params = scopedTeacherParams(owner)
    const previous = coursesLoaded ? { courseId: ctx.courseId, classId: ctx.classId } : restore()
    const readClasses = async courseId => {
      const rows = await readTeachingPages(getTeachingClasses, { ...params, courseId }, current)
      return ownedOptions(rows, owner.userId, row => idOf(row.courseId) && (!courseId || idOf(row.courseId) === courseId))
        .map(row => ({ ...row, courseId: idOf(row.courseId) }))
    }
    ctx.error = ''
    ctx.invalidLink = false
    let failure = '课程加载失败'
    let retryLink = link
    try {
      if (!coursesLoaded) {
        ctx.loading = true
        const rows = await readTeachingPages(getCourses, { ...params, box: 'completed' }, current)
        if (!current()) return
        ctx.courses = ownedOptions(rows, owner.userId, row => !row.setupStage || row.setupStage === 'COMPLETED')
        coursesLoaded = true
      }

      failure = '教学班加载失败'
      const hasCourse = value => ctx.courses.some(row => row.id === idOf(value))
      let courseId = idOf(link.courseId)
      const classId = idOf(link.classId)
      // A class-only link may refer to another course. Resolve it from the teacher's
      // own list, then check membership again in the selected course's scoped list.
      if (link.courseId == null && classId && ctx.courses.length) {
        let row = ctx.classes.find(item => item.id === classId)
        if (!row) {
          ctx.loading = true
          ctx.ready = false
          const rows = await readClasses()
          if (!current()) return
          row = rows.find(item => item.id === classId)
        }
        courseId = row?.courseId
      }
      const explicit = link.courseId != null || link.classId != null
      if (!hasCourse(courseId)) {
        ctx.invalidLink = explicit
        courseId = hasCourse(previous.courseId) ? idOf(previous.courseId) : null
      }
      const useLinkedClass = !ctx.invalidLink && link.classId != null
      const wanted = link.courseOnly ? null : useLinkedClass ? classId :
        courseId === idOf(previous.courseId) ? idOf(previous.classId) : null
      if (ctx.courseId !== courseId) {
        ctx.classId = null
        ctx.classes = []
        classesFor = null
        ctx.courseId = courseId
        save()
      }
      if (courseId && classesFor !== courseId) {
        ctx.loading = true
        ctx.ready = false
        // Keep the intended ID private until the retry revalidates class membership.
        if (wanted && !ctx.invalidLink) retryLink = { courseId, classId: wanted }
        const rows = await readClasses(courseId)
        if (!current()) return
        ctx.classes = rows
        classesFor = courseId
      }
      ctx.classId = ctx.classes.some(row => row.id === wanted) ? wanted : null
      if (useLinkedClass && !ctx.classId) ctx.invalidLink = true
      ctx.ready = true
      save()
    } catch {
      if (!current()) return
      lastLink = retryLink
      ctx.error = failure
      ctx.ready = false
    } finally {
      if (current()) ctx.loading = false
    }
  }

  return ctx
}
