import test from 'node:test'
import assert from 'node:assert/strict'
import { createTeachingContext } from '../src/composables/teachingContext.js'

const teacher = { userId: '7', roleCode: 'teacher' }
const course = id => ({ id, title: '课程' + id, teacherId: 7, setupStage: 'COMPLETED' })
const group = (id, courseId) => ({ id, className: '教学班' + id, courseId, teacherId: 7 })
const page = (records, total = records.length) => ({ code: '200', data: { records, total } })

function fixture(overrides = {}) {
  const calls = []
  const saved = new Map()
  const storage = {
    getItem: key => saved.get(key),
    setItem: (key, value) => saved.set(key, value),
    removeItem: key => saved.delete(key),
  }
  const groups = [group(11, 1), group(22, 2)]
  const create = () => createTeachingContext({
    storage,
    getCourses: async params => {
      calls.push(['courses', params])
      return page([course(1), course(2)])
    },
    getTeachingClasses: async params => {
      calls.push(['classes', params])
      return page(groups.filter(row => !params.courseId || row.courseId === params.courseId))
    },
    ...overrides,
  })
  return { ctx: create(), create, calls, saved }
}

test('loads every scoped page, verifies owner, completed setup and class membership', async () => {
  const calls = []
  const { ctx } = fixture({
    getCourses: async params => {
      calls.push(params)
      return params.pageNum === 1
        ? page([{ ...course(10), teacherId: 9 }, { ...course(20), setupStage: 'BASIC' }], 3)
        : page([course('1')], 3)
    },
    getTeachingClasses: async params => {
      calls.push(params)
      return params.pageNum === 1
        ? page([group(21, 2), { ...group(12, 1), teacherId: 9 }], 3)
        : page([group('11', '1')], 3)
    },
  })
  await ctx.sync(teacher, { courseId: '1', classId: '11' })
  assert.deepEqual(calls.map(p => [Number(p.teacherId), p.box, p.courseId, p.pageNum]), [
    [7, 'completed', undefined, 1], [7, 'completed', undefined, 2],
    [7, undefined, 1, 1], [7, undefined, 1, 2],
  ])
  assert.deepEqual(ctx.courses.map(row => row.id), [1])
  assert.deepEqual(ctx.classes.map(row => row.id), [11])
  assert.equal(ctx.course.title, '课程1')
  assert.equal(ctx.teachingClass.className, '教学班11')
  assert.equal(ctx.ready, true)
})

test('does not preselect a course or request classes before selection, keeps same-course state', async () => {
  const { ctx, calls } = fixture()
  await ctx.sync(teacher)
  assert.equal(ctx.courseId, null)
  assert.equal(calls.length, 1)
  await ctx.selectCourse(1)
  assert.equal(ctx.classId, null)
  ctx.selectClass(11)
  await ctx.sync(teacher)
  await ctx.sync(teacher, { courseId: '1' })
  assert.equal(ctx.classId, 11)
  assert.equal(calls.length, 2)
  ctx.selectClass(null)
  assert.equal(ctx.classId, null)
  await ctx.selectCourse(null)
  assert.equal(ctx.courseId, null)
  assert.deepEqual(ctx.classes, [])
})

test('authorized links override stored selections, unrelated classes and draft IDs cannot be selected', async () => {
  const { ctx, create } = fixture()
  await ctx.sync(teacher, { courseId: 1, classId: 11 })
  const refreshed = create()
  await refreshed.sync(teacher, { courseId: '2', classId: '22' })
  assert.equal(refreshed.classId, 22)
  for (const courseId of ['99', '2e0', ['1'], -2]) {
    await refreshed.sync(teacher, { courseId })
    assert.equal(refreshed.invalidLink, true)
    assert.deepEqual([refreshed.courseId, refreshed.classId], [2, 22])
  }
  await refreshed.sync(teacher, { courseId: '1', classId: '22' })
  assert.equal(refreshed.invalidLink, true)
  assert.deepEqual([refreshed.courseId, refreshed.classId], [1, null])
  refreshed.selectClass(22)
  assert.equal(refreshed.classId, null)
  await refreshed.sync(teacher, { classId: '22' })
  assert.deepEqual([refreshed.courseId, refreshed.classId], [2, 22])
  assert.equal(refreshed.invalidLink, false)
})

test('restores only verified session IDs, isolates accounts and roles, explicitly clears on logout', async () => {
  const { ctx, create, saved } = fixture()
  await ctx.sync(teacher, { courseId: 1, classId: 11 })
  assert.deepEqual(JSON.parse([...saved.values()][0]), { courseId: 1, classId: 11 })
  const restored = create()
  await restored.sync(teacher)
  assert.deepEqual([restored.courseId, restored.classId], [1, 11])
  await restored.sync({ ...teacher, userId: '8' })
  assert.equal(restored.courseId, null)
  assert.deepEqual(restored.courses, [])
  await restored.sync({ ...teacher, roleCode: 'admin' })
  assert.deepEqual(restored.courses, [])
  ctx.reset()
  await ctx.sync(teacher)
  assert.equal(ctx.courseId, null)
  assert.equal(saved.size, 0)
})

