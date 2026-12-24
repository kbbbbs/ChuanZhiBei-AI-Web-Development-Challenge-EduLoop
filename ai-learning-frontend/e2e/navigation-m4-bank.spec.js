import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

const root='/api/questions/generation-tasks'
const url='/courses/5?tab=materials'
const linked=url+'&taskId=old-22'
const dialog=page=>page.getByRole('dialog',{name:'根据知识库出题'})
const btn=(scope,name)=>scope.getByRole('button',{name,exact:true})
const draft=(n,more={})=>({draftId:'d'+n,type:'SHORT_ANSWER',content:'判断参数变号 '+n,
  answers:[{answerContent:'比较两次损失',sortOrder:1}],difficulty:'MEDIUM',
  analysis:'观察损失的变化趋势',generationReference:'讲义第 2 页的例子',...more})
async function setup(page,{wrongCourse=false,wrongRead=false,partial=false,failDraft=false}={}){
  const unexpected=await installTeacherFixtures(page,'teacher','light',true)
  const task={id:'old-22',knowledgeBaseId:'kb',courseId:wrongCourse?6:5,status:partial?'INCOMPLETE':'READY',
    requested:partial?3:2,generated:2,saved:0,createdAt:'2026-11-27T10:00:00',questions:[draft(1),draft(2)]}
  const state={task,unexpected,requests:[],writes:[],saved:[]}
  await page.route('**/backend/**',async route=>{
    const request=route.request(), u=new URL(request.url()), path=u.pathname.replace('/backend','')
    const method=request.method(), body=request.postData()?request.postDataJSON():null
    const ok=data=>route.fulfill({json:{code:'200',data}})
    state.requests.push(path)
    if(method!=='GET')state.writes.push([path,body])
    if(path==='/api/assistant/sessions')return ok([])
    if(path==='/courses/5')return ok({id:5,title:'人工智能基础',teacherId:2,setupStage:'COMPLETED'})
    if(path==='/api/rag/courses/5/knowledge-base/current')return ok({id:'kb',owner_id:2,name:'人工智能基础资料',knowledge_count:0})
    if(path==='/api/rag/knowledge-bases/kb/documents'||path==='/api/rag/courses/5/document-access')return ok([])
    if(path===root && method==='GET')return ok([{...task,id:'recent'}])
    if(path===root && method==='POST')return ok({...task,id:'recent',status:'RUNNING',generated:0,questions:[]})
    if(path===root+'/recent')return ok({...task,id:'recent'})
    if(path===root+'/old-22')return ok(task)
    if(path===root+'/old-22/questions'&&method==='PUT'){
      if(failDraft)return route.fulfill({status:503,json:{code:'503',msg:'暂不可用'}})
      task.questions=body.map(row=>({...task.questions.find(q=>q.draftId===row.draftId),...row}))
      return ok(task)
    }
    if(path===root+'/old-22/resume'&&method==='POST'){
      Object.assign(task,{status:'READY',generated:3,questions:[...task.questions,draft(3)]})
      return ok(task)
    }
    if([root+'/old-22/save',root+'/recent/save'].includes(path)&&method==='POST'){
      state.saved.push(body?.draftIds)
      await new Promise(resolve=>setTimeout(resolve,200))
      const pending=task.questions.filter(q=>!q.saved&&body?.draftIds?.includes(q.draftId))
      let failedNow=0
      for(const row of pending){
        if(row.draftId==='d2'&&state.saved.length===1){
          row.saveError='答案需要核对'
          failedNow++
        } else {
          Object.assign(row,{saved:true,savedId:row.draftId==='d1'?81:82,saveError:null})
          task.saved++
        }
      }
      if(task.saved===task.requested)task.status='SAVED'
      return ok({...task,id:path.split('/').at(-2),savedNow:pending.length-failedNow,failedNow})
    }
    if(path==='/api/questions/81')return ok({...draft(1),id:81,courseId:wrongRead?7:5,teacherId:2,content:'正式题目重新读取'})
    return route.fallback()
  })
  return state
}

