import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

async function student(page) {
  const unexpected = await installRouteFixtures(page,'student','light',{dashboard:true})
  const state = {writes:[], submitted:false}
  const open = {id:21,classId:7,startTime:'2020-01-01',endTime:'2099-01-01',durationMinutes:60,status:'PUBLISHED'}
  await page.route('**/backend/**',route=>{
    const req = route.request(), path = new URL(req.url()).pathname.replace(/^\/backend/,'')
    const ok = data => route.fulfill({json:{code:'200',data}})
    if (req.method()!=='GET') state.writes.push(path)
    if (path==='/class-students/student/2') return ok([{classId:7,status:1},{classId:8,status:0}])
    if (path==='/api/exams') return ok([
      {...open,name:'进行中小测'},
      {...open,id:22,name:'其他班小测',classId:8},
      {...open,id:23,name:'已截止小测',endTime:'2021-01-01'},
      {...open,id:24,name:'下一周小测',startTime:'2098-01-01'},
      {...open,id:25,name:'个人限时已到'},
    ])
    if(path==='/api/homeworks') return ok([{...open,name:'课后练习'}])
    if(path==='/api/submissions') return ok([
      {id:88,examId:21,studentId:2,startedAt:new Date().toISOString(),status:state.submitted?'PENDING_MANUAL_REVIEW':'IN_PROGRESS'},
      {id:89,examId:25,studentId:2,startedAt:'2025-01-01',status:'IN_PROGRESS'},
    ])
    return route.fallback()
  })
  return {state,unexpected}
}

test('M3 student opens the selected exam without starting a timer, then submission removes the reminder',async({page},info)=>{
  const {state,unexpected}=await student(page)
  await page.goto('/console')
  const tasks=page.getByRole('region',{name:'学习待办'})
  const reminder=tasks.getByRole('article').filter({hasText:'进行中小测'})
  await expect(reminder).toHaveCount(1)
  await expect(reminder).toContainText('作答中')
  await expect(reminder).toContainText('测试班级')
  await expect(tasks).not.toContainText(/已截止小测|其他班小测|个人限时已到/)
  await reminder.getByRole('button',{name:'查看安排',exact:true}).click()
  await expect(page).toHaveURL(/my-exams\?sessionId=21&classId=7/)
  const details=page.getByRole('region',{name:'考试安排'})
  await expect(details).toContainText('进行中小测')
  await expect(details).toContainText('测试班级')
  await expect(details.getByRole('button',{name:'继续作答'})).toBeEnabled()
  await expect(details).toContainText('沿用原计时')
  expect(state.writes).toEqual([])
  await expect(page.getByRole('region',{name:'考试列表'})).not.toContainText(/其他班小测|已截止小测|个人限时已到/)
  await page.screenshot({path:info.outputPath('session.png'),animations:'disabled'})
  state.submitted=true
  await page.reload()
  await expect(page.getByText(/已提交，.*批改/)).toBeVisible()
  await page.goto('/console')
  await expect(tasks).toContainText('下一周小测')
  await expect(tasks).not.toContainText('进行中小测')
  await expect(tasks).toContainText('课后练习')
  expect(state.writes).toEqual([])
  expect(unexpected).toEqual([])
})

test('M3 student cross-class reminder cannot pick up another session. Homework and exam with the same id stay separate',async({page},info)=>{
  const {state,unexpected}=await student(page)
  await page.setViewportSize({width:375,height:812})
  await page.goto('/my-exams?sessionId=21&classId=8')
  await expect(page.getByText('该安排不可用，请核对教学班或刷新列表。')).toBeVisible()
  await expect(page.getByRole('region',{name:'考试安排'})).toHaveCount(0)
  await page.goto('/my-exams?sessionId=24&classId=7')
  await expect(page.getByRole('region',{name:'考试安排'}).getByRole('button')).toBeDisabled()
  await page.goto('/my-homeworks?sessionId=21&classId=7')
  const details = page.getByRole('region',{name:'作业安排'})
  await expect(details).toContainText('课后练习')
  await expect(details).not.toContainText('点击开始后计时')
  await expect(details).toContainText('请在截止时间前提交')
  await expect(details).toContainText('开始后限时 60 分钟')
  await expect(details).toContainText('测试班级')
  await page.screenshot({path:info.outputPath('mobile.png'),animations:'disabled'})
  await expect(details.getByRole('button',{name:'开始作业'})).toBeEnabled()
  expect(await page.evaluate(()=>document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  expect(state.writes).toEqual([])
  expect(unexpected).toEqual([])
})

test('M3 teacher sees exactly one grading link per kind and session, scoped to the current course',async({page},info)=>{
  const unexpected=await installRouteFixtures(page,'teacher','light',{dashboard:true})
  const requests=[]
  await page.route('**/backend/api/teacher/work-items*',route=>{
    const url=new URL(route.request().url())
    requests.push(url.searchParams.get('courseId'))
    const items=['EXAM','HOMEWORK'].map((kind,index)=>({
      kind:kind+'_GRADING',key:kind+':21',objectId:'21',target:{sessionId:21},title:index?'作业一':'考试一',
      courseId:5,classId:7,className:'一班',courseTitle:'人工智能基础',count:index+1,
    }))
    return route.fulfill({json:{code:'200',data:{items,counts:{TODO:3,PROCESSING:0,UPCOMING:0},partialSources:[]}}})
  })
  await page.goto('/console?courseId=5')
  const panel=page.getByRole('region',{name:'教学任务'})
  await expect(panel.getByRole('link')).toHaveCount(2)
  await expect(panel.getByRole('link',{name:/考试一/})).toHaveAttribute('href',/\/exams\/21\/grading$/)
  await expect(panel.getByRole('link',{name:/作业一/})).toHaveAttribute('href',/\/homework\/21\/submissions$/)
  await expect(panel).toContainText('3 份')
  expect(requests.at(-1)).toBe('5')
  await panel.screenshot({path:info.outputPath('grading.png'),animations:'disabled'})
  expect(unexpected).toEqual([])
})
