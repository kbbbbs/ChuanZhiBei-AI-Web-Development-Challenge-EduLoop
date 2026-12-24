import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

const course = { id: 5, title: '人工智能基础', teacherId: 2 }
const report = {
  id: 'completed', courseId: 5, courseTitle: course.title, createdAt: '2026-11-18 10:00:00',
  status: 'SUCCESS', content: '需要再核对一次客观数据。', templateId: 'default', targetWords: 1000,
  snapshot: { courseId: 5, classes: [], assessments: [
    { id: 8, type: 'EXAM', className: '一班', title: '阶段考试', students: [
      {studentId: 18, studentName: '匿名甲',status: 'GRADED'},
      {studentId: 19, studentName: '匿名乙',status: 'NOT_STARTED'},
    ] },
  ] },
}
async function fixture(page, empty = false) {
  const writes = []
  const reads = []
  const unexpected = await installRouteFixtures(page, 'teacher', 'light', {dashboard:true})
  await page.route('**/backend/**', route => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.replace('/backend', '')
    if (request.method() !== 'GET') {
      writes.push(path)
      return route.abort()
    }
    reads.push(url)
    const ok = data => route.fulfill({json:{code:'200',data}})
    if (path==='/courses') return ok({records:[course,{id:6,title:'机器学习',teacherId:2}], total:2})
    if (path==='/api/learning-analysis/templates') return ok([{id:'default', name:'标准模板'}])
    if (path==='/api/learning-analysis/reports') return ok(empty || url.searchParams.get('courseId')==='6'?[]:[
      {id:'pending',courseId:5,status:'QUEUED'}, {...report,snapshot:null},
    ])
    if(path.endsWith('/reports/completed')) return ok(report)
    if(path.endsWith('/reports/completed/answer')) return ok({
      studentId:18,examId:8,status:'GRADED',
      answers:[{questionContent:'判断是否收敛',answerContent:'变号一定发散',comment:'请比较损失',score:4,maxScore:10}],
    })
    return route.fallback()
  })
  return {writes,reads,unexpected}
}

for (const entry of ['console','knowledge-base']) test('M2 '+entry+' assistant opens a completed report and an authorized answer without writing',async({page})=>{
  const {writes,reads,unexpected}=await fixture(page)
  await page.goto('/'+entry+'?courseId=5')
  if(entry==='console'){
    await page.getByRole('button',{name:'查看已有报告',exact:true}).waitFor()
    await page.locator('.app-topbar').getByRole('button',{name:'打开智能助手'}).click()
  }
  await expect(page.locator('.scope-label').first()).toContainText('人工智能基础')
  const input=page.getByPlaceholder('输入问题')
  await input.fill('打开这门课的学情分析')
  await page.getByRole('button',{name:'发送',exact:true}).click()
  await expect(page).toHaveURL(/grade-analysis\?courseId=5/)
  await expect(page.locator('.report-body')).toHaveText(report.content)
  expect(reads.some(url=>url.pathname.endsWith('/answer'))).toBe(false)
  await page.getByRole('button',{name:'核对历史答卷'}).click()
  const panel=page.getByRole('region',{name:'核对历史答卷'})
  await expect(panel).toContainText('匿名甲')
  await expect(panel).not.toContainText('匿名乙')
  await panel.getByRole('button',{name:'查看答卷'}).click()
  await expect(panel).toContainText('变号一定发散')
  await expect(panel).toContainText('请比较损失')
  expect(Object.fromEntries(reads.find(url=>url.pathname.endsWith('/answer')).searchParams))
    .toEqual({courseId:'5',assessmentId:'8',studentId:'18',type:'EXAM'})
  expect(writes).toEqual([])
  expect(unexpected).toEqual([])
})

test('M2 report button offers explicit generation if course has no history',async({page})=>{
  const {writes,unexpected}=await fixture(page,true)
  await page.goto('/console?courseId=5')
  await page.getByRole('button',{name:'查看已有报告'}).click()
  await expect(page.locator('main')).toContainText('该课程暂无历史报告')
  await expect(page.getByRole('button',{name:'一键生成学情报告'})).toBeEnabled()
  expect(writes).toEqual([])
  expect(unexpected).toEqual([])
})

test('M2 mobile report review follows the selected class and explains missing answers',async({page})=>{
  const {writes,unexpected}=await fixture(page)
  await page.setViewportSize({width:375,height:810})
  await page.route('**/backend/teaching-classes?*',route=>route.fulfill({json:{code:'200',data:{
    records:[{id:7,courseId:5,teacherId:2,className:'一班'},{id:9,courseId:5,teacherId:2,className:'二班'}],total:2,
  }}}))
  const entry=report.snapshot.assessments[0]
  await page.route('**/backend/api/learning-analysis/reports/completed?*',route=>route.fulfill({json:{code:'200',
    data:{...report,snapshot:{...report.snapshot,assessments:[
      {...entry,classId:7},{...entry,id:9,classId:9,className:'二班',students:[{studentId:28,studentName:'匿名丙',status:'GRADED'}]},
    ]}},
  }}))
  await page.route('**/backend/api/learning-analysis/reports/completed/answer?*',route=>route.fulfill({
    json:{code:'200',data:{studentId:18,examId:8,status:'GRADED',answers:[]}},
  }))
  await page.goto('/grade-analysis?courseId=5&classId=7')
  await page.getByRole('button',{name:'核对历史答卷'}).click()
  const dialog=page.getByRole('region',{name:'核对历史答卷'})
  await expect(dialog).toContainText('一班')
  await expect(dialog).toContainText('匿名甲')
  await dialog.getByRole('button',{name:'查看答卷'}).click()
  await expect(dialog).toContainText('未找到逐题作答')
  expect(await dialog.evaluate(el=>el.scrollWidth<=el.clientWidth+1)).toBeTruthy()
  expect(writes).toEqual([])
  expect(unexpected).toEqual([])
})

test('M2 late report cannot replace the current course',async({page})=>{
  const {writes}=await fixture(page)
  let release
  const hold = new Promise(resolve => { release=resolve })
  await page.route('**/backend/api/learning-analysis/reports/completed*',async route=>{
    await hold
    await route.fulfill({json:{code:'200',data:report}})
  })
  const open=page.waitForRequest('**/backend/api/learning-analysis/reports/completed*')
  await page.goto('/grade-analysis?courseId=5&reportId=completed')
  await open
  await page.locator('.report-form').getByRole('combobox',{name:'课程',exact:true}).press('Enter')
  await page.getByRole('option',{name:'机器学习'}).click()
  const late=page.waitForResponse('**/backend/api/learning-analysis/reports/completed*')
  release()
  await late
  await expect(page).toHaveURL(/grade-analysis\?courseId=6$/)
  await expect(page.locator('.report-form')).toContainText('机器学习')
  await expect(page.locator('main')).not.toContainText(report.content)
  expect(writes).toEqual([])
})
