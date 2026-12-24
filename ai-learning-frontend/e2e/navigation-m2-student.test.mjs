import test from 'node:test'
import assert from 'node:assert/strict'
import * as scope from '../src/views/student/studentLearningContext.js'

const storage = () => {
  const data = new Map()
  return {getItem: key => data.get(key), setItem: (key, value) => data.set(key, value), removeItem: key => data.delete(key)}
}
const location = { courseId: 5, classId: 7, lessonId: 41 }
const classes = [{ id: 8, courseId: 5 }, { id: 7, courseId: 5 }]
const experience = { courseId: 5, classId: 7, courseReleaseId:'v1', path: [{id:41, title:'梯度', unlocked:true}] }
const ok = data => ({code:'200', data})

test('only store locator IDs of a successfully opened node under its own student', async () => {
  const cache=storage()
  scope.rememberLesson(1, location, experience, cache)
  assert.deepEqual(scope.readRecent(1,cache),{...location,courseReleaseId:'v1'})
  assert.equal(scope.readRecent(2,cache),null)
  scope.rememberLesson(1,{...location, lessonId:99},experience,cache)
  assert.deepEqual(scope.readRecent(1,cache),{...location,courseReleaseId:'v1'})
  scope.rememberLesson(1,{...location, classId:8},experience,cache)
  assert.deepEqual(scope.readRecent(1,cache),{...location,courseReleaseId:'v1'})
  const inaccessible={getItem(){throw Error()},setItem(){throw Error()}}
  scope.rememberLesson(1,location,experience,inaccessible)
  assert.equal(scope.readRecent(1,inaccessible),null)
})

test('resume checks membership first, then verifies server echoes, release and unlock under that same class', async () => {
  const saved={...location,courseReleaseId:'v1'}
  const get=async (path,{params})=>{
    assert.equal(path,'/courses/5/experience')
    assert.deepEqual(params,{classId:7})
    return ok(experience)
  }
  const ready=await scope.checkRecent(get,classes,saved)
  assert.equal(ready.status,'ready')
  assert.equal(ready.title,'梯度')
  assert.equal(ready.classId,7)
  let attempts=0
  assert.equal((await scope.checkRecent(()=>{attempts++},[classes[0]],saved)).status,'unavailable')
  assert.equal(attempts,0)
  for(const invalid of [{courseId:1},{classId:8},{path:[]},{path:[{id:41,unlocked:false}]}]){
    assert.notEqual((await scope.checkRecent(()=>ok({...experience,...invalid}),classes,saved)).status,'ready')
  }
  assert.equal((await scope.checkRecent(()=>ok({...experience,courseReleaseId:'v2'}),classes,saved)).status,'updated')
  assert.equal((await scope.checkRecent(()=>{throw Error()},classes,saved)).status,'failed')
})

test('reject a mixed course release even if two classes share the same lesson ID', () => {
  const packet = {courseId:5,classId:7,lessonId:41,courseReleaseId:'old'}
  assert.throws(()=>scope.requireClassExperience(ok({...experience,textbook:[{lessons:[{id:41,r19:packet}]}]}),location))
})
