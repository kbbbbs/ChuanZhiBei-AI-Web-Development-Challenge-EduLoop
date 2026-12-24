import { readFileSync } from 'node:fs'
import { installRouteFixtures } from './full-route-fixtures.js'

const contract = name => JSON.parse(readFileSync(new URL(
  '../../../ai-learning-backend/src/main/resources/learning-content/r19/'+name+'.json', import.meta.url
), 'utf8'))

function packet(release, fourOptions) {
  const lesson = contract('examples/parameter-experiment')
  const prediction = contract('examples/prediction-feedback').blocks[1]
  Object.assign(prediction.config, {
    prompt: '跨过零点代表什么？',
    options: [{ id: 'diverge', label: '一定发散' }, { id: 'observe', label: '还要看损失' }],
  })
  delete prediction.config.grading
  if (fourOptions) {
    prediction.title = '梯度下降与收敛'
    prediction.objective = '对照参数的符号和损失的变化，判断一次更新能说明什么。'
    prediction.config.prompt = '用梯度下降最小化 f(x) = x²。参数跨过零点代表什么？'
    prediction.config.options.push(
      { id:'zero', label:'损失已经降到零' },
      { id:'error', label:'更新公式的方向一定错了' },
    )
  }
  lesson.blocks[1].config.controls[1].max = 1.5
  lesson.blocks.splice(1, 0, prediction)
  lesson.blocks[0].origins = [{ type: 'reference', refId: 'source-1', label: '课程大纲第 2 页' }]
  return {
    courseId: 5, classId: 7, lessonId: 42, courseReleaseId: release, lessonReleaseId: 'lab-' + release,
    limits: contract('limits'),
    content: { lesson, initialOutputs: { activity: [
      { label: '参数轨迹 x', view: 'series', values: [-4, 2, -1] },
      { label: '损失 x²', view: 'series', values: [16, 4, 1] },
      { label: '第二次更新后的损失', view: 'value', values: [1] },
    ] } },
  }
}

export async function setup(page, student = 'A01') {
  const unexpected = await installRouteFixtures(page, null, 'light', {dashboard:true})
  const state = { release:'v1', questions:[], events:[], history:[], unexpected, student, expired:false, notes:[], revoked:false }
  const source = { chunkId:'chunk-1', documentId:'doc-1', documentVersion:1, title:'人工智能基础课程大纲', page:2 }
  let session, sent
  await page.addInitScript(student=>{
    localStorage.setItem('token', 'test-r19')
    localStorage.setItem('roleCode', 'student')
    localStorage.setItem('userId', { A01:'2', A02:'3', B01:'4' }[student])
    localStorage.setItem('username',student)
  },student)
  await page.route('**/backend/**', route=>{
    const req = route.request()
    const url = new URL(req.url())
    const path = url.pathname.replace(/^\/backend/,'')
    const classId = Number(url.searchParams.get('classId'))
    const ok = data => route.fulfill({json:{code:'200',data}})
    const forbidden = () => route.fulfill({status:403,json:{code:'403',msg:'课程资料已撤回授权'}})
    const classes = state.student==='B01' ? [8] : [7,8]
    if(path==='/teaching-classes/my')return ok(classes.map(id=>({id,courseId:5,className:id===7?'一班':'二班',courseOpen:true})))
    if(path==='/courses/5')return ok({id:5,title:'人工智能基础'})
    if(path==='/courses/5/experience'){
      if(!classes.includes(classId))return forbidden()
      const r19 = packet(state.release,state.fourOptions)
      if(state.experimentIntro) {
        r19.content.lesson.blocks[2].title = '两步实验'
        r19.content.lesson.blocks.splice(2,0,{
          id:'lab-intro',type:'markdown',title:'两步实验',content:'## 两步实验\n\n在同一起点下，比较不同的学习率。'
        })
      }
      if(state.withoutLab) delete r19.content.initialOutputs.activity
      const lessons = [
        {id:41,title:'4.1 梯度的定义',content:'沿负梯度方向更新。',unlocked:true,progress:100},
        {id:42,title:'4.2 学习率实验',unlocked:true,...(classId===7?{r19}:{content:'二班原实验导读'})},
        {id:43,title:'4.3 优化方法',unlocked:false},
      ]
      return ok({courseId:5,classId,courseReleaseId:state.release,overview:{title:'人工智能基础'},
        path:lessons,textbook:[{id:4,title:'第四章',lessons}]})
    }
    if(path==='/learning-progress')return ok([{lessonId:41,classId,progress:100}])
    if(path.endsWith('/note')){
      if(req.method()==='PUT')state.notes.push(req.postDataJSON())
      return ok({title:student+'的笔记',contentMd:''})
    }
    if(path==='/api/assistant/sessions'){
      if(req.method()==='POST'){session={...req.postDataJSON(),id:18};return ok(session)}
      return ok(session?[session]:[])
    }
    if(path.endsWith('/18/messages')){
      if(req.method()!=='POST')return ok([])
      sent=req.postDataJSON()
      state.session=session
      state.questions.push(sent)
      return ok({status:'RUNNING',requestId:sent.requestId})
    }
    if(path.endsWith('/18/stream'))return route.fulfill({contentType:'text/event-stream',body:'event: complete\ndata: {"status":"COMPLETED"}\n\n'})
    if(path.includes('/18/requests/'))return ok({status:'COMPLETED',message:{id:21,role:'assistant',status:'COMPLETED',
      content:'要求比较两组学习率。',sections:[{type:'COURSE_MATERIAL',content:'要求比较两组学习率。'}],citations:[source]}})
    if(path.endsWith('/chunks/chunk-1'))return ok({...source,content:'比较两组学习率。'})
    if(path.endsWith('/versions/1/pages/2/preview'))return route.fulfill({contentType:'image/png',body:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aSucAAAAASUVORK5CYII=','base64')})
    if(path.endsWith('/sources/source-1'))return state.revoked?forbidden():ok({title:'教学大纲',content:'比较两组学习率。'})
    if(path.endsWith('/r19/lessons/42'))return classId===7&&!state.revoked?ok(packet(state.release,state.fourOptions)):forbidden()
    if(path.endsWith('/r19/events')){
      const event=req.postDataJSON()
      state.events.push(event)
      if(state.expired)return route.fulfill({status:409,json:{code:'409',msg:'课件已更新，请加载当前版本后继续',data:{errorCode:'RELEASE_EXPIRED'}}})
      if(event.type!=='submit')return ok({completed:false})
      const correct=event.answer.optionId==='observe'
      const feedback=correct?'比较损失判断收敛':'请再观察损失'
      state.history.unshift({sequence:state.history.length+1,activityVersion:1,className:'一班',title:'学习率预测',acceptedAt:'2026-12-01T08:00:00Z',correct,feedback})
      return ok({completed:true,outcome:{correct,feedback}})
    }
    if(path.endsWith('/r19/my-attempts')){
      const release=url.searchParams.get('lessonReleaseId')
      const attempts=release?state.history.filter(item=>item.lessonReleaseId===release || !item.lessonReleaseId):state.history
      return classId===7?ok({attempts}):forbidden()
    }
    return route.fallback()
  })
  return state
}
