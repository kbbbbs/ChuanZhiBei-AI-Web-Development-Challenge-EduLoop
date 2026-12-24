import {test,expect} from './fixtures/navigation.js'
import {installTeacherFixtures} from './helpers/teacher-route-fixtures.js'

async function setup(page) {
  const unexpected = await installTeacherFixtures(page,'teacher','light',true)
  const reads = []
  const periods = [{id:'p2',pointerVersion:2},{id:'p1',pointerVersion:1,closedAt:'2026-10-20'}]
  const learners = Array.from({length:8},(_,i)=>({studentId:42+i,displayName:'学生 '+(i+1)}))
  const base = {lessonId:11,lessonReleaseId:'lesson-0001',activityVersion:1,lessonTitle:'学习率与收敛',participants:1,
    completed:1,participationRate:1/8,completionRate:1/8}
  const prediction = {...base,activityId:'prediction',title:'先做预测',attempts:2,answered:1,firstCorrectRate:0,
    latestCorrectRate:1,firstMistakes:[{label:'变号一定会发散',count:1,corrected:1}]}
  await page.route('**/backend/**',route=>{
    const req=route.request(), u=new URL(req.url()), path=u.pathname.slice('/backend'.length)
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if (req.method()!=='GET') return route.fallback()
    if(path==='/teaching-classes')return ok({total:1,records:[{id:7,teacherId:2,courseId:5,courseOpen:true,status:1,className:'一班'}]})
    if(path==='/class-students/class/7')return ok(learners)
    if(path==='/api/exams'||path==='/api/homeworks')return ok([{classId:7},{classId:7}])
    if(path==='/courses/5/r19/classes/7/analytics'){
      const history=u.searchParams.get('periodId')==='p1'
      return ok({periods,learners,periodId:history?'p1':'p2',rosterSize:history?6:8,activities:history?[]:
        [prediction,{...base,activityId:'experiment',title:'两步实验',attempts:null}]})
    }
    if(path==='/courses/5/r19/classes/7/attempts'){
      reads.push(Object.fromEntries(u.searchParams))
      const rows=[true,false].map((correct,i)=>({...prediction,studentId:42,sequence:2-i,correct,
        answer:correct?'不能，还要观察损失变化':'变号一定会发散',acceptedAt:'2026-12-02T12:00:00Z'}))
      return ok({attempts:u.searchParams.get('studentId')==='43'?[]:rows})
    }
    return route.fallback()
  })
  return {unexpected, reads}
}

for(const width of [1440,375])test('M84 班级学情展示人数和改错，按班级期间筛选明细 '+width,async({page},info)=>{
  await page.setViewportSize({width,height:920})
  const {unexpected,reads}=await setup(page)
  await page.goto('/teaching-classes/7?courseId=5')
  const report=page.getByRole('region',{name:'互动课件班级学情'})
  await expect(report).toContainText('8 人中 1 人作答，重答后改对了')
  await expect(report).toContainText('7 人尚未作答')
  const prediction=report.getByRole('row').filter({hasText:'先做预测'})
  for(const text of ['1/8','0/1','1/1','2 次']) await expect(prediction).toContainText(text)
  await expect(report.getByRole('row').filter({hasText:'两步实验'})).toContainText('—')
  await expect(report.getByRole('link',{name:'查看教学内容'})).toHaveAttribute('href',/tab=content.*lessonId=11/)
  await expect(report).toContainText('变号一定会发散')
  await expect.poll(()=>page.locator('html,main,.class-workspace,.analytics').evaluateAll(nodes=>
    nodes.filter(n=>n.scrollWidth>n.clientWidth+1).map(n=>n.className||n.tagName))).toEqual([])
  await page.screenshot({path:info.outputPath('summary.png'),animations:'disabled'})
  await report.getByRole('button',{name:'查看作答明细'}).click()
  const details=report.getByRole('region',{name:'个人作答明细'})
  await expect(details.locator('.attempts li')).toHaveCount(2)
  await expect(details.locator('.attempts li').first()).toContainText('最近')
  await expect(details.locator('.attempts li').last()).toContainText('首次')
  await details.locator('select').selectOption('43')
  await expect(details).toContainText('暂无作答记录')
  expect(reads.at(-1)).toMatchObject({periodId:'p2',studentId:'43',lessonReleaseId:'lesson-0001',activityId:'prediction',activityVersion:'1'})
  await report.getByLabel('发布期间',{exact:true}).selectOption('p1')
  await expect(report).toContainText('该历史期间暂无互动课件')
  await expect(report).not.toContainText('7 人尚未作答')
  await expect(details).toHaveCount(0)
  expect(unexpected).toEqual([])
})
