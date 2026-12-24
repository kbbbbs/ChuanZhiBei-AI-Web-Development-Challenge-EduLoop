import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'
import { setup as installStudent } from './helpers/interactive-lesson-fixtures.js'

const button = (page, name) => page.getByRole('button', { name, exact: true })
const field = (page, name) => page.getByLabel(name, {exact: true})
const region = (page, name) => page.getByRole('region', {name, exact: true})
const classPath = tab => '/teaching-classes/7?courseId=5&tab=' + tab
const plans = [
  ['homeworks', '作业', 'HOMEWORK', 'homework-papers', 11, '/homework/11/submissions'],
  ['exams', '考试', 'EXAM', 'papers', 21, '/exams/21/grading'],
]

async function setup(page, [tab, label, kind, library, id]) {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const paper = {id:25, name:'学习率'+label+'卷', courseId:5, teacherId:2,
    status:'PUBLISHED', snapshotStatus:'FROZEN', assessmentType:kind, totalScore:100, durationMinutes:45}
  const session = {id, classId:7, teacherId:2, paperId:25, name:'第一章'+label,
    startTime:'2026-01-06T08:00', endTime:'2026-01-06T10:00', status: 'CLOSED'}
  const state = {requests:[], unexpected, sent:0, writes:[], rows:[session, {...session,id:91,classId:8,name:'二班专用'}]}
  await page.route('**/backend/**',route=>{
    const req=route.request(), url=new URL(req.url()), path=url.pathname.replace('/backend','')
    const ok=data=>route.fulfill({json:{code:'200',data}})
    state.requests.push([path, Object.fromEntries(url.searchParams)])
    if(path==='/courses/5/r19/publications/classes/7' && req.method()==='GET') return ok({courseId:5,classId:7,pointerVersion:0,current:null,versions:[]})
    if(path==='/courses/5/r19/publications/classes/7/preview' && req.method()==='GET') return ok({courseId:5,classId:7,pointerVersion:0,textbook:[]})
    if(path==='/teaching-classes')return ok({records:[7,8].map(id=>({id,teacherId:2,courseId:5,
      className:id===7?'一班':'二班',courseOpen:true,status:1})),total:2})
    if(path==='/api/'+tab)return ok(state.rows)
    if(path==='/api/'+tab+'/'+id)return ok(session)
    if(path==='/api/submissions'||path==='/api/homework-submissions')return ok([])
    if(path==='/api/'+library)return ok(state.empty?[]:[paper, {...paper,id:26,courseId:6,name:'其他课程卷'},
      {...paper,id:27,teacherId:3,name:'其他教师卷'}, {...paper,id:28,status:'DRAFT',name:'未启用卷'},
      {...paper,id:29,snapshotStatus:'REVIEW_REQUIRED',name:'待核对卷'},
      {...paper,id:30,assessmentType:kind==='EXAM'?'HOMEWORK':'EXAM',name:'其他类型卷'}])
    const drafts='/api/assessment-drafts'
    if(!path.startsWith(drafts))return route.fallback()
    const suffix=path.slice(drafts.length)
    if(req.method()==='GET')return ok(suffix?state.draft:state.draft?.status==='EDITING'?[state.draft]:[])
    const body=req.postDataJSON()
    state.writes.push([suffix,body])
    if(!suffix)return ok(state.draft={...body, id:81, status:'EDITING', revision:1,courseId:5,classId:body.payload.classId})
    if(suffix==='/81')return ok(state.draft={...state.draft,...body,revision:state.draft.revision+1,classId:body.payload.classId})
    if(suffix==='/81/preview')return ok({previewId:'preview',className:'一班',totalScore:100,paperName:paper.name,
      warnings:[],blockers:[],questions:[{type:'SHORT_ANSWER',content:'核对损失',score:100}]})
    if(suffix==='/81/publish'){
      state.sent++
      state.rows.push({...session,...state.draft.payload,id:82,status:'PUBLISHED',
        endTime:state.draft.payload.endTime || '2099-02-01T11:00:00'})
      state.draft={...state.draft, status:'PUBLISHED',sessionId:82,paperId:25}
      return ok({sessionId:82,paperId:25,noticePublished:false})
    }
    return route.fallback()
  })
  return state
}

