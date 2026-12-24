import { test, expect } from '@playwright/test'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

async function openLesson(page, {width=1440, theme='light', status='RUNNING', failed=false}={}) {
  await page.setViewportSize({width,height:900})
  const unhandled = await installTeacherFixtures(page,'teacher',theme,true)
  const writes = []
  const lesson = {lessonKey:'learning-rate',chapterKey:'ch4',title:'4.2 学习率与收敛',durationMinutes:45,
    status:failed?'FAILED':'GENERATING',r19Revision:4,activityCount:2,completedActivityCount:1,failedActivityCount:failed?1:0}
  const project = {id:71,projectStatus:'DRAFT',currentStage:'LESSON_REVIEW',generationStatus:status,progress:99,
    config:{targetCourseId:5,title:'人工智能基础',includeQuestions:false,generationMode:'STEP',lessonContentSchemaVersion:2},
    outline:{chapters:[{chapterKey:'ch4',title:'机器学习',lessons:[lesson]}]},lessons:[lesson],questions:[]}
  let interrupted=false
  await page.route('**/backend/**',route=>{
    const request=route.request()
    const path=new URL(request.url()).pathname.replace('/backend','')
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if(request.method()!=='GET')writes.push(path)
    if(path==='/courses/5')return ok({id:5,title:'人工智能基础',teacherId:2,setupStage:'COMPLETED'})
    if(path==='/api/preparations')return ok([project])
    if(path==='/api/preparations/71'){
      if(interrupted==='revoked')return route.fulfill({status:403,json:{code:'403'}})
      return interrupted?route.abort('internetdisconnected'):ok(project)
    }
    if(path==='/api/preparations/71/r19/drafts/learning-rate'){
      const activity={id:'experiment',title:'两步实验',componentId:'parameter-experiment',
        status:lesson.failedActivityCount?'FAILED':'PENDING',errors:lesson.failedActivityCount?[{message:'学习率参数超出范围'}]:[]}
      const prediction={id:'predict',title:'先做预测',componentId:'prediction-feedback',status:'GENERATED',
        block:{id:'predict',title:'先做预测',componentId:'prediction-feedback',componentVersion:1,activityVersion:1,
          config:{prompt:'参数变号能否说明发散？',options:[{id:'yes',label:'能'},{id:'no',label:'不能'}]},
          completion:{mode:'submit'},instructions:'选择一项，稍后对比实验结果。',origins:[]}}
      const activities=lesson.activityCount===1?[prediction]:[prediction,activity]
      return ok({snapshot:{revision:lesson.r19Revision,draft:{sections:[{id:'s1',title:'观察参数轨迹',
        markdown:'从同一起点出发，改变学习率，比较两步更新后的损失。',activities}]}},components:[]})
    }
    if(path==='/api/rag/courses/5/knowledge-base/current')return ok({})
    if(path==='/api/assistant/sessions')return ok([])
    return route.fallback()
  })
  await page.goto('/courses/5?tab=preparation&projectId=71')
  const banner=page.locator('.generation-banner')
  await expect(banner).toBeVisible()
  await expect(page.getByTestId('r19-draft')).toContainText('观察参数轨迹')
  return {project,lesson,banner,writes,unhandled,interrupt:value=>{interrupted=value}}
}

