import test from 'node:test'
import assert from 'node:assert/strict'
import { makeDraft, newInline, checkStep, pack, finishAt, queueSaves, localKey } from '../src/components/assessment/wizard.js'
import { resolveActivePath } from '../src/layout/navigation.js'

test('a half-written question, order and weight are saved even before validation', () => {
  const p = makeDraft()
  p.questions = [{questionId:2,score:5}, newInline('SHORT_ANSWER')]
  p.questions[1].inlineQuestion.content='半道题'
  const data = pack(p)
  p.questions.reverse()
  assert.equal(data.questions[1].inlineQuestion.content,'半道题')
  assert.equal(data.questions[1].sortOrder,2)
  assert.match(checkStep(2,data,'HOMEWORK'),/答案/)
  data.questions[1].inlineQuestion.answers[0].answerContent = '参考'
  assert.equal(checkStep(2,data,'HOMEWORK'),'')
  data.questions[0].score=0.001
  assert.ok(checkStep(2,data,'HOMEWORK'))
})
test('one active save drains through newest snapshot, acknowledging only its own content',async()=>{
  let value=1, saved=0, received=[], release
  const pending=new Promise(resolve=>{release=resolve})
  const flush=queueSaves(()=>value!==saved,async()=>{
    const sent=value
    received.push(sent)
    await pending
    saved=sent
  })
  const one=flush()
  await Promise.resolve()
  value=2
  const two=flush()
  value=3
  assert.equal(saved,0)
  release()
  await Promise.all([one,two])
  assert.deepEqual(received,[1,3])
  assert.equal(saved,3)
})
test('a failed request leaves pending data retryable',async()=>{
  let pending=true,n=0
  const flush=queueSaves(()=>pending,async()=>{ if(!n++)throw Error('offline');pending=false })
  await assert.rejects(flush())
  assert.ok(pending)
  await flush()
  assert.equal(n,2)
})
test('schedule differentiates duration from deadlines and blocks past sessions',()=>{
  const p={...makeDraft(),classId:2,startTime:'2030-02-01T23:45:00',endTime:'2030-02-02T09:00:00',durationMinutes:60}
  assert.equal(finishAt(p,'EXAM'),'2030-02-02T00:45:00')
  assert.equal(finishAt(p,'HOMEWORK'),p.endTime)
  p.endTime='2020-02-02T09:00:00'
  assert.ok(checkStep(3,p,'HOMEWORK'))
  assert.equal(checkStep(3,p,'EXAM',0),'')
  p.durationMinutes=0
  assert.ok(checkStep(3,p,'EXAM'))
})
test('draft scope distinguishes teachers, types and existing drafts, routing highlights the parent list',()=>{
  const keys=[[2,'EXAM',1],[3,'EXAM',1],[2,'HOMEWORK',1],[2,'EXAM',2],[2,'EXAM',null]]
  assert.equal(new Set(keys.map(k=>localKey(...k))).size,5)
  for(const kind of ['exam','homework']) assert.equal(resolveActivePath({name:'AssessmentCreate',params:{kind}},'teacher'),'/teaching-classes')
})