test('M7 teacher can spot review risks before saving, without posting content',async({page})=>{
  const s=await setup(page)
  s.task.questions[0].analysis=' '
  s.task.questions[0].generationReference=null
  s.task.questions[0].type='SINGLE_CHOICE'
  s.task.questions[0].options=[{optionKey:'A',optionContent:'上升'},{optionKey:'B',optionContent:' 上升 '}]
  s.task.questions[0].answers=[{answerContent:'C'}]
  await page.goto(linked)
  const d=dialog(page)
  await expect(d).toContainText('判断参数变号 1')
  const issues=d.getByLabel('入库前核对')
  await expect(issues).toHaveCount(1)
  for(const hint of ['选项文字重复','答案未对应现有选项','缺少解析','未附参考资料'])await expect(issues).toContainText(hint)
  expect(s.writes).toEqual([])
})

test('M4 teacher question bank and course library open the same review without generating twice',async({page})=>{
  const s=await setup(page)
  await page.goto('/questions?courseId=5')
  await btn(page,'AI 出题').click()
  const d=dialog(page)
  await expect(d).toContainText('人工智能基础资料')
  await btn(d.getByTestId('gen-task-list'),'打开').click()
  await expect(d).toContainText('判断参数变号 1')
  await btn(d,'关闭').click()
  await btn(page,'根据资料出题').click()
  await btn(d.getByTestId('gen-task-list'),'打开').click()
  await expect(d).toContainText('比较两次损失')
  expect(s.writes).toEqual([])
  expect(s.requests.filter(x=>x===root+'/recent')).toHaveLength(2)
  expect(s.unexpected).toEqual([])
})
test('M84 题库跨模块出题后可按入库编号核对，返回保留课程、题型、页码与关键词', async({page})=>{
  const s=await setup(page), reads=[]
  await page.route('**/backend/api/questions?*',route=>{
    const query=Object.fromEntries(new URL(route.request().url()).searchParams)
    reads.push(query)
    return route.fulfill({json:{code:'200',data:{content:[{...draft(1),id:71}],totalElements:24}}})
  })
  await page.goto('/questions?courseId=5')
  const keyword=page.getByPlaceholder('请输入题目内容')
  await keyword.fill('变号')
  await page.getByRole('region',{name:'筛选题目'}).getByRole('combobox',{name:'题目类型'}).press('Enter')
  await page.getByRole('option',{name:'简答题'}).click()
  await btn(page,'查询').click()
  await expect.poll(()=>reads.at(-1)?.keyword).toBe('变号')
  await page.locator('.el-pager li').filter({hasText:/^2$/}).click()
  await expect.poll(()=>reads.at(-1)?.page).toBe('1')
  await btn(page,'AI 出题').click()
  const d=dialog(page)
  await expect(d.getByRole('link',{name:'返回题库'})).toBeVisible({timeout:3000})
  expect(page.url()).not.toContain(encodeURIComponent('变号'))
  await btn(d.getByTestId('gen-task-list'),'打开').click()
  await expect(d).toContainText('判断参数变号 1')
  await page.reload()
  await btn(d,'确认入库').first().click()
  await d.getByRole('link',{name:/查看题目 81/}).click()
  await expect(page.getByTestId('located-question')).toContainText('正式题目重新读取')
  await expect(keyword).toHaveValue('变号')
  await btn(page,'返回题目列表').click()
  await expect(page.getByTestId('located-question')).toHaveCount(0)
  expect(reads.at(-1)).toMatchObject({page:'1',size:'10',keyword:'变号',type:'SHORT_ANSWER',courseId:'5'})
  expect(s.saved).toEqual([['d1']])
  expect(s.unexpected).toEqual([])
})
test('M4 old task outside recent list shows explanations, handles partial saves and recovers by exact question id',async({page},info)=>{
  const s=await setup(page)
  await page.goto(linked)
  const d=dialog(page)
  await expect(d).toContainText('观察损失的变化趋势')
  await expect(d).toContainText('讲义第 2 页的例子')
  await btn(d,'保存 2 道题到题库').click()
  await expect(d).toContainText('答案需要核对')
  await expect(d).toContainText('已入库')
  await btn(d,'定位失败题目').click()
  await expect(btn(d,'重试入库')).toBeInViewport()
  await page.screenshot({path:info.outputPath('partial.png')})
  await btn(d,'重试入库').evaluate(el=>{el.click();el.click()})
  await expect(d).toContainText('保存完成')
  expect(s.saved).toEqual([['d1','d2'],['d2']])
  await d.getByRole('link',{name:/查看题目 81/}).click()
  await expect(page).toHaveURL(/questions\?.*questionId=81/)
  await expect(page.getByTestId('located-question')).toContainText('正式题目重新读取')
  await expect(page.getByTestId('located-question')).toContainText('比较两次损失')
  expect(s.unexpected).toEqual([])
})
test('M4 individual save, edit before resume and continue remaining generation retain a saved item on mobile',async({page},info)=>{
  await page.setViewportSize({width:375,height:812})
  const s=await setup(page,{partial:true})
  await page.goto(linked)
  const d=dialog(page)
  await btn(d,'确认入库').first().click()
  await expect(d).toContainText('已入库')
  await btn(d,'编辑').last().click()
  const edit=page.getByRole('dialog',{name:'编辑题目'})
  await edit.getByLabel('题干',{exact:true}).fill('微调后的题干')
  await btn(edit,'保存').click()
  await d.getByTestId('resume-gen-task').click()
  await expect(d).toContainText('判断参数变号 3')
  await expect(d).toContainText('微调后的题干')
  await expect(d).toContainText('已入库')
  expect(s.saved).toEqual([['d1']])
  expect(s.task.questions[1].draftId).toBe('d2')
  expect(await d.evaluate(el=>el.scrollWidth<=el.clientWidth+1)).toBe(true)
  await page.screenshot({path:info.outputPath('mobile.png')})
  expect(s.unexpected).toEqual([])
})
test('M4 cross-course task and question links do not leak question content',async({page})=>{
  const s=await setup(page,{wrongCourse:true,wrongRead:true})
  await page.goto(linked)
  await expect(dialog(page)).toContainText('出题任务不可用')
  await expect(page.getByText('判断参数变号 1')).toHaveCount(0)
  await page.goto('/questions?courseId=5&questionId=81')
  await expect(page.getByTestId('located-question')).toContainText('题目不可用')
  await expect(page.getByText('正式题目重新读取')).toHaveCount(0)
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
test('M4 generation is explicit, one request follows progress and review is accessible after closing',async({page})=>{
  const s=await setup(page)
  await page.goto(url)
  await btn(page,'根据资料出题').click()
  const d=dialog(page)
  await btn(d,'开始生成').evaluate(el=>{el.click();el.click()})
  await expect(d).toContainText('可以关闭窗口')
  await expect(d).toContainText('判断参数变号 2')
  expect(s.writes.map(x=>x[0])).toEqual([root])
  expect(s.writes[0][1].courseId).toBe(5)
  await expect(page).toHaveURL(/taskId=recent/)
  await page.reload()
  await expect(dialog(page)).toContainText('判断参数变号 2')
  expect(s.writes.map(x=>x[0])).toEqual([root])
  expect(s.unexpected).toEqual([])
})
test('M4 edited options retain correct answer after reordering and flush before saving',async({page})=>{
  const s=await setup(page)
  Object.assign(s.task.questions[0],{
    type:'SINGLE_CHOICE',answers:[{answerContent:'C',sortOrder:1}],
    options:['甲','乙','丙'].map((text,i)=>({optionKey:'ABC'[i],optionContent:text,sortOrder:i+1}))
  })
  await page.goto(linked)
  const d=dialog(page)
  await btn(d,'编辑').first().click()
  const edit=page.getByRole('dialog',{name:'编辑题目'})
  await btn(edit,'移除').first().click()
  await edit.getByLabel('选项 A').fill('改过的乙')
  await btn(edit,'保存').click()
  await btn(d,'确认入库').first().click()
  await expect(d).toContainText('已入库')
  expect(s.saved).toEqual([['d1']])
  expect(s.writes[0][1][0].generationReference).toBeUndefined()
  expect(s.task.questions[0].answers[0].answerContent).toBe('B')
  expect(s.task.questions[0].options[0].optionContent).toBe('改过的乙')
  expect(s.unexpected).toEqual([])
})
test('M4 failed teacher edit stays editable and blocks saving stale text',async({page})=>{
  const s=await setup(page,{failDraft:true})
  await page.goto(linked)
  const d=dialog(page)
  await btn(d,'编辑').first().click()
  const edit=page.getByRole('dialog',{name:'编辑题目'})
  await edit.getByLabel('题干',{exact:true}).fill('课后补充内容')
  await btn(edit,'保存').click()
  await btn(d,'确认入库').first().click()
  await expect(d).toContainText('题目修改尚未保存')
  await expect(d).toContainText('课后补充内容')
  await expect(btn(d,'编辑').first()).toBeEnabled()
  expect(s.saved).toEqual([])
  expect(s.unexpected).toEqual([])
})
