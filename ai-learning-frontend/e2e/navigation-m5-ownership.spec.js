import { test, expect } from '@playwright/test'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

async function ownership(page,role='admin',theme='light'){
  const unexpected=await installTeacherFixtures(page,role,theme)
  const calls=[],writes=[]
  const teacher={teacherId:14,teacherName:'陈老师'}
  const allocations=[
    {id:5,title:'人工智能基础',status:1,teacher:'授课别名',setupStage:'COMPLETED',...teacher},
    {id:6,title:'实践课程',status:0,setupStage:'BASIC',teacherId:42},
  ]
  const records=[
    {id:21,name:'课堂辨析',content:'课堂辨析',courseId:5,classId:7,status:1,teacherId:42,teacherName:'林老师'},
    {id:22,name:'数据结构',content:'数据结构',courseId:5,status:1,teacherId:43},
    {id:23,name:'未归属样例',content:'未归属样例',status:0,teacherId:null},
  ]
  await page.route('**/backend/**',route=>{
    const r=route.request(),url=new URL(r.url()),path=url.pathname.slice('/backend'.length)
    calls.push({path,query:Object.fromEntries(url.searchParams)})
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if(r.method()!=='GET'){
      writes.push([r.method(),path,r.postDataJSON()])
      if(path==='/courses/5/publication'&&r.method()==='PUT')return ok({})
      return route.abort()
    }
    if(path==='/courses')return ok({records:allocations,total:allocations.length})
    if(path==='/courses/5/publication')return ok({classes:[{id:7,className:'智能一班'},{id:8,className:'智能二班'}],classIds:[7],workflowVersion:3})
    if(path==='/api/questions')return ok({content:records,totalElements:records.length})
    if(['/api/homework-papers','/api/papers','/api/homeworks','/api/exams'].includes(path))return ok(records)
    return route.fallback()
  })
  return {unexpected,calls,writes}
}

for(const path of ['/questions','/papers','/homework-papers','/homeworks','/exams']){
  test('M5 admin reads existing ownership without opening teacher drafts '+path,async({page},info)=>{
    const s=await ownership(page,'admin',path==='/homeworks'?'dark':'light')
    if(path==='/homeworks')await page.setViewportSize({width:375,height:812})
    await page.goto(path)
    const row=page.getByRole('row').filter({hasText:'课堂辨析'})
    await expect(row).toBeVisible()
    if(path!=='/homeworks')await expect(page.getByRole('columnheader',{name:'所属教师'})).toBeVisible()
    await expect(row).toContainText('林老师')
    await expect(row).toContainText('#42')
    await expect(row).not.toContainText('陈老师')
    await expect(page.getByRole('row').filter({hasText:'数据结构'})).toContainText('#43')
    await expect(page.getByRole('row').filter({hasText:'未归属样例'})).toContainText('未关联教师')
    expect(s.calls.some(c=>c.path.includes('assessment-drafts')||c.path.includes('/users')||c.path.includes('generation-tasks'))).toBe(false)
    expect(s.writes).toEqual([])
    expect(s.unexpected).toEqual([])
    if(path==='/homeworks'){
      await expect(row.getByText('林老师')).toBeInViewport({ratio:1})
      await expect(row.getByText('#42')).toBeInViewport({ratio:1})
      const owner=await row.getByText('#42').boundingBox()
      const action=await row.getByRole('button',{name:'操作'}).boundingBox()
      expect(owner.x+owner.width).toBeLessThan(action.x)
      expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
    }
    if(path==='/questions'||path==='/homeworks')await page.screenshot({path:info.outputPath('owners.png'),animations:'disabled'})
  })
}

test('M5 course list includes ongoing setup but only allows administrative publication updates',async({page},info)=>{
  const s=await ownership(page)
  await page.goto('/courses')
  const draft=page.getByRole('row').filter({hasText:'实践课程'})
  await expect(draft).toContainText('创建中')
  expect(s.calls.find(c=>c.path==='/courses').query.box).toBe('all')
  const row=page.getByRole('row').filter({hasText:'人工智能基础'})
  await expect(row).toContainText('陈老师')
  await expect(row).toContainText('#14')
  await expect(row).not.toContainText('授课别名')
  await expect(page.getByRole('button',{name:/继续编辑|课程详情|新建课程|草稿箱/})).toHaveCount(0)
  await page.screenshot({path:info.outputPath('courses.png'),animations:'disabled'})
  await row.getByRole('button',{name:'调整教学班'}).click()
  const dialog=page.getByRole('dialog',{name:'调整教学班'})
  await expect(dialog.getByRole('checkbox',{name:'选择智能一班'})).toBeChecked()
  expect(s.writes).toEqual([])
  await dialog.getByRole('row').filter({hasText:'智能二班'}).locator('.el-checkbox__inner').click()
  await expect(dialog.getByRole('checkbox',{name:'选择智能二班'})).toBeChecked()
  await dialog.getByRole('button',{name:'保存开放范围'}).click()
  await expect(dialog).not.toBeVisible()
  expect(s.writes).toEqual([['PUT','/courses/5/publication',{classIds:[7,8],workflowVersion:3}]])
  expect(s.unexpected).toEqual([])
})

test('M5 teachers retain the original course scope and question actions without ownership columns',async({page})=>{
  const s=await ownership(page,'teacher')
  await page.goto('/courses')
  await expect(page.getByText('人工智能基础',{exact:true})).toBeVisible()
  expect(s.calls.find(c=>c.path==='/courses').query.box).toBe('completed')
  await expect(page.getByRole('columnheader',{name:'所属教师'})).toHaveCount(0)
  await page.goto('/questions')
  await expect(page.getByRole('row').filter({hasText:'课堂辨析'})).toBeVisible()
  await expect(page.getByRole('button',{name:'AI 出题'})).toBeVisible()
  await expect(page.getByRole('columnheader',{name:'所属教师'})).toHaveCount(0)
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
