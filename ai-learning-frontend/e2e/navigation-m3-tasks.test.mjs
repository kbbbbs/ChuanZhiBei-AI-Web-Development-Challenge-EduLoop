import { test } from 'node:test'
import assert from 'node:assert/strict'
import { studentAssessments, canStartAssessment, assessmentTarget } from '../src/views/student/studentAssessments.js'

const start = '2026-12-21T08:00:00'
const now = Date.parse(start)
const end = '2026-12-21T09:00:00'
const session = {id:3, name:'调参实验', classId:7, status:'PUBLISHED', startTime:start, endTime:end, durationMinutes:30}
function list(sessions=[session], submissions=[], kind='EXAM') {
  return studentAssessments(kind, 5, [7], sessions, submissions)
}

test('only published sessions in the actual class, with inclusive opening and exclusive deadline',()=>{
  const rows=list([session, {...session,id:4,classId:8}, {...session,id:5,status:0}, {...session,id:6,status:'CLOSED'}]).pending
  assert.equal(rows.length,1)
  assert.equal(canStartAssessment(rows[0],now-1),false)
  assert.equal(canStartAssessment(rows[0],now),true)
  assert.equal(canStartAssessment(rows[0],Date.parse(end)),false)
  assert.deepEqual(list([{...session,startTime:'invalid'}]).pending,[])
})

test('after submission only the owner sees history and there is no new attempt, including pending manual grading',()=>{
  for (const status of [1,2,3,'GRADED','SUBMITTED','PENDING_MANUAL_REVIEW']) {
    const result=list([session],[{id:40,studentId:5,examId:3,status},{id:42,studentId:8,examId:3,status}])
    assert.deepEqual(result.completed.map(x=>x.id),[40])
    assert.equal(result.pending.length,0)
  }
  assert.equal(list([session],[{id:40,examId:3,status:'UNKNOWN'}]).pending.length,0)
  assert.equal(list([session],[{id:40,examId:3,status:0,cheated:true}]).pending.length,0)
})

test('in-progress work keeps its original start time and the earlier of the two deadlines',()=>{
  for(const kind of ['EXAM','HOMEWORK']) {
    const {pending:[row]}=list([session],[{id:11,examId:3,status:'IN_PROGRESS',startedAt:start}],kind)
    assert.equal(row.inProgress,true)
    assert.equal(canStartAssessment(row,now+1799999),true)
    assert.equal(canStartAssessment(row,now+1800000),false)
    assert.deepEqual(assessmentTarget(row),{path:kind==='EXAM'?'/my-exams':'/my-homeworks',query:{sessionId:3,classId:7}})
  }
})
