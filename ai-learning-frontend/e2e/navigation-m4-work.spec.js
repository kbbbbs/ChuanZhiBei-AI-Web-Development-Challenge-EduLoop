import {test, expect} from './fixtures/navigation.js'
import {installRouteFixtures} from './helpers/full-route-fixtures.js'

const item=(kind,id,title,target={},values={})=>({key:kind+':'+id,kind,objectId:String(id),title,target,
  courseId:5,courseTitle:'人工智能基础',classId:null,bucket:'TODO',reason:'等待处理',count:1,...values})
const samples=[
  item('DOCUMENT','d-8','教学大纲.pdf',{documentId:'d-8',documentVersion:2,sourcePage:3}),
  item('PREPARATION',6,'学习率实验',{projectId:6,prepStep:2,lessonKey:'4.2',sectionId:'group',activityId:'lab'}),
  item('QUESTION_TASK','q-1','巩固题',{taskId:'q-1'}),
  item('EXAM_DRAFT',3,'期末检测',{draftId:3,step:3}),
  item('HOMEWORK_GRADING',12,'机器学习练习',{sessionId:12},{className:'一班',classId:7,count:3}),
]
const upcoming=item('EXAM_SESSION',9,'训练曲线小测',{sessionId:9},{classId:7,className:'一班',bucket:'UPCOMING',startTime:'2099-11-11T08:00:00'})
const running=item('DOCUMENT','book','实验指南.pdf',{documentId:'book'},{bucket:'PROCESSING',progress:32})
const fill=(items,extra={})=>({items,counts:{TODO:8,PROCESSING:1,UPCOMING:1},partialSources:[],nextCursor:null,asOf:'2026-12-21T14:00:00',...extra})
const region=p=>p.getByRole('region',{name:'教学任务'})
const tab=(p,bucket)=>region(p).getByRole('tab',{name:new RegExp(bucket)})
async function setup(page,theme='light'){
  const unexpected=await installRouteFixtures(page,'teacher',theme,{dashboard:true})
  const state={unexpected,requests:[],writes:[],reads:[],wait:null}
  await page.route('**/backend/**',async r=>{
    const req=r.request(),u=new URL(req.url()),path=u.pathname.slice('/backend'.length)
    const ok=data=>r.fulfill({json:{code:'200',data}})
    if(req.method()!=='GET'){state.writes.push(path);return r.abort()}
    state.reads.push(path)
    if(path==='/api/learning-analysis/templates')return ok([])
    if(path==='/api/learning-analysis/reports')return ok({total:0,records:[]})
    if(path==='/courses')return ok({total:2,records:[{id:5,title:'人工智能基础',teacherId:2},{id:6,title:'计算机网络',teacherId:2}]})
    if(path==='/teaching-classes')return ok({total:1,records:[{id:7,teacherId:2,courseId:5,className:'一班'}]})
    if(path==='/api/teacher/work-items'){
      const q=Object.fromEntries(u.searchParams)
      state.requests.push(q)
      if(state.wait&&q.courseId==='5')await state.wait
      if(state.fail)return r.fulfill({status:503,json:{code:'503'}})
      if(q.courseId==='6')return ok(fill([item('EXAM_DRAFT',9,'协议设计',{draftId:9},{courseId:6,courseTitle:'计算机网络'})]))
      if(q.bucket==='UPCOMING')return ok(fill([upcoming]))
      if(q.bucket==='PROCESSING')return ok(fill([running]))
      if(q.cursor)return ok(fill([item('QUESTION_TASK','q-30','最早的一题',{taskId:'q-30'})]))
      if(state.partial)return ok(fill(samples.slice(1),{counts:{TODO:null,PROCESSING:null,UPCOMING:1},partialSources:['DOCUMENT']}))
      if(state.done)return ok(fill([],{counts:{TODO:0,PROCESSING:0,UPCOMING:1}}))
      return ok(fill(samples,{nextCursor:'older-page'}))
    }
    return r.fallback()
  })
  return state
}
test('M4 opens exact targets, pages records, filters classes, reads reports without generation',async({page})=>{
  const s=await setup(page)
  await page.goto('/console?courseId=5')
  const panel=region(page)
  await expect(tab(page,'教学待办')).toContainText('8')
  await expect(panel.getByRole('link',{name:/教学大纲/})).toHaveAttribute('href','/courses/5?tab=materials&documentId=d-8&documentVersion=2&sourcePage=3')
  await expect(panel.getByRole('link',{name:/学习率实验/})).toHaveAttribute('href',/projectId=6.*prepStep=2.*lessonKey=4.2.*activityId=lab/)
  await expect(panel.getByRole('link',{name:/巩固题/})).toHaveAttribute('href','/courses/5?tab=materials&taskId=q-1')
  await expect(panel.getByRole('link',{name:/期末检测/})).toHaveAttribute('href','/assessment-create/exam/3')
  await expect(panel.getByRole('link',{name:/机器学习练习/})).toHaveAttribute('href','/homework/12/submissions')
  await expect(panel).toContainText('3 份')
  await panel.getByRole('button',{name:'下一页'}).click()
  await expect(panel).toContainText('最早的一题')
  expect(s.requests.at(-1).cursor).toBe('older-page')
  await panel.getByRole('button',{name:'上一页'}).click()
  await expect(page.getByTestId('teaching-class-picker')).toHaveCount(0)
  await expect(panel.getByRole('link',{name:/机器学习练习/})).toContainText('一班')
  expect(s.requests.every(q=>!q.classId)).toBe(true)
  await expect(panel).toContainText('全课程')
  await tab(page,'处理中').click()
  await expect(panel).toContainText('32%')
  await tab(page,'近期安排').click()
  await expect(panel.getByRole('link',{name:/训练曲线小测/})).toHaveAttribute('href',/exams\?sessionId=9&courseId=5&classId=7/)
  const chat=page.getByTestId('assistant-conversation')
  await chat.getByPlaceholder('输入问题').fill('打开这门课的学情分析')
  await chat.getByRole('button',{name:'发送',exact:true}).click()
  await expect(page).toHaveURL(/grade-analysis\?courseId=5/)
  expect(s.writes).toEqual([])
  expect(s.reads.some(p=>/\/submissions|assessment-tasks|assessment-drafts/.test(p))).toBe(false)
})
test('M4 failures are visible, refreshing removes completed tasks without remounting chat',async({page})=>{
  const s=await setup(page)
  s.partial=true
  await page.goto('/console?courseId=5')
  const panel=region(page)
  await expect(panel).toContainText('暂时无法读取')
  await expect(panel).toContainText('巩固题')
  await expect(tab(page,'教学待办')).not.toContainText('0')
  const input=page.getByPlaceholder('输入问题')
  await input.fill('保留我的输入')
  s.partial=false;s.done=true
  await panel.getByRole('button',{name:'刷新任务'}).click()
  await expect(panel).toContainText('暂无待办')
  await expect(input).toHaveValue('保留我的输入')
  s.fail=true
  await panel.getByRole('button',{name:'刷新任务'}).click()
  await expect(panel.getByRole('alert')).toBeVisible()
  s.fail=false;s.done=false
  await panel.getByRole('button',{name:'刷新任务'}).click()
  await expect(panel).toContainText('机器学习练习')
  expect(s.unexpected).toEqual([])
})
test('M4 processing document becomes an actionable page issue without a class filter',async({page})=>{
  const s=await setup(page)
  let finished=false
  await page.route('**/backend/api/teacher/work-items?*',route=>{
    const q=Object.fromEntries(new URL(route.request().url()).searchParams)
    const all=q.bucket==='PROCESSING'?(finished?[]:[running]):finished?[
      item('DOCUMENT','book','实验指南.pdf',{documentId:'book',documentVersion:3,sourcePage:2},{reason:'第 2 页待修复'}),
      {...samples[4],reason:'3 份答卷待批改'},
    ]:[]
    return route.fulfill({json:{code:'200',data:fill(all,{counts:{TODO:finished?4:0,PROCESSING:finished?0:1,UPCOMING:0}})}})
  })
  await page.goto('/console?courseId=5')
  await tab(page,'处理中').click()
  await expect(region(page)).toContainText('32%')
  finished=true
  await page.getByRole('button',{name:'刷新任务'}).click()
  await expect(tab(page,'处理中')).toContainText('0')
  await tab(page,'教学待办').click()
  await expect(region(page).getByRole('link',{name:/实验指南/})).toHaveAttribute('href','/courses/5?tab=materials&documentId=book&documentVersion=3&sourcePage=2')
  await expect(page.getByRole('group',{name:'切换教学班'})).toHaveCount(0)
  await expect(page).toHaveURL(/courseId=5$/)
  await expect(region(page)).toContainText('第 2 页待修复')
  await expect(region(page)).not.toContainText('3 份答卷待批改 · 3 份')
  expect(s.writes).toEqual([])
})
test('M4 changing course drops a late response and keeps the assistant scoped',async({page})=>{
  const s=await setup(page)
  let release
  s.wait=new Promise(r=>{release=r})
  await page.goto('/console?courseId=5')
  await expect.poll(()=>s.requests.length).toBeGreaterThan(0)
  await page.getByTestId('teaching-course-picker').click()
  await page.getByRole('option',{name:'计算机网络'}).click()
  await expect(region(page)).toContainText('协议设计')
  release()
  await page.waitForTimeout(250)
  await expect(region(page)).not.toContainText('巩固题')
  await expect(page.locator('.scope-label')).toContainText('计算机网络')
  expect(s.unexpected).toEqual([])
})
test('M4 teacher schedule targets the requested session beyond the first ten',async({page})=>{
  const s=await setup(page)
  await page.route('**/backend/api/exams?*',r=>r.fulfill({json:{code:'200',data:Array.from({length:14},(_,i)=>({
    id:i+1,classId:7,teacherId:2,status:'PUBLISHED',name:'小测序号'+(i+1),startTime:'2099-01-01',endTime:'2099-01-02'}))}}))
  await page.goto('/exams?sessionId=14&courseId=5&classId=7')
  await expect(page.getByText('小测序号14',{exact:true}).first()).toBeVisible()
  await expect(page.locator('tr.work-target')).toContainText('小测序号14')
  await page.goto('/exams?sessionId=14&courseId=6&classId=7')
  await expect(page.getByText(/该场次不可用/)).toBeVisible()
  await expect(page.locator('tr.work-target')).toHaveCount(0)
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
test('M4 keeps unsent text per course in the current login only, one composer across floating and embedded views',async({page})=>{
  const s=await setup(page)
  await page.goto('/console?courseId=5')
  const input=page.getByPlaceholder('输入问题')
  await input.fill('私有备课提问')
  await page.getByRole('button',{name:'展开',exact:true}).click()
  await expect(page.locator('.agent-floating-panel').getByPlaceholder('输入问题')).toHaveValue('私有备课提问')
  await expect(input).toHaveCount(1)
  await page.getByRole('button',{name:'关闭智能助手'}).click()
  await page.getByTestId('teaching-course-picker').click()
  await page.getByRole('option',{name:'计算机网络'}).click()
  await expect(input).toHaveValue('')
  await page.getByTestId('teaching-course-picker').click()
  await page.getByRole('option',{name:'人工智能基础'}).click()
  await expect(input).toHaveValue('私有备课提问')
  for(const role of ['student','teacher']){
    await page.evaluate(async role=>{
      const {useUserStore}=await import('/src/store/user.js')
      useUserStore().setUser({userId:2,username:role,roleCode:role,token:'synthetic-m4-change'})
    },role)
    // The teacher heading identifies the selected course; the breadcrumb retains the workspace name.
    await expect(page.locator('.role-dashboard h1')).toHaveText(role==='student'?'AI 学习工作台':'人工智能基础')
    if(role==='teacher')await expect(page.locator('.breadcrumbs [aria-current=page]')).toHaveText('AI 教学工作台')
  }
  await expect(input).toHaveValue('')
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
for (const [width,theme] of [[375,'dark'],[1440,'light']])test('M4 readable workbench '+width,async({page},info)=>{
  const s=await setup(page,theme)
  await page.setViewportSize({width,height:900})
  await page.goto('/console?courseId=5')
  await expect(region(page).getByRole('link')).toHaveCount(5)
  await expect(page.getByPlaceholder('输入问题')).toBeVisible()
  await page.screenshot({path:info.outputPath('workbench.png'),fullPage:true,animations:'disabled'})
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  expect(s.unexpected).toEqual([])
})
