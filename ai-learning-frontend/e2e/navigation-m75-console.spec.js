import {test,expect} from './fixtures/navigation.js'
import {installTeacherFixtures} from './helpers/teacher-route-fixtures.js'

async function setup(page) {
  const unexpected=await installTeacherFixtures(page,'teacher','light',true)
  const calls=[], writes=[]
  let students=[{id:31,studentId:42,studentName:'验收学生',status:1,classId:7}]
  await page.route('**/backend/**',async route=>{
    const req=route.request(),u=new URL(req.url()),path=u.pathname.slice('/backend'.length)
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if(path==='/teaching-classes')return ok({total:2,records:[7,8].map(id=>({id,teacherId:2,courseId:5,courseOpen:true,status:1,className:id===7?'一班':'二班'}))})
    if(path==='/api/teacher/work-items'){
      calls.push(Object.fromEntries(u.searchParams))
      return ok({counts:{TODO:2,PROCESSING:0,UPCOMING:0},items:[7,8].map(classId=>({
        kind:'HOMEWORK_GRADING',objectId:String(classId),key:'g'+classId,title:'批改任务'+classId,count:2,
        courseId:5,classId,className:classId===7?'一班':'二班',target:{sessionId:classId}
      }))})
    }
    if(path==='/class-students/class/7')return ok(students)
    if(path==='/class-students/class/8')return ok([])
    if(path.endsWith('/analytics'))return ok({periods:[],activities:[],rosterSize:students.length})
    if(path==='/api/exams'||path==='/api/homeworks')return ok([{id:1,classId:7},{id:2,classId:8}])
    if(path==='/users')return ok({records:[{id:42,username:'member',nickname:'验收学生'},{id:45,username:'candidate',nickname:'新增同学'}],total:2})
    if(path==='/class-students/class/7/students/45' && req.method()==='POST'){
      writes.push('add');students.push({id:35,classId:7,studentId:45,studentName:'新增同学',status:1})
      return ok(null)
    }
    if(path==='/class-students/class/7/students/45'&&req.method()==='DELETE'&&u.searchParams.get('membershipId')==='35'){
      writes.push('remove');students=students.slice(0,1);return ok(null)
    }
    return route.fallback()
  })
  return {unexpected,calls,writes}
}

test('M75 console removes stale class filters and keeps class labels on tasks',async({page})=>{
  const {calls,unexpected}=await setup(page)
  await page.addInitScript(()=>sessionStorage.setItem('eduloop:teaching-context:teacher:2',JSON.stringify({courseId:5,classId:7})))
  for(const suffix of ['?courseId=5&classId=7&keep=yes','']){
    await page.goto('/console'+suffix)
    await expect(page.getByText('批改任务8',{exact:true})).toBeVisible()
    await expect(page.getByRole('region',{name:'教学任务'})).toContainText('一班')
    await expect(page.getByRole('region',{name:'教学任务'})).toContainText('二班')
    await expect(page.getByTestId('teaching-class-picker')).toHaveCount(0)
    await expect(page.getByRole('group',{name:'切换教学班'})).toHaveCount(0)
    expect(new URL(page.url()).searchParams.has('classId')).toBe(false)
    if(suffix)expect(new URL(page.url()).searchParams.get('keep')).toBe('yes')
    expect(await page.evaluate(()=>JSON.parse(sessionStorage.getItem('eduloop:teaching-context:teacher:2')).classId)).toBeNull()
  }
  expect(calls.length).toBeGreaterThan(1)
  expect(calls.every(q=>q.courseId==='5'&&!q.classId)).toBe(true)
  await page.getByRole('link',{name:'进入教学班',exact:true}).click()
  await expect(page).toHaveURL(/teaching-classes\?courseId=5$/)
  await expect(page.getByRole('button',{name:'进入班级'})).toHaveCount(2)
  expect(unexpected).toEqual([])
})

for(const width of [1440,375])test('M75 overview embeds analytics; roster adds and removes only a selected student '+width,async({page})=>{
  await page.setViewportSize({width,height:900})
  const {unexpected,writes}=await setup(page)
  await page.goto('/teaching-classes/7?courseId=5')
  await expect(page.getByRole('region',{name:'互动课件班级学情'})).toBeVisible()
  const overview=page.getByRole('region',{name:'班级概览',exact:true})
  await expect(overview).toContainText('在班学生')
  await expect(overview.getByText('1',{exact:true})).toHaveCount(3)
  const nav=page.getByRole('navigation',{name:'本班教学管理'})
  await expect(nav.getByText('班级学情')).toHaveCount(0)
  await nav.getByText('学生名单').click()
  const panel=page.getByRole('region',{name:'学生名单'})
  await expect(panel.getByRole('row').filter({hasText:'验收学生'})).toBeVisible()
  await panel.getByRole('button',{name:'添加学生'}).click()
  const dialog=page.getByRole('dialog')
  await dialog.getByRole('textbox').fill('candidate')
  await dialog.getByRole('button',{name:'搜索'}).click()
  await dialog.getByRole('button',{name:'加入本班'}).click()
  const row=panel.getByRole('row').filter({hasText:'新增同学'})
  await expect(row).toBeVisible()
  await row.getByRole('button',{name:'移出本班'}).click()
  await page.getByRole('button',{name:'取消',exact:true}).click()
  expect(writes).toEqual(['add'])
  await row.getByRole('button',{name:'移出本班'}).click()
  await page.getByRole('button',{name:'确认移出'}).click()
  await expect(row).toHaveCount(0)
  expect(writes).toEqual(['add','remove'])
  expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1)).toBe(true)
  expect(unexpected).toEqual([])
})

test('M75 keyboard toggles navigation and Tab stays available for focus',async({page})=>{
  await setup(page)
  await page.goto('/console?courseId=5')
  const nav=page.locator('#workspace-panel')
  const search=page.getByRole('button',{name:'搜索页面'})
  await expect(search).toBeVisible()
  await page.keyboard.press('Alt+m')
  await expect(nav.getByPlaceholder('搜索页面')).toBeFocused()
  await page.keyboard.press('Alt+m')
  await expect(nav).toBeHidden()
  await expect(search).toBeFocused()
  await page.setViewportSize({width:375,height:812})
  const toggle=page.getByRole('button',{name:'打开导航菜单'})
  await expect(toggle).toBeVisible()
  await page.keyboard.press('Alt+m')
  await expect(nav.getByPlaceholder('搜索页面')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(toggle).toBeFocused()
  await page.keyboard.press('Tab')
  await expect(toggle).not.toBeFocused()
})