for (const [width,theme] of [[1440,'light'],[375,'dark']]){
  test('M7 keeps real interactive progress visible at '+width+'px '+theme,async({page},info)=>{
    const {banner,writes,unhandled}=await openLesson(page,{width,theme})
    await banner.scrollIntoViewIfNeeded()
    await page.screenshot({path:info.outputPath('waiting-'+width+'.png'),animations:'disabled'})
    await expect(banner).not.toContainText('99%')
    await expect(banner).not.toContainText('题目')
    await expect(banner).toContainText('正在生成互动活动')
    await expect(banner).toContainText('1 / 2')
    await expect(banner).toContainText('4.2 学习率与收敛')
    await expect(page.getByText(/请先补齐或修复/)).toHaveCount(0)
    await expect(page.getByTestId('fill-missing-lessons')).toHaveCount(0)
    await expect(page.getByRole('button',{name:'编辑小节'})).toHaveCount(0)
    await expect(page.getByRole('button',{name:'确认本课时'})).toHaveCount(0)
    await expect(page.getByRole('button',{name:'检查与保存',exact:true})).toBeDisabled()
    expect(await banner.evaluate(node=>node.scrollWidth-node.clientWidth)).toBeLessThanOrEqual(1)
    expect(await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth)).toBeLessThanOrEqual(1)
    expect(writes).toEqual([])
    expect(unhandled).toEqual([])
  })
}
test('M7 recovery remains read only until the actual failure is returned',async({page})=>{
  const {banner,project,lesson,writes,unhandled}=await openLesson(page,{status:'RECOVERING_R19'})
  await expect(banner).toContainText('正在恢复先前的互动课件生成')
  await expect(page.getByTestId('resume-generation')).toHaveCount(0)
  Object.assign(lesson,{status:'FAILED',failedActivityCount:1,r19Revision:5})
  Object.assign(project,{generationStatus:'FAILED',progress:100,errorMessage:'1 个课时待处理'})
  await expect(banner).toHaveCount(0)
  await expect(page.getByTestId('resume-generation')).toBeEnabled()
  await expect(page.getByText('学习率参数超出范围')).toBeVisible()
  await expect(page.getByRole('button',{name:'重试此活动'})).toBeEnabled()
  expect(writes).toEqual([])
  expect(unhandled).toEqual([])
})
test('M7 a failed activity remains visible while other lessons continue',async({page})=>{
  const {banner,writes,unhandled}=await openLesson(page,{failed:true})
  await expect(banner).toContainText('1 个活动待修复')
  await expect(page.getByText('学习率参数超出范围')).toBeVisible()
  await expect(page.getByRole('button',{name:'重试此活动',disabled:false})).toHaveCount(0)
  expect(writes).toEqual([])
  expect(unhandled).toEqual([])
})
test('M7 review and editing become available only after generation ends',async({page})=>{
  const {banner,project,lesson,writes,unhandled}=await openLesson(page)
  Object.assign(lesson,{status:'GENERATED',activityCount:1,r19Revision:5})
  Object.assign(project,{generationStatus:'SUCCEEDED',progress:100})
  await expect(banner).toHaveCount(0)
  await expect(page.getByRole('button',{name:'确认本课时'})).toBeEnabled()
  await expect(page.getByRole('button',{name:'编辑小节'})).toBeVisible()
  await expect(page.getByText('此活动正在生成。')).toHaveCount(0)
  await expect(page.getByTestId('resume-generation')).toHaveCount(0)
  expect(writes).toEqual([])
  expect(unhandled).toEqual([])
})
test('M7 access loss closes the preview instead of reporting a transient outage',async({page})=>{
  const {interrupt,writes,unhandled}=await openLesson(page)
  interrupt('revoked')
  await expect(page.getByText('无法继续读取这份备课草稿')).toBeVisible()
  await expect(page.getByTestId('r19-draft')).toHaveCount(0)
  await expect(page.getByText('正在重新连接')).toHaveCount(0)
  const denied=page.waitForResponse(response=>response.status()===403&&response.url().endsWith('/api/preparations/71'))
  await page.getByRole('button',{name:'重新读取'}).click()
  await denied
  await expect(page.getByRole('button',{name:'重新读取'})).toBeEnabled()
  await expect(page.getByTestId('r19-draft')).toHaveCount(0)
  interrupt(false)
  await page.getByRole('button',{name:'重新读取'}).click()
  await expect(page.getByTestId('r19-draft')).toContainText('观察参数轨迹')
  expect(writes).toEqual([])
  expect(unhandled).toEqual([])
})
test('M7 a lost poll preserves the saved draft and reconnects without starting generation again',async({page})=>{
  const {banner,interrupt,writes,unhandled}=await openLesson(page)
  interrupt(true)
  await expect(banner).toContainText('正在重新连接')
  await expect(page.getByTestId('r19-draft')).toContainText('观察参数轨迹')
  interrupt(false)
  await expect(banner).not.toContainText('正在重新连接')
  await expect(banner).toContainText('1 / 2')
  expect(writes).toEqual([])
  expect(unhandled).toEqual([])
})
