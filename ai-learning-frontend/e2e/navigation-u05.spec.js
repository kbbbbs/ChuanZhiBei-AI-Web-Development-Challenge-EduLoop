import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

const button = (root, name) => root.getByRole('button', { name, exact: true })
const checkWidth = page => expect.poll(() => page.evaluate(() =>
  [...document.querySelectorAll('html,main,.el-dialog,.el-overlay-dialog,.workspace-page')]
    .filter(el => el.scrollWidth > el.clientWidth + 1).map(el => el.className || el.tagName))).toEqual([])

for (const homework of [false,true]) {
  test('U05 '+(homework?'作业':'考试')+'批改保留未保存的批注并拦截锁定和未交答卷', async({page}) => {
    const unexpected = await installTeacherFixtures(page,'teacher','dark',true)
    await page.setViewportSize({width:375,height:812})
    const base=homework?'/api/homework-submissions':'/api/submissions'
    const writes=[]
    const owner=homework?{homeworkId:11}:{examId:21}
    const submitted={id:65,studentId:42,status:'PENDING_MANUAL_REVIEW',objectiveScore:3,...owner}
    await page.route('**/backend/**', route => {
      const req=route.request(), path=new URL(req.url()).pathname.replace('/backend','')
      const ok=data=>route.fulfill({json:{code:'200',data}})
      if (path===base) return ok([writes.length ? {...submitted,status:'GRADED',subjectiveScore:4,totalScore:7}:submitted,
        {...submitted,id:66,studentId:43,status:'IN_PROGRESS'}, ...homework?[]:[{...submitted,id:67,studentId:44,cheated:true}]])
      if (path.startsWith('/users/')) return ok({nickname:'学生'+path.split('/').at(-1)})
      if (path===base+'/65/grading') return ok({...submitted,answers:[{id:7,questionType:'SHORT_ANSWER',
        questionContent:'写出定义',answerContent:'a'.repeat(200),maxScore:5}]})
      if (path===base+'/65/grade-subjective') {writes.push(req.postDataJSON());return ok({})}
      return route.fallback()
    })
    await page.goto(homework?'/homework/11/submissions':'/exams/21/grading')
    await expect(page.getByRole('row').filter({hasText:'学生43'})).toContainText('未提交')
    if (homework) await expect(page.locator('main')).not.toContainText('切屏')
    else await expect(button(page,'已锁定')).toBeDisabled()
    await button(page,'批改').click()
    const dialog=page.getByRole('dialog',{name:'批改主观题'})
    await dialog.getByRole('textbox').fill('还差一步')
    await dialog.getByRole('spinbutton').fill('4')
    await checkWidth(page)
    await button(dialog,'取消').click()
    await button(page,'继续批改').click({timeout:3500})
    await expect(dialog.getByRole('textbox')).toHaveValue('还差一步')
    expect(writes).toEqual([])
    await button(dialog,'提交批改').click()
    await expect(page.getByRole('row').filter({hasText:'学生42'})).toContainText('已批改')
    expect(writes.map(r=>r.grades)).toEqual([[{submissionAnswerId:7,score:4,comment:'还差一步'}]])
    expect(unexpected).toEqual([])
  })
}

test('U05 成绩明细按需展开，缺席记录无原卷，窄屏可以看长答案', async({page})=>{
  const unexpected=await installTeacherFixtures(page,'teacher','dark',true)
  await page.setViewportSize({width:375,height:812})
  const ok=(route,data)=>route.fulfill({json:{code:'200',data}})
  await page.route('**/backend/api/exams/21/results',route=>ok(route,{examName:'基础测试',fullScore:100,
    studentScores:[{studentId:42,studentName:'甲同学',submissionId:67,totalScore:90,submissionStatus:'GRADED'},
      {studentId:43,studentName:'乙同学',absent:true}]}))
  await page.route('**/backend/api/submissions/67/grading',route=>ok(route,{examId:21,studentId:42,answers:[
    {id:5,questionContent:'这道题',answerContent:'a'.repeat(300),score:5,maxScore:5}]}))
  await page.goto('/exams/21/results')
  await expect(page.getByRole('region',{name:'考试统计'})).toContainText('2 人')
  await expect(page.getByRole('row').filter({hasText:'甲同学'})).not.toBeVisible()
  await page.getByText('学生成绩明细',{exact:false}).click()
  await expect(button(page.getByRole('row').filter({hasText:'乙同学'}),'详情')).toBeDisabled()
  await button(page.getByRole('row').filter({hasText:'甲同学'}),'详情').click()
  await expect(page.getByRole('dialog')).toContainText('这道题')
  await checkWidth(page)
  expect(unexpected).toEqual([])
})

