import test from 'node:test'
import assert from 'node:assert/strict'
import { classOutcome, metricRows, lessonGroups } from '../src/components/learning/r19/classReport.js'
import { readingIndex, matchingLesson } from '../src/views/teacher/classReadingPosition.js'

const prediction = {
  lessonReleaseId:'r1', title:'先预测', lessonTitle:'学习率', participants:1, completed:1, answered:1, attempts:2,
  participationRate:1/8, completionRate:1/8, firstCorrectRate:0, latestCorrectRate:1,
  firstMistakes:[{label:'能', count:1, corrected:1}],
}
const experiment = {lessonReleaseId:'r1', participants:2, completed:1, attempts:null}

test('一次预测与一次实验同时出现时，展示真实的名册和作答分母', () => {
  const report = {rosterSize:8, activities:[prediction,experiment]}
  assert.equal(classOutcome(report).headline, '8 人中 1 人作答，重答后改对了')
  assert.equal(classOutcome(report).unanswered,7)
  assert.deepEqual(metricRows(prediction,8).map(r => r.fraction), ['1/8','1/8','0/1','1/1'])
  assert.deepEqual(metricRows(experiment,8).map(r => r.fraction), ['2/8','1/8','—','—'])
})

test('无作答、无名册或缺少正确率时不显示虚假的人数或正确率', () => {
  const empty = {...prediction, participants:0, completed:0, answered:0, attempts:0, firstCorrectRate:null, latestCorrectRate:null, firstMistakes:[]}
  assert.deepEqual(metricRows(empty,0).map(r=>r.fraction),['—','—','—','—'])
  assert.equal(metricRows({...prediction, latestCorrectRate:null},8)[3].fraction,'—')
  assert.doesNotMatch(classOutcome({rosterSize:8, activities:[empty]}).headline,/改对|答错/)
  assert.equal(classOutcome({rosterSize:8, activities:[experiment]}).unanswered,null)
})

test('多道预测不叠加人数，同名课时按课时版本分别展示', () => {
  const report = {rosterSize:8, activities:[prediction,experiment,{...prediction,lessonReleaseId:'r2'}]}
  assert.equal(classOutcome(report).unanswered,null)
  assert.doesNotMatch(classOutcome(report).headline,/2 人作答|改对/)
  assert.deepEqual(lessonGroups(report.activities).map(l=>l.activities.length),[2,1])
})

test('完整草稿发布后按原课时位置恢复，预览临时编号变化时仍然可定位', () => {
  const lessons = [{id:10,title:'第一节'},{id:11,title:'实验'},{id:12,title:'实验'}]
  assert.equal(readingIndex(lessons,{id:11}),1)
  assert.equal(readingIndex(lessons,{id:-3,position:2,title:'实验'}),2)
  assert.equal(readingIndex(lessons,{id:100}),0)
  assert.equal(readingIndex(lessons),0)
})

test('跨版本仅恢复唯一同章同名课时，不按复用的临时编号匹配', () => {
  const checkpoint={id:-1,chapter:'机器学习',title:'实验'}
  const chapter={title:'机器学习',lessons:[{id:-2,title:'实验'}]}
  const other={title:'人工智能简介',lessons:[{id:-1,title:'实验'}]}
  assert.deepEqual(matchingLesson([other,chapter],checkpoint),{id:-2})
  assert.equal(matchingLesson([other],checkpoint),null)
  assert.equal(matchingLesson([chapter,chapter],checkpoint),null)
})
