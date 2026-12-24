import test from 'node:test'
import assert from 'node:assert/strict'
import { studentAssessments } from '../src/views/student/studentAssessments.js'

const startTime = '2026-12-22T08:00:00'
const endTime = '2026-12-27T08:00:00'
const row = { id: 3, classId: 7, status: 'PUBLISHED', startTime, endTime }
const draft = { homeworkId: 3, studentId: 5, startedAt: startTime, status: 'IN_PROGRESS' }

test('U06 仅截止时间的作业，续答不套零分钟时长', () => {
  for (const durationMinutes of [null, 0, undefined]) {
    const {pending} = studentAssessments('HOMEWORK', 5, [7], [{ ...row, durationMinutes }], [draft])
    assert.equal(pending[0]?.deadline, Date.parse(endTime))
  }
})