for(const plan of plans) {
  const [tab,label,kind,library,id,grading]=plan
  test('A09 '+kind+' publishes only an enabled course paper, retains class after autosave and receipt', async ({page,context})=>{
    const s=await setup(page,plan)
    await page.goto(classPath(tab))
    const list=region(page,label+'列表')
    await expect(list).toContainText('第一章'+label)
    await expect(list).not.toContainText('二班专用')
    await expect(page.locator('main a[href*="papers"]')).toHaveCount(0)
    await button(page,'新建'+label).click()
    await expect(field(page,'所属课程')).toHaveValue('浏览器测试课程')
    await expect(page.locator('.wizard')).not.toContainText('新组一份卷')
    const paper=page.getByRole('button',{name:new RegExp('学习率'+label+'卷')})
    await expect(paper).toBeVisible()
    await expect(page.locator('.paper-options button')).toHaveCount(1)
    expect(s.requests.filter(([p])=>p==='/api/'+library)).toEqual([['/api/'+library,{teacherId:'2',courseId:'5'}]])
    await paper.click()
    await button(page,'下一步').click()
    await field(page,'名称').fill('本班新安排')
    await button(page,'下一步').click()
    await expect(field(page,'教学班')).toHaveValue('7')
    await expect(field(page,'教学班')).toBeDisabled()
    await page.reload()
    await expect(field(page,'教学班')).toHaveValue('7')
    await field(page,'开始时间').fill('2099-02-01T10:00')
    if(kind==='HOMEWORK')await field(page,'截止时间').fill('2099-02-01T11:00')
    await button(page,'预览发布').click()
    await expect(page.locator('.review')).toContainText('核对损失')
    expect(s.draft.payload).toMatchObject({mode:'REUSE',courseId:5,paperId:25,classId:7,questions:[]})
    expect(s.draft.kind).toBe(kind)
    await button(page,'确认发布').click()
    await button(page,'查看'+label+'安排').click()
    await expect(page).toHaveURL(u=>u.pathname==='/teaching-classes/7'&&u.searchParams.get('tab')===tab&&u.searchParams.get('sessionId')==='82')
    await expect(list.locator('.work-target')).toContainText('本班新安排')
    expect(s.sent).toBe(1)
    const student=await context.newPage()
    const learner=await installStudent(student,'A02')
    const requests=[]
    await student.route('**/backend/**',route=>{
      const req=route.request(),path=new URL(req.url()).pathname.replace('/backend','')
      const ok=data=>route.fulfill({json:{code:'200',data}})
      if(req.method()!=='GET')requests.push(path)
      if(path==='/class-students/student/3')return ok([{classId:7,status:1}])
      if(path==='/api/'+tab)return ok(s.rows)
      if(path==='/api/submissions'||path==='/api/homework-submissions')return ok([])
      return route.fallback()
    })
    await student.goto('/my-'+tab+'?sessionId=82&classId=7')
    const target=region(student,label+'安排')
    await expect(target).toContainText('本班新安排')
    await expect(target).toContainText('一班')
    await expect(target.getByRole('button')).toBeDisabled()
    await expect(region(student,label+'列表')).not.toContainText('二班专用')
    await student.goto('/my-'+tab+'?sessionId=82&classId=8')
    await expect(student.locator('main')).toContainText('该安排不可用')
    await expect(target).toHaveCount(0)
    expect(learner.unexpected).toEqual([])
    expect(requests).toEqual([])
    await student.close()
    expect(s.requests.some(([p])=>p==='/api/questions')).toBe(false)
    expect(s.unexpected).toEqual([])
  })
  test('A09 '+kind+' classroom details, grading and return after refresh',async({page})=>{
    const s=await setup(page,plan)
    await page.goto(classPath(tab))
    const row=region(page,label+'列表').getByRole('row').filter({hasText:'第一章'+label})
    await button(row,'详情').click()
    const detail=page.getByRole('dialog')
    await expect(detail).toContainText('第一章'+label)
    await expect(detail).toContainText('一班')
    await button(detail,'批改').click()
    await expect(page).toHaveURL(u=>u.pathname===grading && u.searchParams.get('classId')==='7')
    await page.reload()
    await button(page,'返回').click()
    await expect(page).toHaveURL(u=>u.pathname==='/teaching-classes/7'&&u.searchParams.get('tab')===tab&&u.searchParams.get('sessionId')===String(id))
    await expect(row).toBeVisible()
    expect(s.unexpected).toEqual([])
  })
}

test('A09 pending draft opens without claiming a class, and class switch cannot claim it silently', async({page})=>{
  const s=await setup(page,plans[0])
  s.draft={id:81, kind:'HOMEWORK',courseId:5, classId:null,status:'EDITING',revision:2,step:3,
    payload:{name:'待选班作业',classId:null,courseId:5,mode:'REUSE',paperId:25,questions:[]}}
  await page.goto(classPath('homeworks'))
  await page.getByRole('link',{name:/继续创建作业 待选班作业/}).click()
  const group=field(page,'教学班')
  await expect(group).toBeEnabled()
  await expect(group.locator('option')).toHaveCount(2)
  await expect(group).not.toContainText('二班')
  expect(s.writes).toHaveLength(0)
  await group.selectOption('7')
  await button(page,'保存并退出').click()
  await expect(page).toHaveURL(u=>u.pathname==='/teaching-classes/7' && u.searchParams.get('tab')==='homeworks')
  expect(s.draft.payload.classId).toBe(7)
  await page.goto('/assessment-create/homework/81?courseId=5&classId=8&fromClass=1')
  await expect(page.getByRole('alert')).toContainText('草稿与当前教学班不匹配')
  expect(s.writes).toHaveLength(1)
  expect(s.unexpected).toEqual([])
})

