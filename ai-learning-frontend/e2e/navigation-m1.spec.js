import { writeFile } from 'node:fs/promises'
import {test, expect} from './fixtures/navigation.js'
import {installRouteFixtures} from './helpers/full-route-fixtures.js'
import {installTeacherFixtures} from './helpers/teacher-route-fixtures.js'

async function dashboard(page,role){
  const unexpected = await installRouteFixtures(page,role,'light',{ dashboard:true })
  if(role==='teacher'){
    await page.route('**/backend/api/teacher/course-libraries?*',route=>route.fulfill({json:{code:'200',data:{
      records:[{courseId:5,title:'浏览器测试课程',setupStage:'COMPLETED',libraryState:'EMPTY'}],total:1,
    }}}))
    await page.route('**/backend/teaching-classes?*',route=>route.fulfill({json:{code:'200',data:{
      records:[{ id:7,courseId:5,teacherId:2,className:'课程一班' }],total:1,
    }}}))
  }
  return unexpected
}

async function showSearch(page) {
  await page.locator('.app-topbar').getByRole('button',{name:'搜索页面'}).click()
  const panel=page.locator('#workspace-panel')
  await expect(panel.getByPlaceholder('搜索页面')).toBeFocused()
  return panel
}

for(const [role,label] of [['teacher','AI 教学工作台'],['student','AI 学习工作台'],['admin','平台管理工作台']]){
  test('M1 top navigation '+role, async({page},info)=>{
    const unexpected=await dashboard(page,role)
    await page.goto('/console')
    const nav=await showSearch(page)
    await expect(nav.locator('.nav-item.is-active')).toHaveText(label)
    await expect(page.locator('.breadcrumbs [aria-current=page]')).toHaveText(label)
    await expect(page.getByRole('heading',{name:label,exact:true})).toBeVisible()
    await expect(page.locator('.app-topbar').getByRole('button',{name:'打开智能助手'})).toBeVisible()
    await expect(page.locator('.agent-floating-launcher')).toHaveCount(0)
    await expect(nav.locator('[href="/course-libraries"]')).toHaveCount(role==='teacher'?1:0)
    await expect(nav.locator('[href="/settings/models"]')).toHaveCount(role==='admin'?1:0)
    if(role==='student'){
      await expect(nav.locator('[href="/learning-routes"]')).toHaveText('课时进度')
      await expect(page.locator('.stat-grid')).not.toContainText('岗位')
      await expect(page.locator('.hero-actions')).toContainText('课时进度')
    }
    await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0)
    if(role==='teacher') await expect(page.locator('.role-dashboard')).toContainText('浏览器测试课程')
    await page.keyboard.press('Escape')
    await page.screenshot({path:info.outputPath('after-'+role+'.png')})
    await expect(page.locator('.desktop-nav').getByRole('link',{name:label,exact:true})).toBeVisible()
    await page.setViewportSize({width:375,height:810})
    await expect(page.locator('.app-topbar').getByRole('button',{name:'打开智能助手'})).toBeVisible()
    expect(await page.locator('.app-topbar').evaluate(el=>el.scrollWidth<=el.clientWidth+1)).toBeTruthy()
    await page.getByRole('button',{name:'打开导航菜单'}).click()
    await expect(page.locator('#workspace-panel .nav-item.is-active')).toHaveText(label)
    expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1)).toBeTruthy()
    expect(unexpected).toEqual([])
  })
}

test('M1 one browser can change identity without inheriting teacher navigation or scope',async({page})=>{
  const unexpected=await dashboard(page,'teacher')
  await page.goto('/console?courseId=5&classId=7')
  const nav=await showSearch(page)
  await expect(nav.locator('[href="/papers?courseId=5"]')).toBeVisible()
  await page.keyboard.press('Escape')
  await page.getByRole('button',{name:/账户菜单/}).click()
  await page.getByText('退出登录',{exact:true}).click()
  await expect(page).toHaveURL(/\/$/)
  expect(await page.evaluate(()=>Object.keys(sessionStorage).some(key=>key.startsWith('eduloop:teaching-context:')))).toBe(false)
  for(const [role,label] of [['student','AI 学习工作台'],['admin','平台管理工作台'],['teacher','AI 教学工作台']]){
    await page.evaluate(async role=>{
      const {useUserStore}=await import('/src/store/user.js')
      const {default:router}=await import('/src/router/index.js')
      const user=useUserStore()
      user.setUser({userId:2,username:role,roleCode:role,token:'synthetic-m1-role-change'})
      await router.push('/console')
    },role)
    await showSearch(page)
    await expect(nav.locator('.nav-item.is-active')).toHaveText(label)
    await expect(page.locator('.role-dashboard h1')).toHaveText(label)
    await expect(nav.locator('[href*="classId=7"],[href*="courseId=5"]')).toHaveCount(0)
  }
  expect(unexpected).toEqual([])
})