test('switching courses clears the previous group immediately and discards late responses', async () => {
  const pending = Promise.withResolvers()
  const { ctx } = fixture({
    getTeachingClasses: async ({ courseId }) => courseId === 2 ? pending.promise : page([group(11, 1)]),
  })
  await ctx.sync(teacher, { courseId: 1, classId: 11 })
  const loading = ctx.selectCourse(2)
  assert.deepEqual([ctx.courseId, ctx.classId, ctx.classes.length], [2, null, 0])
  assert.equal(ctx.loading, true)
  await ctx.selectCourse(1)
  ctx.selectClass(11)
  pending.resolve(page([group(22, 2)]))
  await loading
  assert.deepEqual([ctx.courseId, ctx.classId, ctx.classes[0].id], [1, 11, 11])
  assert.equal(ctx.loading, false)
})

test('logout during pagination discards the response without issuing further reads', async () => {
  const pending = Promise.withResolvers()
  let reads = 0
  const { ctx, saved } = fixture({ getCourses: () => { reads++; return pending.promise } })
  const loading = ctx.sync(teacher, { courseId: 1 })
  ctx.reset()
  pending.resolve(page([course(1)], 2))
  await loading
  assert.equal(reads, 1)
  assert.deepEqual(ctx.courses, [])
  assert.equal(saved.size, 0)
  assert.equal(ctx.loading, false)
})

test('empty lists are distinct from failed reads and class retry preserves the valid course', async () => {
  let attempt = 0
  const { ctx } = fixture({
    getTeachingClasses: async () => ++attempt === 1 ? { code: '500' } : page([group(11, 1)]),
  })
  await ctx.sync(teacher, { courseId: 1, classId: 11 })
  assert.ok(ctx.error)
  assert.deepEqual([ctx.courseId, ctx.classId], [1, null])
  await ctx.retry()
  assert.ok(!ctx.error)
  assert.equal(ctx.classId, 11)
  const empty = fixture({ getCourses: async () => page([]) }).ctx
  await empty.sync(teacher)
  assert.ok(!empty.error)
  assert.equal(empty.ready, true)
  assert.deepEqual(empty.courses, [])
})

test('picker selection followed by an equivalent URL shares a pending class request', async () => {
  const pending = Promise.withResolvers()
  let reads = 0
  const { ctx } = fixture({ getTeachingClasses: () => { reads++; return pending.promise } })
  await ctx.sync(teacher)
  const choice = ctx.selectCourse(1)
  const route = ctx.sync(teacher, { courseId: '1', classId: null })
  pending.resolve(page([group(11, 1)]))
  await Promise.all([choice, route])
  assert.equal(reads, 1)
  assert.equal(ctx.classes[0].id, 11)
})

test('retry after a refresh retains the saved class only if it is still authorized', async () => {
  let attempt = 0
  const { ctx, create } = fixture({
    getTeachingClasses: async () => {
      if (++attempt === 2) throw new Error('offline')
      return page(attempt <= 3 ? [group(11, 1)] : [])
    },
  })
  await ctx.sync(teacher, { courseId: 1, classId: 11 })
  const restored = create()
  await restored.sync(teacher)
  assert.equal(restored.classId, null)
  assert.ok(restored.error)
  await restored.retry()
  assert.equal(restored.classId, 11)
  const revoked = create()
  await revoked.sync(teacher)
  assert.equal(revoked.classId, null)
  assert.equal(revoked.courseId, 1)
})

test('while resolving a class-only link the old selection is unavailable to navigation', async () => {
  const pending = Promise.withResolvers()
  const { ctx } = fixture({
    getTeachingClasses: async params => params.courseId ? page([group(11, 1)]) : pending.promise,
  })
  await ctx.sync(teacher, { courseId: 1, classId: 11 })
  const loading = ctx.sync(teacher, { classId: 22 })
  assert.equal(ctx.ready, false)
  await ctx.sync({ userId: '7', roleCode: 'student' })
  pending.reject(new Error('stale'))
  await loading
  assert.equal(ctx.classId, null)
  assert.equal(ctx.courseId, null)
  assert.ok(!ctx.error)
})

test('malformed responses can be retried and blocked session storage still allows selection', async () => {
  let attempt = 0
  const { ctx } = fixture({
    storage: { getItem() { throw new Error('blocked') } },
    getCourses: async () => ++attempt === 1 ? { code: '200', data: {} } : page([course(1)]),
  })
  await ctx.sync(teacher)
  assert.ok(ctx.error)
  await ctx.retry()
  await ctx.selectCourse(1)
  assert.equal(ctx.courseId, 1)
  assert.ok(!ctx.error)
})

test('overlapping pages yield one option per permitted ID, even with mixed numeric types', async () => {
  const { ctx } = fixture({
    getCourses: async ({ pageNum }) => page(pageNum === 1 ? [course(1)] : [course('1'), course(2)], 3),
    getTeachingClasses: async () => page([group(11, 1), group('11', '1'), group(12, 1)]),
  })
  await ctx.sync(teacher, { courseId: 1 })
  assert.deepEqual(ctx.courses.map(row => row.id), [1, 2])
  assert.deepEqual(ctx.classes.map(row => row.id), [11, 12])
})