test('U05 作业按需核对提交人数，考试结束确认包含班级和考试，取消无写入',async({page})=>{
  const unexpected=await installTeacherFixtures(page,'teacher','light',true)
  const writes=[], reads=[]
  await page.route('**/backend/**', route => {
    const req=route.request(), url=new URL(req.url()), path=url.pathname.replace('/backend','')
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if(req.method()!=='GET'){writes.push(path);return ok({})}
    if(path==='/teaching-classes')return ok({records:[{id:7,courseId:5,teacherId:2,status:1,className:'一班'}],total:1})
    if(path==='/api/assessment-drafts')return ok([])
    if(path==='/api/homeworks'||path==='/api/exams')return ok([{id:21,name:'期中练习',classId:7,
      startTime:'2020-01-01T12:00',endTime:'2099-01-01T12:00',status:'PUBLISHED'}])
    if(path==='/api/homework-submissions'){
      reads.push(url.searchParams.get('homeworkId'))
      return ok([{studentId:3,status:'GRADED'},{studentId:4,status:'IN_PROGRESS'},{studentId:5,status:'SUBMITTED'}])
    }
    return route.fallback()
  })
  await page.goto('/teaching-classes/7?courseId=5&tab=homeworks')
  await button(page,'查看人数').click({timeout:4000})
  await expect(page.getByRole('row').filter({hasText:'期中练习'})).toContainText('2 人')
  expect(reads).toEqual(['21'])
  await page.getByRole('link',{name:'考试管理',exact:true}).click()
  await button(page,'提前结束').click()
  const box=page.getByRole('dialog')
  await expect(box).toContainText('一班')
  await expect(box).toContainText('期中练习')
  await button(box,'取消').click()
  expect(writes).toEqual([])
  expect(unexpected).toEqual([])
})

test('U05 按日期查看报告不生成，核对范围和导出锁定所选报告，异常编号可退出',async({page},info)=>{
  const unexpected=await installTeacherFixtures(page,'teacher','dark',true)
  await page.setViewportSize({width:375,height:812})
  const writes=[],downloads=[]
  const reports=['a','b'].map((id,n)=>({id,courseId:5,courseTitle:'期中回顾',status:'SUCCESS',
    content:'第'+(n+1)+'次报告',createdAt:'2026-12-1'+(2-n)+'T16:00:00',templateId:'default',targetWords:1000,
    snapshot:{courseId:5,classes:[{id:7,name:'一班'},{id:8,name:'二班'}],assessments:[]}}))
  await page.route('**/backend/api/learning-analysis/**',route=>{
    const req=route.request(), path=new URL(req.url()).pathname.split('/learning-analysis/')[1]
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if (req.method()!=='GET') {writes.push(path);return route.abort()}
    if (path==='templates')return ok([{id:'default',name:'标准模板'}])
    if (path==='reports')return ok(reports)
    if (path.endsWith('/csv')) {downloads.push(path);return route.fulfill({body:'mock',contentType:'text/csv'})}
    return ok(reports.find(row=>path==='reports/'+row.id)||null)
  })
  await page.goto('/grade-analysis?courseId=5')
  await expect(page.locator('.report-body')).toHaveText('第1次报告')
  await page.getByLabel('报告生成日期').fill('2026-12-11')
  await button(page,'查看').click()
  await expect(page.locator('.report-body')).toHaveText('第2次报告')
  await page.getByLabel('答卷教学班').selectOption('8')
  await button(page,'导出 CSV').click()
  await expect.poll(()=>downloads).toEqual(['reports/b/csv'])
  await checkWidth(page)
  await page.screenshot({path:info.outputPath('report.png')})
  await button(page,'核对历史答卷').click()
  await expect(page.getByLabel('报告教学班')).toHaveValue('8')
  await page.getByRole('link',{name:'返回原报告'}).click()
  await expect(page.locator('.report-body')).toHaveText('第2次报告')
  await page.goto('/grade-analysis/reports/invalid/data?courseId=5')
  await expect(page.locator('main')).toContainText('报告不可用')
  await expect(page.getByRole('link',{name:'返回学情分析'})).toBeVisible()
  expect(writes).toEqual([])
  expect(unexpected).toEqual([])
})

test('U05 无效课程不能发布，重新选择有效课程后可进入教学班',async({page},info)=>{
  const unexpected=await installTeacherFixtures(page,'teacher','dark',true)
  await page.setViewportSize({width:375,height:812})
  await page.goto('/teaching-classes?courseId=999&projectId=12')
  await expect(page.locator('main')).toContainText('课程不可用')
  await page.getByRole('combobox',{name:'课程',exact:true}).press('Enter')
  await page.getByRole('option',{name:'浏览器测试课程'}).click()
  await expect(page.getByRole('row').filter({hasText:'验收教学班'})).toBeVisible({timeout:2500})
  await expect(page).toHaveURL(u=>u.searchParams.get('courseId')==='5'&&!u.searchParams.has('projectId'))
  await checkWidth(page)
  await page.screenshot({path:info.outputPath('classes.png')})
  await button(page,'验收教学班 的操作').click()
  await expect(button(page,'进入班级')).toBeVisible()
  await expect(button(page,'预览草稿')).toHaveCount(0)
  expect(unexpected).toEqual([])
})