test('M1 valid course beyond the first page is still named on the question filter',async({page})=>{
  const unexpected=await installTeacherFixtures(page,'teacher','light',true)
  await page.route('**/backend/courses?*',route=>{
    const query=new URL(route.request().url()).searchParams
    const records=query.get('pageNum')==='2'?[{id:101,title:'第101门课程'}]:
      Array.from({length:100},(_,i)=>({id:i+1,title:'课程'+(i+1)}))
    return route.fulfill({json:{code:'200',data:{records,total:101}}})
  })
  await page.goto('/questions?courseId=101')
  await expect(page.locator('main .el-form .el-select').filter({hasText:'第101门课程'})).toBeVisible()
  expect(unexpected).toEqual([])
})

test('M1 search, legacy assessment addresses and breadcrumb parent',async({page})=>{
  const unexpected=await installTeacherFixtures(page,'teacher','dark',true)
  await page.goto('/papers')
  const nav=await showSearch(page)
  await expect(nav.locator('.is-active.nav-item')).toHaveText('考试卷管理')
  await expect(page.locator('.breadcrumbs li')).toHaveText(['题库与试卷','考试卷管理'])
  await nav.getByRole('link',{name:'题库管理',exact:true}).click()
  await expect(page).toHaveURL(/\/questions$/)
  await showSearch(page)
  const search=nav.getByPlaceholder('搜索页面')
  await search.fill('作业题卷')
  await search.press('Enter')
  await expect(page).toHaveURL(/\/homework-papers$/)
  await showSearch(page)
  await expect(nav.locator('.is-active.nav-item')).toHaveText('作业卷管理')
  expect(unexpected).toEqual([])
})

test('M1 restored teaching scope, knowledge overview and preparation destination',async({page})=>{
  const unexpected=await dashboard(page,'teacher')
  await page.goto('/console')
  const scope=page.getByTestId('teaching-context-picker')
  await scope.getByRole('combobox',{name:'课程',exact:true}).click()
  await page.getByRole('option',{name:'浏览器测试课程'}).click()
  await expect(scope.getByRole('combobox',{name:'教学班'})).toHaveCount(0)
  await expect(scope).toContainText('浏览器测试课程')
  await page.reload()
  await expect(scope).toContainText('浏览器测试课程')
  await expect(page.getByRole('region',{name:'教学概览'}).getByRole('link',{name:'进入教学班'})).toHaveAttribute('href','/teaching-classes?courseId=5')
  await page.locator('.app-topbar').getByRole('button',{name:'打开智能助手'}).click()
  await expect(page.locator('.agent-floating-panel .scope-label')).toHaveText('浏览器测试课程')
  await page.getByRole('button',{name:'关闭智能助手'}).click()
  const nav=await showSearch(page)
  await expect(nav.getByRole('link',{name:'智能备课',exact:true})).toHaveAttribute('href','/courses/5?tab=preparation')
  await expect(nav.locator('[href="/papers?courseId=5"]')).toBeVisible()
  await expect(nav.locator('[href="/questions?courseId=5"]')).toBeVisible()
  await page.goto('/homeworks')
  await showSearch(page)
  await expect(nav.locator('[href="/questions?courseId=5"]')).toBeVisible()
  await expect(nav.locator('[href="/papers?courseId=5"]')).toBeVisible()
  await nav.getByRole('link',{name:'知识库',exact:true}).click()
  await expect(page).toHaveURL(/\/course-libraries$/)
  await expect(page.getByRole('heading',{name:'课程知识库',exact:true})).toBeVisible()
  await expect(page.getByRole('link',{name:'进入知识库'})).toHaveAttribute('href','/courses/5?tab=materials&from=course-libraries&libraryPage=1')
  expect(unexpected).toEqual([])
})

test('M1 assessment links apply only a validated scope and keep it across tabs',async({page})=>{
  const unexpected=await installTeacherFixtures(page,'teacher','light',true)
  const reads=[]
  page.on('request',req=>{
    const url=new URL(req.url())
    if(url.pathname.startsWith('/backend/api/')) reads.push(url)
  })
  await page.goto('/exams?classId=7')
  await expect.poll(()=>reads.some(url=>url.pathname.endsWith('/exams') && url.searchParams.get('classId')==='7')).toBeTruthy()
  await expect(page.locator('.assessment-tabs a').last()).toHaveAttribute('href','/teaching-classes/7?courseId=5&tab=exams')
  await expect(page.locator('.assessment-tabs a[href^="/papers"]')).toHaveCount(0)
  await page.locator('.desktop-nav').getByRole('button',{name:'题库与试卷'}).click()
  await page.locator('#workspace-panel a[href="/papers?courseId=5"]').click()
  await expect.poll(()=>reads.some(url=>url.pathname.endsWith('/papers') && url.searchParams.get('courseId')==='5')).toBeTruthy()
  await page.goto('/questions?courseId=999')
  await expect(page.getByRole('status').filter({hasText:'链接中的课程或教学班不可用'})).toBeVisible()
  expect(reads.some(url=>url.searchParams.get('courseId')==='999')).toBeFalsy()
  expect(unexpected).toEqual([])
})

