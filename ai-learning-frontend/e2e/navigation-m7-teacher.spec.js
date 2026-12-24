import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

for (const width of [1440,375]) test('M7 compare submitted counts and open only a chosen class at '+width,async({page})=>{
  await page.setViewportSize({width,height:900})
  const unexpected=await installRouteFixtures(page,'teacher',width===375?'dark':'light',{dashboard:true})
  const course={id:5,title:'人工智能基础',teacherId:2}
  const report={id:'ready',status:'SUCCESS',courseId:5,courseTitle:course.title,content:'报告正文',snapshot:{courseId:5,
    classes:[{id:7,name:'一班',homework:{submittedCount:3,expectedCount:4},exam:{gradedCount:2,averageScore:0}},
      {id:8,name:'二班',homework:{submittedCount:0,expectedCount:0},exam:{averageScore:null}},
      {id:9,name:'三班'}],
    assessments:[7,8].map(id=>({classId:id,className:id===7?'一班':'二班',id,type:'EXAM',title:'期中考',students:[
      {studentId:id+10,studentName:'匿名同学',status:'GRADED'}]}))}}
  const forbidden=[]
  await page.route('**/backend/**',route=>{
    const req=route.request()
    const path=new URL(req.url()).pathname.replace('/backend','')
    if(req.method()!=='GET'||path.endsWith('/answer')){forbidden.push(path);return route.abort()}
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if(path==='/courses')return ok({records:[course],total:1})
    if(path==='/api/learning-analysis/templates')return ok([{id:'default',name:'标准模板'}])
    if(path==='/api/learning-analysis/reports')return ok([report])
    if(path.endsWith('/reports/ready'))return ok(report)
    return route.fallback()
  })
  await page.goto('/grade-analysis?courseId=5&reportId=ready')
  await expect(page.locator('.report-body')).toHaveText('报告正文')
  const compare=page.getByRole('region',{name:'教学班对比'})
  const rows=compare.locator('article')
  await expect(rows).toHaveCount(3,{timeout:4500})
  await expect(rows.nth(0)).toContainText('3 / 4')
  await expect(rows.nth(0)).toContainText('0 分')
  await expect(rows.nth(1)).toContainText('暂无成绩')
  await expect(rows.nth(1)).not.toContainText('0 / 0')
  await expect(rows.nth(2).getByRole('button')).toHaveCount(0)
  expect(await compare.evaluate(e=>e.scrollWidth<=e.clientWidth+1)).toBe(true)
  await rows.first().getByRole('button',{name:'核对一班答卷'}).click()
  const panel=page.getByRole('region',{name:'核对历史答卷'})
  await expect(panel).toContainText('一班 · 考试 · 期中考')
  await page.getByRole('link',{name:'返回原报告'}).click()
  await expect(panel).toBeHidden()
  await rows.nth(1).getByRole('button').click()
  await expect(panel).toContainText('二班 · 考试 · 期中考')
  expect(forbidden).toEqual([])
  expect(unexpected).toEqual([])
})

test('M7 empty inbox reports only current class scope and never replaces partial warnings',async({page})=>{
  const unexpected=await installRouteFixtures(page,'teacher','light',{dashboard:true})
  await page.route('**/backend/api/teacher/work-items*',route=>route.fulfill({json:{code:'200',data:{
    items:[],partialSources:[],counts:{TODO:0,PROCESSING:0,UPCOMING:0}}}}))
  await page.route('**/backend/teaching-classes*',route=>route.fulfill({json:{code:'200',data:{
    records:[{id:7,teacherId:2,courseId:5,className:'测试班级',courseOpen:true,status:1}],total:1}}}))
  await page.goto('/console?courseId=5')
  const panel=page.getByRole('region',{name:'当前教学范围概览'})
  await expect(page.getByText('暂无待办',{exact:true})).toBeVisible()
  await expect(panel).toContainText('教学班 1',{timeout:3800})
  await expect(panel).toContainText('已开放 1')
  await expect(page.getByRole('group',{name:'切换教学班'})).toHaveCount(0)
  await expect(panel).not.toContainText('测试班级')
  await page.route('**/backend/api/teacher/work-items*',route=>route.fulfill({json:{code:'200',data:{
    items:[],partialSources:['MATERIAL'],counts:{TODO:0,PROCESSING:0,UPCOMING:0}}}}))
  await page.reload()
  await expect(page.getByText('其余来源暂无任务')).toBeVisible()
  await expect(panel).toHaveCount(0)
  expect(unexpected).toEqual([])
})
