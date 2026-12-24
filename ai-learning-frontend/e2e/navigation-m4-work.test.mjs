import test from 'node:test'
import assert from 'node:assert/strict'
import { targetFor, courseRows, canPoll, totals, navigationLabel } from '../src/views/dashboard/teacherWork.js'

const scope={courseId:17,classId:60}
const row=(kind,id,target={})=>({kind,key:kind+':'+id,objectId:String(id),target,courseId:17,classId:null})
test('materials, preparation, questions and non-course projects use vetted target parameters',()=>{
  assert.deepEqual(targetFor(row('DOCUMENT','outline',{documentId:'outline',documentVersion:3,sourcePage:12,url:'https://invalid.test'})),{
    path:'/courses/17',query:{tab:'materials',documentId:'outline',documentVersion:'3',sourcePage:'12'}
  })
  assert.deepEqual(targetFor(row('PREPARATION',23,{projectId:23,prepStep:2,lessonKey:'4.2',sectionId:'p:1',activityId:'lab'})).query,
    {tab:'preparation',projectId:'23',prepStep:'2',lessonKey:'4.2',sectionId:'p:1',activityId:'lab'})
  assert.deepEqual(targetFor({...row('PREPARATION',34,{projectId:34,unbound:true}),courseId:null}),{path:'/resource-gen',query:{projectId:'34'}})
  assert.deepEqual(targetFor(row('QUESTION_TASK','q-51',{taskId:'q-51'})),{path:'/courses/17',query:{tab:'materials',taskId:'q-51'}})
  assert.equal(targetFor(row('QUESTION_TASK','../q',{taskId:'../q'})),null)
  assert.equal(targetFor(row('DOCUMENT','x',{documentId:'y'})),null)
  assert.equal(targetFor(row('EXTERNAL',50,{url:'https://invalid.test'})),null)
})
test('drafts, grading and schedules stay separate even with identical IDs',()=>{
  for(const type of ['HOMEWORK','EXAM']){
    const name=type.toLowerCase()
    assert.equal(targetFor(row(type+'_DRAFT',22,{draftId:22,step:3})).path,'/assessment-create/'+name+'/22')
    assert.equal(targetFor(row(type+'_GRADING',22,{sessionId:22})).path,type==='EXAM'?'/exams/22/grading':'/homework/22/submissions')
    assert.deepEqual(targetFor({...row(type+'_SESSION',22,{sessionId:22}),classId:60}),{
      path:'/'+name+'s',query:{sessionId:'22',courseId:'17',classId:'60'}})
  }
  assert.match(navigationLabel(row('HOMEWORK_DRAFT',22,{draftId:22,step:2})),/继续创建/)
})
test('filter out stale scope, keep course-wide tasks and replace repeated keys',()=>{
  const exam=row('EXAM_DRAFT',22,{draftId:22})
  const other={...row('EXAM_DRAFT',23),courseId:4}
  const group={...row('HOMEWORK_GRADING',1),classId:60}
  const foreign={...row('HOMEWORK_GRADING',2),classId:90}
  const latest={...exam,title:'第三步'}
  assert.deepEqual(courseRows([exam,other,group,foreign,latest],scope),[latest,group])
})
test('counts are never inferred from one page and hidden pages do not poll',()=>{
  const info={counts:{TODO:null,PROCESSING:4,UPCOMING:0},partialSources:['DOCUMENT']}
  assert.equal(totals(info,'TODO'),null)
  assert.equal(totals(info,'UPCOMING'),0)
  assert.ok(canPoll(info,false))
  assert.ok(!canPoll(info,true))
  assert.ok(!canPoll({counts:{PROCESSING:0}},false))
  assert.ok(canPoll({counts:{PROCESSING:null},items:[{bucket:'PROCESSING'}]},false))
})
