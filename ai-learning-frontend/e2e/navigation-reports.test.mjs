import test from 'node:test'
import assert from 'node:assert/strict'
import * as scope from '../src/utils/assistantPageAction.js'
import * as reports from '../src/utils/learningReports.js'

test('read command is bound to the selected teacher course only', () => {
  const teacher = {isTeacher:true,isLoggedIn:true}
  const selected = {courseId:45, courseTitle:'人工智能基础'}
  for (const text of ['打开这门课的学情分析', '请查看《人工智能基础》的历史学情报告。']) {
    assert.deepEqual(scope.analysisDestination(text, teacher, selected), {path:'/grade-analysis',query:{courseId:45}})
  }
  for (const text of ['帮我生成这门课的学情报告','打开《数据科学》的学情分析','不要打开这门课的学情分析']) {
    assert.equal(scope.analysisDestination(text, teacher, selected), null)
  }
  assert.equal(scope.analysisDestination('打开这门课的学情分析', {isStudent:true,isLoggedIn:true}, selected),null)
  assert.equal(scope.analysisDestination('打开这门课的学情分析', teacher, {}),null)
})
test('latest completed report only, never a failed or pending report when a success exists', () => {
  const entries=[{id:'busy',status:'QUEUED'},{id:'bad',status:'FAILED'},{id:'ok',status:'SUCCESS'},{id:'old',status:'SUCCESS'}]
  assert.equal(reports.preferredReport(entries).id,'ok')
  assert.equal(reports.preferredReport([]),null)
})
test('a linked report needs its own identity, its course and permission to match', () => {
  const report={id:'a',courseId:5,snapshot:{courseId:5}}
  const owned=[{id:5},{id:6}]
  assert.equal(reports.accessibleReport(report,'a',5,owned),true)
  assert.equal(reports.accessibleReport(report,'a',null,owned),true)
  assert.equal(reports.accessibleReport(report,'a',6,owned),false)
  assert.equal(reports.accessibleReport(report,'a',5,[]),false)
  assert.equal(reports.accessibleReport(report,'b',5,owned),false)
  assert.equal(reports.accessibleReport({...report,snapshot:{courseId:6}},'a',5,owned),false)
})
test('review choices separate homework and exams and exclude unsubmitted students', () => {
  const students=[{studentId:5,status:'GRADED'},{studentId:8,status:'IN_PROGRESS'}]
  const rows=reports.reviewableAssessments(['HOMEWORK','EXAM','LEGACY_HOMEWORK'].map(type=>({id:7,type,students})))
  assert.deepEqual(rows.map(row=>row.key),['HOMEWORK_7','EXAM_7'])
  assert.deepEqual(rows[0].students.map(s=>s.studentId),[5])
})