test('A09 legacy scoped route remains usable and empty library cannot compose or publish', async({page})=>{
  const s=await setup(page,plans[1])
  s.empty=true
  await page.goto('/exams?courseId=5&classId=7')
  await expect(region(page,'考试列表')).toContainText('第一章考试')
  await expect(page.locator('main a[href*="papers"]')).toHaveCount(0)
  await button(page,'新建考试').click()
  await expect(page.locator('.wizard')).toContainText('暂无已启用的考试卷')
  await expect(page.locator('.wizard')).not.toContainText('新组一份卷')
  await button(page,'下一步').click()
  await expect(page.getByRole('alert')).toContainText('请选择一份已启用')
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})

test('A09 published result belongs to the entry class and a wrong-class deep link cannot load scores or grading', async({page})=>{
  const s=await setup(page,plans[1])
  s.rows[0].status='RESULTS_SUBMITTED'
  await page.goto(classPath('exams'))
  await button(region(page,'考试列表'),'成绩').click()
  await expect(region(page,'考试统计')).toBeVisible()
  await button(page,'返回').click()
  await expect(page).toHaveURL(u=>u.pathname==='/teaching-classes/7'&&u.searchParams.get('tab')==='exams')
  for(const path of ['results','grading']){
    await page.goto('/exams/21/'+path+'?courseId=5&classId=8&fromClass=1')
    await expect(page.locator('main')).toContainText('未加载')
  }
  expect(s.requests.filter(([p])=>p.endsWith('/results'))).toHaveLength(1)
  expect(s.requests.filter(([p])=>p==='/api/submissions')).toHaveLength(0)
  expect(s.unexpected).toEqual([])
})

test('A09 375px classroom actions and paper picker fit, switching tabs stays in class', async({page},info)=>{
  const s=await setup(page,plans[0])
  await page.setViewportSize({width:375,height:812})
  await page.goto('/teaching-classes/7?courseId=5&tab=content')
  await page.getByRole('navigation',{name:'本班教学管理'}).getByRole('link',{name:'作业管理'}).click()
  await expect(page).toHaveURL(u=>u.pathname==='/teaching-classes/7' && u.searchParams.get('tab')==='homeworks')
  await expect(region(page,'作业列表')).toContainText('第一章作业')
  const check=async(name)=>{
    await expect(page.locator('main .el-loading-mask:visible')).toHaveCount(0)
    await expect.poll(()=>page.locator('html,main,.class-workspace,.exam-list,.wizard').evaluateAll(nodes=>
      nodes.filter(n=>n.scrollWidth > n.clientWidth+1).map(n=>n.className||n.tagName))).toEqual([])
    await page.screenshot({path:info.outputPath(name+'.png'),animations:'disabled',fullPage:true})
  }
  await check('class')
  await expect.poll(()=>page.locator('.el-pagination .btn-next').evaluate(btn=>{
    const rect=btn.getBoundingClientRect(), assistant=document.querySelector('.agent-floating-launcher')?.getBoundingClientRect()
    return !assistant || rect.bottom<=assistant.top || rect.top>=assistant.bottom || rect.right<=assistant.left
  })).toBe(true)
  await page.locator('.el-pagination').scrollIntoViewIfNeeded()
  await page.locator('main').evaluate(main=>{main.scrollTop=main.scrollHeight})
  await expect.poll(()=>page.locator('.el-pagination').evaluate(p=>{
    const rect=p.getBoundingClientRect(), assistant=document.querySelector('.agent-floating-launcher')?.getBoundingClientRect()
    return !assistant||rect.bottom<=assistant.top||rect.right<=assistant.left
  })).toBe(true)
  await button(page,'新建作业').click()
  await expect(page.locator('.paper-options button')).toHaveCount(1)
  await expect(page.locator('#wizard-heading')).toBeInViewport()
  await check('wizard')
  expect(s.unexpected).toEqual([])
})

test('A09 a previous composition draft is preserved, no inline authoring in a classroom', async ({page})=>{
  const s=await setup(page,plans[0])
  s.draft={id:81,kind:'HOMEWORK',courseId:5,classId:null,status:'EDITING',revision:2,step:2,
    payload:{name:'课前草稿',classId:null,courseId:5,mode:'NEW',questions:[{questionId:45,score:10}]}}
  await page.goto(classPath('homeworks'))
  await page.getByRole('link',{name:/继续创建作业 课前草稿/}).click()
  await expect(page.locator('.wizard')).toContainText('原草稿')
  await expect(page.locator('.wizard')).not.toContainText('自编题目')
  expect(s.writes).toHaveLength(0)
  expect(s.draft.payload.questions).toHaveLength(1)
  expect(s.requests.some(([p])=>p==='/api/questions')).toBe(false)
  await page.getByRole('link',{name:'← 返回本班作业'}).click()
  s.draft.payload.questions=[]
  await page.getByRole('link',{name:/继续创建作业 课前草稿/}).click()
  await button(page,'改用已启用卷').click()
  await page.getByRole('button',{name:/学习率作业卷/}).click()
  await button(page,'下一步').click()
  await expect(field(page,'名称')).toHaveValue('课前草稿')
  expect(s.draft.payload).toMatchObject({paperId:25,classId:null,mode:'REUSE'})
  expect(s.unexpected).toEqual([])
})