test('M1 knowledge list distinguishes drafts, supports search and preserves explicit choice',async({page})=>{
  const unexpected=await installTeacherFixtures(page,'teacher','light',true)
  await page.route('**/backend/api/teacher/course-libraries?*',route=>{
    const query=new URL(route.request().url()).searchParams
    const rows=[{courseId:5,title:'人工智能基础',setupStage:'COMPLETED',libraryState:'EMPTY'},{courseId:6,title:'算法导论',setupStage:'BASIC',libraryState:'NOT_CREATED'}]
    const records=rows.filter(row=>row.title.includes(query.get('keyword')||''))
    return route.fulfill({json:{code:'200',data:{records,total:records.length}}})
  })
  for(const width of [375,768,1080,1440]){
    await page.setViewportSize({width,height:820})
    await page.goto('/course-libraries')
    await expect(page.getByRole('link',{name:'继续创建课程'})).toHaveAttribute('href','/courses/6?from=course-libraries&libraryPage=1')
    await expect(page.getByRole('link',{name:'进入知识库'})).toHaveAttribute('href','/courses/5?tab=materials&from=course-libraries&libraryPage=1')
    expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1)).toBeTruthy()
  }
  await page.getByPlaceholder('输入课程名称').fill('算法')
  await page.getByPlaceholder('输入课程名称').press('Enter')
  await expect(page.getByRole('link',{name:'进入知识库'})).toHaveCount(0)
  await page.goto('/lesson-preparation')
  await expect(page.getByRole('button',{name:'进入智能备课'})).toBeDisabled()
  expect(unexpected).toEqual([])
})

for (const role of ['student','admin']) test('M1 direct teacher-only links rejected for '+role,async({page})=>{
  const unexpected=await dashboard(page,role)
  for(const path of ['/course-libraries','/lesson-preparation']){
    await page.goto(path)
    await expect(page).toHaveURL(/\/console$/)
    await expect(page.locator('.role-dashboard h1')).toBeVisible()
  }
  expect(unexpected).toEqual([])
})

for(const role of ['teacher','student','admin']) test('M1 route guard matrix '+role,async({page},info)=>{
  const unexpected=await dashboard(page,role)
  await page.goto('/console?matrix=1')
  await expect(page.locator('.role-dashboard h1')).toBeVisible()
  // The last guard observes the real destination, then cancels before loading
  // a business component. This checks routing, not backend authorization.
  const rows=await page.evaluate(async()=>{
    const {default:router}=await import('/src/router/index.js')
    const decisions=[]
    let destination
    const stop=router.beforeEach(to=>{ destination=to.name; return false })
    try{
      for(const record of router.getRoutes().filter(r=>r.name)){
        const paths=record.name==='AssessmentCreate'
          ? ['/assessment-create/homework','/assessment-create/exam/81']
          : [record.path.replace(/:pathMatch\(\.\*\)\*/,'missing-route').replace(/:\w+/g,'5')]
        for(const path of paths){
          for(const query of record.name==='CourseCreate'?[{}, {id:'5'}]:[{}]){
            destination=null
            await router.push({path,query})
            decisions.push({name:record.name,path:(record.name==='AssessmentCreate'?path:record.path)+(query.id?'?id=5':''),roles:record.meta.roles,destination})
          }
        }
      }
    }finally{stop()}
    return decisions
  })
  await writeFile(info.outputPath('matrix-'+role+'.json'),JSON.stringify(rows,null,2))
  expect(rows.length).toBeGreaterThanOrEqual(55)
  for(const {name,path,roles,destination} of rows){
    const blocked=role==='admin'&&(['CourseDetail','CourseDrafts','CourseLearn','LearningMap'].includes(name)||path==='/courses/create')
    const allowed=!roles||roles.includes(role)
    const expected=blocked?'CourseList':!allowed?'Home':name==='AgentChat'?'KnowledgeBase':name
    expect(destination,path).toBe(expected)
  }
  expect(unexpected).toEqual([])
})
