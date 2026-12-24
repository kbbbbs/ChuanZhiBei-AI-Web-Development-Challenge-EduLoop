import {test,expect} from './fixtures/navigation.js'
import {installTeacherFixtures} from './helpers/teacher-route-fixtures.js'

async function setup(page) {
  const unexpected=await installTeacherFixtures(page,'teacher','light',true)
  const reads=[]
  await page.route('**/backend/**',route=>{
    const request=route.request()
    const url=new URL(request.url())
    const path=url.pathname.replace('/backend','')
    const ok=data=>route.fulfill({json:{code:'200',data}})
    reads.push([path,Object.fromEntries(url.searchParams)])
    if(path==='/teaching-classes')return ok({records:[7,8].map(id=>({id,teacherId:2,courseId:5,className:id===7?'一班':'二班',courseOpen:true,status:1})),total:2})
    if(path==='/api/assessment-drafts') {
      const kind=url.searchParams.get('kind')
      return ok([7,8,null].map((classId,n)=>({kind,status:'EDITING',courseId:5,id:50+n,classId,step:2,
        payload:{name:['一班专用','二班专用','共同草稿'][n]}})))
    }
    if(path.endsWith('/analytics')){
      const active=path.includes('/classes/7/')
      return ok({periods:[{id:'p1',closedAt:active?null:'2026-10-01',pointerVersion:1}],periodId:'p1',rosterSize:8,
        activities:[{lessonReleaseId:'a',activityId:'p',activityVersion:1,title:active?'一班预测题':'二班历史练习',attempts:2,answered:1}]})
    }
    return route.fallback()
  })
  return {unexpected,reads}
}
test('M75 class workspace validates the course, distinguishes inactive periods and resets when switching',async({page})=>{
  const {unexpected,reads}=await setup(page)
  await page.route('**/backend/class-students/class/8',route=>route.fulfill({json:{code:'200',data:[]}}))
  await page.goto('/teaching-classes/7?courseId=5&tab=analytics')
  await expect(page.locator('main')).toContainText('一班预测题')
  await page.getByLabel('切换教学班',{exact:true}).selectOption('8')
  await expect(page.locator('main')).toContainText('本期暂无互动课件')
  await expect(page.locator('main')).not.toContainText('一班预测题')
  await expect(page.locator('main')).not.toContainText('二班历史练习')
  await page.getByLabel('发布期间',{exact:true}).selectOption('p1')
  await expect(page.locator('main')).toContainText('二班历史练习')
  const before=reads.filter(([p])=>p.endsWith('/analytics')).length
  await page.goto('/teaching-classes/7?courseId=999&tab=analytics')
  await expect(page.locator('main')).toContainText('教学班不可用')
  expect(reads.filter(([p])=>p.endsWith('/analytics'))).toHaveLength(before)
  expect(unexpected).toEqual([])
})
for (const [path,kind] of [['papers','exam'],['homework-papers','homework']]) {
  test('M75 '+kind+' template, preview, confirmation and single-paper export stay in their own library',async({page})=>{
    const {unexpected}=await setup(page)
    const trace=[]
    const item={rowNumber:2,valid:true,normalizedData:{courseId:5,paperKind:kind.toUpperCase(),paperId:15,paperQuestionId:24,
      question:{content:'核对 '+kind,type:'SHORT_ANSWER'},score:10}}
    await page.route('**/backend/**',route=>{
      const req=route.request(), url=new URL(req.url())
      const name=url.pathname.replace('/backend/api/','')
      const ok=data=>route.fulfill({json:{code:'200',data}})
      if (name===path)return ok([{id:15,courseId:5,name:'同名卷',status:'PUBLISHED',snapshotStatus:'FROZEN'}])
      if(!name.startsWith('imports/'+path+'/'))return route.fallback()
      const action=name.split('/').at(-1)
      trace.push([action,req.method(),Object.fromEntries(url.searchParams),action==='confirm'?req.postDataJSON():undefined])
      if(action==='preview')return ok({totalRows:1,invalidRows:0,validRows:1,items:[item]})
      if(action==='confirm')return ok({success:1,fail:0})
      return route.fulfill({body:'mock',contentType:'application/octet-stream'})
    })
    await page.goto('/'+path+'?courseId=5')
    await page.getByRole('button',{name:'导出本卷'}).click()
    await page.locator('.paper-list').getByRole('button',{name:'更多',exact:true}).click()
    await page.getByRole('menuitem',{name:'导入',exact:true}).click()
    const dialog=page.getByRole('dialog')
    await dialog.getByRole('button',{name:'下载模板'}).click()
    await dialog.getByRole('combobox').press('Enter')
    await page.getByRole('option',{name:'浏览器测试课程'}).click()
    await dialog.getByRole('textbox',{name:'试卷名称'}).fill('回读同名卷')
    await dialog.locator('input[type=file]').setInputFiles({name:'demo.csv',mimeType:'text/csv',buffer:Buffer.from('mock')})
    await dialog.getByRole('button',{name:'解析预览'}).click()
    await expect(dialog).toContainText('核对 '+kind)
    await dialog.getByRole('button',{name:'确认导入'}).click()
    await expect(dialog).toContainText('导入完成')
    expect(trace.map(row=>row.slice(0,2))).toEqual([['export','GET'],['template','GET'],['preview','POST'],['confirm','POST']])
    expect(trace[0][2]).toMatchObject({paperId:'15',courseId:'5',format:'xlsx'})
    expect(trace[2][2]).toMatchObject({courseId:'5'})
    expect(trace[3][3]).toEqual({courseId:5,name:'回读同名卷',durationMinutes:60,status:'DRAFT',items:[item]})
    expect(unexpected).toEqual([])
  })
  test('M75 '+kind+' frozen paper can be inspected and copied as an independent draft',async({page})=>{
    const {unexpected}=await setup(page)
    let copied=false, payload
    const base='/api/'+path
    const initial={id:15,name:'同名卷',status:'PUBLISHED',courseId:5,totalScore:100,snapshotStatus:'FROZEN',
      paperQuestions:[{id:24,questionId:11,questionContent:'原版题 '+kind,questionType:'SHORT_ANSWER',score:100,requiredAnswer:false}]}
    const draft={...initial,id:16,name:'同名卷新版',status:'DRAFT',sourcePaperId:15,snapshotStatus:'DRAFT',
      paperQuestions:[{...initial.paperQuestions[0],id:25,sourcePaperQuestionId:24}]}
    await page.route('**/backend/**',route=>{
      const r=route.request(), path=new URL(r.url()).pathname.replace('/backend','')
      const ok=data=>route.fulfill({json:{code:'200',data}})
      if(path===base)return ok([initial,{...initial,id:12,name:'待核卷',snapshotStatus:'REVIEW_REQUIRED'},...copied?[draft]:[]])
      if(path===base+'/15')return ok(initial)
      if(path===base+'/15/copy'&&r.method()==='POST'){copied=true;return ok(draft)}
      if(path===base+'/16'&&r.method()==='GET')return ok(draft)
      if(path===base+'/16'&&r.method()==='PUT'){payload=r.postDataJSON();return ok(draft)}
      if(path===base+'/preflight')return ok({warnings:[]})
      if(path==='/api/questions')return ok([{id:11,content:'改过的题库内容',type:'SHORT_ANSWER'}])
      return route.fallback()
    })
    await page.goto('/'+path+'?courseId=5')
    const row=page.getByRole('row').filter({hasText:'同名卷'}).first()
    await expect(row).toBeVisible()
    await expect(row.getByRole('button',{name:'复用',exact:true})).toHaveCount(0)
    await expect(row.getByText('编辑')).toHaveCount(0)
    await expect(page.getByRole('row').filter({hasText:'待核卷'})).not.toContainText('复用')
    await row.getByRole('button',{name:'查看',exact:true}).click()
    await expect(page.getByRole('dialog')).toContainText('原版题 '+kind)
    await page.keyboard.press('Escape')
    await row.getByText('另存新版').click()
    const dialog=page.getByRole('dialog')
    await expect(dialog.getByRole('textbox').first()).toHaveValue('同名卷新版')
    await dialog.getByText('下一步',{exact:true}).click()
    await expect(dialog).toContainText('原版题 '+kind)
    await dialog.getByText('下一步',{exact:true}).click()
    await dialog.getByRole('button',{name:/保存|确定/}).click()
    await expect.poll(()=>payload?.questions?.[0]).toMatchObject({questionId:11,sourcePaperQuestionId:24,requiredAnswer:false})
    expect(unexpected).toEqual([])
  })
}
for(const [path,kind] of [['homeworks','HOMEWORK'],['exams','EXAM']]){
  test('M75 '+kind+' session export sends the class and correct resource type',async({page})=>{
    const {unexpected}=await setup(page)
    const calls=[]
    await page.route('**/backend/api/imports/**/export*',route=>{
      const url=new URL(route.request().url())
      calls.push([url.pathname,url.searchParams.get('classId'),url.searchParams.get('format')])
      return route.fulfill({body:'mock',contentType:'text/csv'})
    })
    await page.goto('/'+path+'?courseId=5&classId=7')
    await page.getByRole('button',{name:'导出CSV'}).click()
    const resource=kind==='EXAM'?'exams':'homework-sessions'
    await expect.poll(()=>calls).toEqual([['/backend/api/imports/'+resource+'/export','7','csv']])
    expect(unexpected).toEqual([])
  })
  test('M75 '+kind+' filters one class and course-wide drafts without claiming',async({page})=>{
    const {unexpected,reads}=await setup(page)
    await page.goto('/'+path+'?courseId=5&classId=7')
    const drafts=page.getByRole('region',{name:'考核草稿'})
    await expect(drafts).toContainText('本班草稿')
    await expect(drafts).toContainText('待选班草稿')
    await expect(drafts).toContainText('一班专用')
    await expect(drafts).not.toContainText('二班专用')
    await expect(drafts.getByText('共同草稿')).toHaveCount(1)
    await expect(drafts.locator('a').filter({hasText:'共同草稿'})).toHaveAttribute('href','/assessment-create/'+kind.toLowerCase()+'/52?courseId=5&classId=7&fromClass=1')
    expect(reads.filter(([p])=>p==='/api/assessment-drafts')).toEqual([['/api/assessment-drafts',{courseId:'5',classId:'7',kind,includeUnassigned:'true'}]])
    expect(unexpected).toEqual([])
  })
}
test('M75 selected report and class survive return from evidence, reject stale session',async({page})=>{
  const {unexpected}=await setup(page)
  await page.goto('/grade-analysis?courseId=5&reportId=report-5')
  await page.getByRole('button',{name:'核对验收教学班答卷'}).click()
  await expect(page).toHaveURL(/reports\/report-5\/data/)
  await expect(page.locator('.analysis-data')).toContainText('验收学生')
  await page.getByRole('link',{name:'返回原报告'}).click()
  await expect(page.locator('.report-body')).toContainText('85 分')
  await expect(page).toHaveURL(/reportId=report-5/)
  await page.goto('/grade-analysis/reports/report-5/data?courseId=5&classId=99&assessmentId=21&type=EXAM')
  await expect(page.locator('main')).toContainText('不可用')
  await expect(page.locator('main')).not.toContainText('验收学生')
  expect(unexpected).toEqual([])
})
test('M75 invalid resource scope never falls through to an unfiltered bank request',async({page})=>{
  const {unexpected,reads}=await setup(page)
  for(const path of ['papers','homework-papers','questions']){
    await page.goto('/'+path+'?courseId=404')
    await expect(page.locator('main')).toContainText('链接中的课程或教学班不可用')
    await expect(page.locator('main')).not.toContainText('验收试卷名称')
    expect(reads.some(([api])=>api==='/api/'+path)).toBe(false)
  }
  expect(unexpected).toEqual([])
})
test('M75 roster resolves the selected class names, no data left after switching',async({page})=>{
  const {unexpected}=await setup(page)
  await page.route('**/backend/class-students/class/8',r=>r.fulfill({json:{code:'200',data:[]}}))
  await page.goto('/teaching-classes/7?courseId=5&tab=students')
  const panel=page.getByRole('region',{name:'学生名单'})
  await expect(panel).toContainText('验收学生')
  await page.getByLabel('切换教学班',{exact:true}).selectOption('8')
  await expect(panel).toContainText('暂无学生')
  await expect(panel).not.toContainText('验收学生')
  expect(unexpected).toEqual([])
})
test('M75 report binds matching assessment kind, class, student and original report after reload',async({page})=>{
  const {unexpected}=await setup(page)
  const answers=[]
  await page.route('**/backend/api/learning-analysis/reports/report-5**',route=>{
    const url=new URL(route.request().url())
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if(url.pathname.endsWith('/answer')){
      const params=Object.fromEntries(url.searchParams)
      answers.push(params)
      return ok({studentId:Number(params.studentId),examId:21,status:'GRADED',answers:[{questionContent:'原题',answerContent:params.type+'个人原话'}]})
    }
    const assessments=['EXAM','HOMEWORK'].map((type,i)=>({type,id:21,title:'第 2 次',classId:i+7,className:i?'二班':'一班',
      students:[{studentId:18+i,studentName:i?'匿名乙':'匿名甲',status:'GRADED'}]}))
    return ok({courseId:5,id:'report-5',status:'SUCCESS',snapshot:{courseId:5,classes:[],assessments}})
  })
  const link='/grade-analysis/reports/report-5/data?courseId=5&classId=7&type=EXAM&assessmentId=21&studentId='
  await page.goto(link+'18')
  const panel=page.getByRole('region',{name:'核对历史答卷'})
  await panel.getByRole('button',{name:'查看答卷'}).click()
  await expect(panel).toContainText('EXAM个人原话')
  await page.getByLabel('报告教学班',{exact:true}).selectOption('8')
  await expect(panel).toContainText('匿名乙')
  await expect(panel).not.toContainText('EXAM个人原话')
  await page.reload()
  await panel.getByRole('button',{name:'查看答卷'}).click()
  await expect(panel).toContainText('HOMEWORK个人原话')
  expect(answers.map(row=>[row.type,row.assessmentId,row.studentId])).toEqual([['EXAM','21','18'],['HOMEWORK','21','19']])
  await page.goto(link+'19')
  await expect(page.locator('main')).toContainText('不可用')
  await expect(panel).toHaveCount(0)
  expect(unexpected).toEqual([])
})
