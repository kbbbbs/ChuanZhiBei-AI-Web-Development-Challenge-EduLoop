import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

const ok = (route,data) => route.fulfill({json:{code:'200',data}})
const lessons = [
  {id:41,title:'4.1 梯度的定义',unlocked:true,progress:100},
  {id:42,title:'4.2 学习率与收敛',unlocked:true,progress:0},
  {id:43,title:'4.3 后续实验',unlocked:false,progress:0},
]
async function student(page) {
  const unexpected = await installRouteFixtures(page,'student','light',{dashboard:true})
  const state = {unexpected,reads:[],group:7}
  await page.route('**/backend/**', route=>{
    const req=route.request(),url=new URL(req.url())
    if(req.method()!=='GET')return route.fallback()
    if(url.pathname==='/backend/courses/5/experience'){
      state.reads.push(url.searchParams.get('classId'))
      return ok(route,{courseId:5,classId:state.group,courseReleaseId:'v1',overview:{title:'人工智能基础'},
        path:lessons,textbook:[{id:4,title:'机器学习',lessons}]})
    }
    if(url.pathname==='/backend/courses/5')return ok(route,{id:5,title:'人工智能基础',difficulty:'beginner'})
    if(['/backend/api/homeworks','/backend/api/exams'].includes(url.pathname))return ok(route,[])
    if(url.pathname==='/backend/learning-progress')return ok(route,[])
    if(url.pathname==='/backend/lessons/42/note')return ok(route,{title:'课堂笔记',contentMd:''})
    return route.fallback()
  })
  return state
}

async function fits(page){
  await expect.poll(()=>page.locator('html,main.layout-main,.role-dashboard,.my-classes').evaluateAll(
    elements=>elements.filter(el=>el.scrollWidth>el.clientWidth+1).map(el=>el.className))).toEqual([])
}

for(const width of [1440,375])test('M84 首次登录从唯一教学班的进度直接继续，不重复空任务 '+width,async({page},info)=>{
  await page.setViewportSize({width,height:820})
  const state = await student(page)
  await page.goto('/console')
  const recent = page.getByRole('region',{name:'最近学习'})
  await expect(recent).toContainText('4.2 学习率与收敛',{timeout:3500})
  await expect(recent).toContainText('已完成 1 / 3 课时')
  await expect(recent.getByText('继续本课')).toBeInViewport()
  await expect(page.locator('main')).toContainText('暂无待完成的作业或考试')
  await expect(page.locator('main .stat-card')).toHaveCount(0)
  await expect(page.locator('main .dashboard-hero')).toHaveCount(0)
  expect(state.reads).toEqual(['7'])
  await fits(page)
  await page.screenshot({path:info.outputPath('study.png')})
  await recent.getByText('继续本课').click()
  await expect(page).toHaveURL(/course-learn\/5\?classId=7&lessonId=42/)
  expect(state.unexpected).toEqual([])
})

test('M84 不展示跨班课时，读取失败的任务不显示为空',async({page})=>{
  const state=await student(page)
  state.group=8
  await page.route('**/backend/api/exams',r=>r.fulfill({status:503,json:{code:'503'}}))
  await page.goto('/console')
  await expect(page.locator('main')).toContainText('考试数据暂时不可用')
  await expect(page.locator('main')).not.toContainText('暂无待完成的作业或考试')
  await expect(page.locator('main')).not.toContainText('4.2 学习率与收敛')
  await expect(page.getByText('继续本课')).toHaveCount(0)
  expect(state.reads).toEqual(['7'])
  expect(state.unexpected).toEqual([])
})

test('M84 我的课程单页隐藏分页并显示中文难度',async({page},info)=>{
  const state=await student(page)
  await page.setViewportSize({width:375,height:812})
  await page.goto('/my-classes')
  await expect(page.locator('.my-classes')).toContainText('入门',{timeout:3500})
  await expect(page.locator('.my-classes')).not.toContainText('beginner')
  await expect(page.locator('.el-pagination')).toHaveCount(0)
  await expect(page.getByRole('button',{name:'继续学习'})).toBeVisible()
  await expect(page.getByRole('button',{name:'选择课时'})).toBeVisible()
  await fits(page)
  await page.screenshot({path:info.outputPath('classes.png')})
  expect(state.unexpected).toEqual([])
})

test('M84 多教学班可在窄屏翻页查看余下课程',async({page})=>{
  const state=await student(page)
  const records=Array.from({length:11},(_,i)=>({id:i+1,courseId:5,className:'课程班'+(i+1),status:1,courseOpen:true}))
  await page.route('**/backend/teaching-classes/my?*',r=>ok(r,{records,total:records.length}))
  await page.setViewportSize({width:375,height:812})
  await page.goto('/my-classes')
  await expect(page.locator('.course-card')).toHaveCount(10)
  await page.locator('.el-pagination .btn-next').click()
  await expect(page.locator('.course-card')).toContainText('课程班11')
  await fits(page)
  expect(state.unexpected).toEqual([])
})

test('M84 配置读取失败可单独重试，仍不发起模型探测',async({page})=>{
  const unexpected=await installRouteFixtures(page,'admin','light',{dashboard:true})
  const calls=[]
  await page.route('**/backend/api/admin/models/status',route=>{
    calls.push(route.request().method())
    if(calls.length===1)return route.fulfill({status:503,json:{code:'503'}})
    return ok(route,['generation','planning','embedding','ocr'].map(role=>({
      role,adapterImplemented:true,configuration:'CONFIGURED_UNVERIFIED',
    })))
  })
  await page.goto('/console')
  const services=page.getByRole('region',{name:'AI 服务状态'})
  await expect(services).toContainText('配置状态暂时无法读取')
  await expect(services).not.toContainText('项配置需核对')
  await services.getByRole('button',{name:'重试读取服务状态'}).click()
  await expect(services).toContainText('4 项服务已配置')
  expect(calls).toEqual(['GET','GET'])
  expect(unexpected).toEqual([])
})

for(const width of [1440,375])test('M84 管理员只读配置与异常，空审核占一行 '+width,async({page},info)=>{
  const unexpected = await installRouteFixtures(page,'admin','light',{dashboard:true})
  const reads=[]
  await page.route('**/backend/**',route=>{
    const req=route.request(),url=new URL(req.url())
    if(req.method()!=='GET')return route.fallback()
    if(url.pathname==='/backend/teacher-applications')return ok(route,{records:[],total:0})
    if(url.pathname==='/backend/api/admin/models/status'){
      reads.push(url.pathname)
      return ok(route,['generation','planning','embedding','ocr'].map(role=>({
        role,adapterImplemented:true,configuration:role==='ocr'?'MODEL_NOT_CONFIGURED':'CONFIGURED_UNVERIFIED',
        inheritsGeneration:role==='planning',
      })))
    }
    return route.fallback()
  })
  await page.setViewportSize({width,height:820})
  await page.goto('/console')
  const services=page.getByRole('region',{name:'AI 服务状态'})
  await expect(services).toContainText('未检测',{timeout:3500})
  await expect(services).toContainText('已配置')
  await expect(services).toContainText('继承内容生成')
  await expect(services).toContainText('未配置')
  await expect(services).not.toContainText('运行正常')
  const inbox=page.getByRole('region',{name:'教师入驻审核'})
  await expect(inbox).toContainText('暂无待审核教师申请')
  expect((await inbox.boundingBox()).height).toBeLessThan(75)
  expect(reads).toHaveLength(1)
  await fits(page)
  await page.screenshot({path:info.outputPath('admin.png')})
  expect(unexpected).toEqual([])
})
