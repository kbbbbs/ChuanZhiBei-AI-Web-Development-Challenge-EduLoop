import assert from 'node:assert/strict'
import test from 'node:test'
import {
  learningLocation, learningTarget, readStudentClasses, requireClassExperience, selectPathNode,
} from '../src/views/student/studentLearningContext.js'

const location = (query, courseId = '41') => learningLocation({ params: { courseId }, query })
const secondClass = { courseId: 41, classId: 12, lessonId: 61 }

test('a missing class prompts a choice, while malformed or repeated IDs never become defaults', () => {
  assert.deepEqual(location({ lessonId: '61' }), { courseId: 41, classId: null, lessonId: 61 })
  assert.deepEqual(location({ classId: '12', lessonId: '61' }), secondClass)
  for (const bad of [null, '0', '', '-1', '1.1', ' 11', '1e1', '0x0b', ['11'], ['11', '12'], '2147483648']) {
    assert.equal(location({ classId: bad }), null)
    assert.equal(location({ classId: '11', lessonId: bad }), null)
    assert.equal(location({ classId: '11' }, bad), null)
  }
})

test('the map and lesson links round trip the same class and lesson, without copying unrelated query keys', () => {
  for (const name of ['LearningMap', 'CourseLearn']) {
    const link = learningTarget(name, { ...secondClass, tab: 'other' })
    assert.deepEqual(link, { name, params: { courseId: 41 }, query: { classId: 12, lessonId: 61 } })
    assert.deepEqual(learningLocation(link), secondClass)
  }
  assert.deepEqual(learningTarget('LearningMap', { courseId: 41, classId: 12 }).query, { classId: 12 })
})

test('a saved lesson has priority over the next unfinished one, but a missing or locked target is never substituted', () => {
  const path = [
    { id: 61, unlocked: true, progress: 100 },
    { id: 62, unlocked: true, progress: 20 },
    { id: 63, unlocked: false, progress: 0 },
  ]
  assert.equal(selectPathNode(path, 61), path[0])
  assert.equal(selectPathNode(path), path[1])
  assert.equal(selectPathNode(path, 63), undefined)
  assert.equal(selectPathNode(path, 88), undefined)
  assert.equal(selectPathNode([path[2]]), undefined)
})

test('the class selector reads every authorized page without merging two classes of a course', async () => {
  const pages = [
    [{ id: 11, courseId: 41 }, { id: 13, courseId: 42, status: 0 }],
    [{ id: 12, courseId: 41 }, { id: 14, courseId: 42, courseOpen: false }],
    [{ id: 15, courseId: 42 }, { id: 15, courseId: 42 }],
  ]
  const requests = []
  const result = await readStudentClasses(async (url, { params }) => {
    assert.equal(url, '/teaching-classes/my')
    requests.push(params.pageNum)
    return { code: '200', data: { total: 6, records: pages[params.pageNum - 1] } }
  })
  assert.deepEqual(requests, [1, 2, 3])
  assert.deepEqual(result.map(row => row.id), [11, 12, 15])
})

test('a superseded account cannot continue paging or reuse the first account’s classes', async () => {
  let current = true
  const rows = await readStudentClasses(async () => {
    current = false
    return { code: '200', data: { total: 2, records: [{ id: 11, courseId: 41 }] } }
  }, () => current)
  assert.deepEqual(rows, [])
})

test('denied, mismatched and stale class releases are rejected before reading lesson content', () => {
  const check = data => requireClassExperience({ code: '200', data }, secondClass)
  assert.throws(() => requireClassExperience({ code: '403' }, secondClass))
  assert.throws(() => check({ courseId: 42, classId: 12 }))
  assert.throws(() => check({ courseId: 41, classId: 11 }))
  assert.throws(() => check({ classId: 12, textbook: [{ lessons: [{ id: 61, r19: { classId: 11 } }] }] }))
  assert.equal(check({ classId: 12 }).classId, 12)
  // Older lessons have no release or class fields. The server checks classId on the request.
  assert.deepEqual(check({ path: [] }), { path: [] })
})
