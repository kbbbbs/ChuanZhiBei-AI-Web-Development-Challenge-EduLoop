import { test,expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

async function setup(page,theme='light') {
  const unexpected=await installTeacherFixtures(page,'teacher',theme,true)
  const state={unexpected,requests:[],sent:[],pages:[]}
  await page.route('**/backend/**',route=>{
    const r=route.request(), url=new URL(r.url())
    const path=url.pathname.replace('/backend/api/','')
    const ok=(data,code='200',msg='')=>route.fulfill({json:{data,code,msg}})
    if(path==='assessment-tasks/grading') return ok([])
    if(path==='teacher/work-items'){
      const d=state.draft
      const items=d?.status==='EDITING'?[{
        key:'HOMEWORK_DRAFT:81',kind:'HOMEWORK_DRAFT',objectId:'81',title:d.payload.name,
        courseId:d.payload.courseId,classId:d.payload.classId,target:{draftId:d.id,step:d.step},
      }]:[]
      return ok({items,counts:{TODO:items.length,PROCESSING:0,UPCOMING:0},partialSources:[]})
    }
    if(path==='questions' && url.searchParams.has('size')){
      const p=Number(url.searchParams.get('page'))
      state.pages.push(p)
      return ok({totalElements:22,content:[{id:91+p,content:'比较损失 '+(p+1),type:'SINGLE_CHOICE',courseId:5}]})
    }
    if(path==='papers'||path==='homework-papers')return ok([
      {id:9,status:'ARCHIVED',courseId:5,name:'归档卷'},
      {id:20,status:'PUBLISHED',courseId:5,name:'待核对卷',snapshotStatus:'REVIEW_REQUIRED'},
      {id:11,status:'PUBLISHED',snapshotStatus:'FROZEN',courseId:5,name:'随堂练习',totalScore:10,durationMinutes:45},
      {id:15,status:'PUBLISHED',courseId:8,name:'其他课程卷'}])
    if(!path.startsWith('assessment-drafts'))return route.fallback()
    const body=r.postDataJSON(), draft=state.draft
    const suffix=path.slice('assessment-drafts'.length)
    if(r.method()==='GET') {
      if(!suffix)return ok(draft?.status==='EDITING'?[draft]:[])
      return draft && suffix==='/81'?ok(draft):ok(null,'404','草稿不可用')
    }
    state.requests.push([suffix,body])
    if(state.offline)return route.abort('failed')
    if(!suffix&&r.method()==='POST') {
      if(!draft) state.draft={...body,id:81,status:'EDITING',revision:1}
      return ok(state.draft)
    }
    if(!draft||draft.status!=='EDITING'||draft.revision!==body.expectedRevision)return ok({revision:draft?.revision},'409','其他窗口已修改')
    if(suffix==='/81'&&r.method()==='PUT')return ok(state.draft={...draft,...body,revision:draft.revision+1})
    if(suffix==='/81/discard')return ok(state.draft={...draft,status:'DISCARDED'})
    if(suffix==='/81/preview')return ok({previewId:'review-'+draft.revision,totalScore:10,className:'验收教学班',paperName:'随堂练习',
      startTime:draft.payload.startTime,endTime:'2099-02-01T11:00:00',blockers:[],
      warnings:['总分为 10 分，非百分制'],questions:[{type:'SHORT_ANSWER',content:'比较损失',score:10}]})
    if(suffix==='/81/publish'){
      state.sent.push(body)
      if(state.stale)return ok(null,'409','试题已变化，请重新预览')
      Object.assign(draft,{status:'PUBLISHED',paperId:11,sessionId:31,noticePublished:draft.payload.publishNotice})
      if(state.timeout)return route.abort('failed')
      return ok(draft)
    }
    return route.fallback()
  })
  return state
}
const button=(p,name)=>p.getByRole('button',{name,exact:true})
const field=(p,name)=>p.getByLabel(name,{exact:true})
async function enter(page,kind='homework',mode='NEW'){
  await page.goto('/'+kind+'s')
  await button(page,kind==='homework'?'新建作业':'新建考试').click()
  await field(page,'所属课程').selectOption('5')
  await field(page,'名称').fill('学习率与收敛')
  if(mode==='REUSE')await page.getByText('复用已有卷',{exact:true}).click()
  await button(page,'下一步').click()
}
async function arrange(page){
  await button(page,'下一步').click()
  await field(page,'教学班').selectOption('7')
  await field(page,'开始时间').fill('2099-02-01T10:00')
  if(await field(page,'截止时间').count())await field(page,'截止时间').fill('2099-02-01T11:00')
  else await field(page,'同时发布考试通知').check()
  await button(page,'预览发布').click()
  await expect(button(page,'确认发布')).toBeDisabled()
  await page.getByText('总分为 10 分，非百分制',{exact:true}).click()
}
test('M3 long lists keep the next action visible. Logout warns and clears local edits',async({page})=>{
  const s=await setup(page)
  await page.setViewportSize({width:375,height:760})
  await enter(page)
  s.offline=true
  await button(page,'自编题目').click()
  await field(page,'题干').fill('本机内容')
  await expect(button(page,'下一步')).toBeInViewport({timeout:1600})
  await expect(page.locator('.app-topbar').getByRole('button',{name:'打开智能助手'})).toBeVisible()
  await expect(page.locator('.agent-floating-launcher')).toHaveCount(0)
  expect(await button(page,'下一步').evaluate(b=>{
    const rect=b.getBoundingClientRect()
    return b.contains(document.elementFromPoint(rect.right-7,rect.bottom-7))
  })).toBe(true)
  await page.getByRole('button',{name:/账户菜单/}).click()
  const dialog=page.waitForEvent('dialog',{timeout:2500})
  const click=page.getByText('退出登录',{exact:true}).click()
  const prompt=await dialog
  expect(prompt.message()).toMatch(/未同步/)
  await prompt.dismiss()
  await click
  await expect(field(page,'题干')).toHaveValue('本机内容')
  await expect(button(page,'下一步')).toBeInViewport()
  page.once('dialog',d=>d.accept())
  await page.getByRole('button',{name:/账户菜单/}).click()
  await page.getByText('退出登录',{exact:true}).click()
  await expect(page).toHaveURL(/\/$/)
  expect(await page.evaluate(()=>Object.keys(sessionStorage).some(k=>k.startsWith('eduloop:assessment:')))).toBe(false)
})
test('M3 half-written homework resumes from dashboard, acknowledges warning and reads a lost receipt',async({page})=>{
  const s=await setup(page)
  await enter(page)
  await button(page,'自编题目').click()
  await field(page,'题干').fill('参数变号')
  await button(page,'保存并退出').click()
  await page.waitForURL(/\/homeworks/)
  expect(s.draft.step).toBe(2)
  expect(s.draft.payload.questions[0].inlineQuestion.content).toBe('参数变号')
  await page.goto('/console')
  await page.getByRole('link',{name:/继续创建.*学习率与收敛/}).click()
  await expect(field(page,'题干')).toHaveValue('参数变号')
  await field(page,'参考答案').fill('还需要比较损失')
  await arrange(page)
  s.timeout=true
  await button(page,'确认发布').click()
  await expect(page.getByRole('heading',{name:'作业已发布'})).toBeVisible()
  expect(s.sent).toHaveLength(1)
  expect(s.sent[0].confirmedWarnings).toEqual(['总分为 10 分，非百分制'])
  expect(s.unexpected).toEqual([])
})
for (const kind of ['exam','homework'])test('M3 '+kind+' reuse filters archived papers, stale preview requires confirmation again',async({page})=>{
  await page.setViewportSize({width:375,height:810})
  const s=await setup(page,'dark')
  await enter(page,kind,'REUSE')
  await expect(page.getByText('待核对卷')).toHaveCount(0)
  await expect(page.getByText('归档卷')).toHaveCount(0)
  await expect(page.getByText('其他课程卷')).toHaveCount(0)
  await page.getByText('随堂练习',{exact:true}).click()
  await arrange(page)
  expect(s.draft.payload.paperId).toBe(11)
  await expect(page.locator('main')).toContainText('随堂练习 #11')
  expect(s.draft.payload.publishNotice).toBe(kind==='exam')
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  s.stale=true
  await button(page,'确认发布').click()
  await expect(button(page,'重新预览')).toBeVisible()
  s.stale=false
  await button(page,'重新预览').click()
  await expect(button(page,'确认发布')).toBeDisabled()
  await page.getByText('总分为 10 分，非百分制',{exact:true}).click()
  await button(page,'确认发布').click()
  await expect(page.getByRole('heading',{name:/^(作业|考试)已发布$/})).toBeVisible()
  expect(s.unexpected).toEqual([])
})
test('M75 a stale paper link requires a fresh selection and never inherits the last active class',async({page})=>{
  const s=await setup(page)
  await page.route('**/backend/courses/5/r19/classes/7/analytics',r=>r.fulfill({json:{code:'200',data:{periods:[],activities:[]}}}))
  await page.goto('/teaching-classes/7?courseId=5')
  await expect(page.locator('main')).toContainText('验收教学班')
  await page.goto('/assessment-create/exam?courseId=5&paperId=20')
  await field(page,'名称').fill('课中测验')
  await button(page,'下一步').click()
  await expect(page.locator('main')).toContainText('原卷已不可用')
  await button(page,'下一步').click()
  await expect(page.locator('main')).toContainText('请重新选择有效的启用卷')
  await page.getByText('随堂练习',{exact:true}).click()
  await button(page,'下一步').click()
  await expect(field(page,'教学班').locator('option:checked')).toHaveText('选择教学班')
  expect(s.draft.payload.classId).toBeNull()
  expect(s.draft.payload.paperId).toBe(11)
  expect(s.unexpected).toEqual([])
})
test('M3 discarding the active draft removes the reminder and a stale URL cannot recreate it',async({page})=>{
  const s=await setup(page)
  await enter(page)
  await button(page,'保存并退出').click()
  await page.waitForURL(/\/homeworks/)
  page.once('dialog',d=>d.accept())
  await button(page,'放弃 学习率与收敛').click()
  await expect(page.getByRole('region',{name:'考核草稿'})).toHaveCount(0)
  expect(s.draft.status).toBe('DISCARDED')
  const writes=s.requests.length
  await page.goto('/assessment-create/homework/81')
  await expect(page.getByText('草稿已放弃，无法继续编辑')).toBeVisible()
  expect(s.requests).toHaveLength(writes)
  expect(s.unexpected).toEqual([])
})
test('M3 exam with paginated bank selections and a saved running order',async({page})=>{
  const s=await setup(page)
  await enter(page,'exam')
  await button(page,'选入').first().click()
  await button(page,'下一页').click()
  await expect(page.getByText('比较损失 2',{exact:true})).toBeVisible()
  await button(page,'选入').first().click()
  await button(page,'上移').last().click()
  await arrange(page)
  await button(page,'确认发布').click()
  await expect(page.getByRole('heading',{name:'考试已发布'})).toBeVisible()
  expect(s.draft.payload.questions.map(q=>q.questionId)).toEqual([92,91])
  expect(s.unexpected).toEqual([])
})
test('M3 opening is side-effect free, failure retains input and another window cannot be overwritten silently',async({page})=>{
  const s=await setup(page)
  await page.goto('/assessment-create/homework?courseId=5')
  await expect(field(page,'所属课程')).toHaveValue('5')
  await page.waitForTimeout(1600)
  expect(s.requests).toEqual([])
  s.offline=true
  await field(page,'名称').fill('保留本机内容')
  await button(page,'下一步').click()
  await expect(page.getByText(/仅本机/).first()).toBeVisible()
  await page.reload()
  await expect(field(page,'名称')).toHaveValue('保留本机内容')
  s.offline=false
  await button(page,'重试保存').click()
  await expect.poll(()=>s.draft?.id).toBe(81)
  await expect(page.getByText(/已保存/).first()).toBeVisible()
  s.draft.revision+=1
  s.draft.payload.name='其他窗口的标题'
  await field(page,'名称').fill('新标题')
  await button(page,'保存并退出').click()
  await expect(page.getByText(/其他窗口的标题/).first()).toBeVisible()
  await expect(field(page,'名称')).toHaveValue('新标题')
  expect(s.draft.payload.name).toBe('其他窗口的标题')
  expect(s.unexpected).toEqual([])
})
