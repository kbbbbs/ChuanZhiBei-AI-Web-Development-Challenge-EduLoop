import { test, expect } from './fixtures/navigation.js'
import { readFileSync } from 'node:fs'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

async function workspace(page, { noLibrary = false, missing = false, version = 3, wrongCourse = false, chunkPage = 2, manySources = false, shorter = false } = {}) {
  const unhandled = await installTeacherFixtures(page, 'teacher', 'light', true)
  let created = !noLibrary
  const changes = []
  const lessons = ['intro', 'experiment'].map((lessonKey,i)=>({
    lessonKey, chapterKey:'four', title:i?'4.2 学习率实验':'4.1 梯度',status:'GENERATED',r19Revision:3,
  }))
  const project = {id:21,version:7,...(shorter?{courseDraft:false,sourceLessonCount:16}:{}),createdAt:"2026-12-23T20:00:00",projectStatus:'DRAFT',currentStage:'LESSON_REVIEW',generationStatus:'SUCCEEDED',
    config:{targetCourseId:wrongCourse?6:5,title:'人工智能基础',includeQuestions:false,lessonContentSchemaVersion:2},
    outline:{chapters:[{chapterKey:'four',title:'第四章',lessons}]},lessons,questions:[]}
  await page.route('**/backend/**', route=>{
    const req=route.request()
    const path=new URL(req.url()).pathname.replace('/backend','')
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if (req.method()!=='GET') changes.push([path,req.postData()?req.postDataJSON():null])
    if(path==='/courses/5') return ok({id:5,title:'人工智能基础',categoryId:1,teacherId:2,setupStage:'COMPLETED'})
    if(path==='/api/preparations') return ok([project])
    if(path==='/api/preparations/21') return ok(project)
    if(path==='/api/rag/chunks/example') return ok({documentId:'outline',documentVersion:version,chunkId:'example',title:'教学大纲',page:chunkPage,content:'比较两条损失曲线'})
    if(path==='/api/rag/documents/outline/pages' && new URL(req.url()).searchParams.get('version')==='3') {
      return ok([1,2,9].map(pageNo=>({pageNo,pageNumber:pageNo,chosenText:'提取文字 '+pageNo,pageStatus:'READY',method:'TEXT'})))
    }
    if(/^\/api\/rag\/documents\/outline\/pages\/[129]\/preview$/.test(path) && new URL(req.url()).searchParams.get('version')==='3') {
      return route.fulfill({contentType:'image/png',body:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=','base64')})
    }
    if(path.startsWith('/api/preparations/21/r19/drafts/')){
      const id=path.split('/').at(-1)
      return ok({snapshot:{revision:3,draft:{sections:[{id:'theory',title:'对比',markdown:'手改的正文',activities:[{
        id:'compare-'+id,title:'观察损失',status:'PENDING',origins:[
          {type:'reference',documentId:'outline',documentVersion:'3',locator:{kind:'chunk',chunkId:'example'}},
          ...(manySources ? Array.from({length:8}, (_,index) => ({type:'reference',documentId:'outline',documentVersion:'3',locator:{kind:'page',page:index+2}})) : []),
        ],
      }]}]}},components:[]})
    }
    if(path==='/api/rag/courses/5/knowledge-base' && req.method()==='POST') {created=true;return ok({id:'kb',owner_id:2})}
    if(path==='/api/rag/courses/5/knowledge-base/current') return ok(created?{id:'kb',owner_id:2,knowledge_count:1}:{})
    if(path==='/api/rag/knowledge-bases/kb/documents') return ok(missing?[]:[{id:'outline',title:'教学大纲',document_version:version,parse_status:'success'}])
    if(path==='/api/rag/courses/5/document-access') return ok([])
    if(path==='/api/assistant/sessions') return ok([])
    if(path==='/api/preparations/21/r19/application') return ok({courseId:5,classes:[{id:7,name:'一班'},{id:8,name:'二班'}],
      chapters:project.outline.chapters,blockers:[],existingLessons:[],releases:[]})
    if(path==='/api/preparations/21/save-draft')return ok({...project,draftName:req.postDataJSON().draftName,draftSaved:true,courseDraft:req.postDataJSON().wholeCourse??true})
    if(path==='/api/preparations/21/r19/apply-preview') return ok({classIds:[7],lessons,previewToken:'test-only'})
    if(path==='/api/preparations/21/r19/apply') return route.fulfill({json:{code:'409',msg:'资料授权或版本已变化，请重新预览'}})
    return route.fallback()
  })
  return {unhandled,changes}
}

test('M2 preparation can read the same full course library as the materials tab',async({page})=>{
  await workspace(page)
  const listing = page.waitForRequest(req => new URL(req.url()).pathname.endsWith('/knowledge-bases/kb/documents'))
  await page.goto('/courses/5?tab=preparation')
  expect(new URL((await listing).url()).searchParams.get('limit')).toBe('200')
})

test('M75 teacher previews the prediction and experiment in order without writing learner events', async ({page}) => {
  const {unhandled, changes} = await workspace(page)
  const spec = name => JSON.parse(readFileSync(new URL(
    '../../ai-learning-backend/src/main/resources/learning-content/r19/' + name + '.json', import.meta.url
  ), 'utf8'))
  const prediction = spec('examples/prediction-feedback').blocks[1]
  const experiment = spec('examples/parameter-experiment').blocks[1]
  experiment.objective = '完成本小节的教学目标'
  const previews = []
  await page.route('**/backend/api/preparations/21/r19/drafts/experiment**', route => {
    const req = route.request()
    const ok = data => route.fulfill({json:{code:'200',data}})
    if (req.method() === 'POST' && req.url().endsWith('/preview/answer')) {
      previews.push(req.postDataJSON())
      return ok({correct:true, feedback:'第一步得到 2。'})
    }
    if (req.method() !== 'GET') return route.fallback()
    const activities = [prediction, experiment].map(block => ({
      id:block.id, title:block.title, origins:block.origins, componentId:block.componentId, status:'GENERATED', block,
    }))
    return ok({snapshot:{revision:3, draft:{sections:[{id:'lab',title:'收敛实验',markdown:'先预测，再验证。',activities}]}},
      components:[], limits:spec('limits'), initialOutputs:{[experiment.id]:[
        {label:'参数轨迹 x',view:'series',values:[-4,2,-1]},
        {label:'损失 x²',view:'series',values:[16,4,1]},
        {label:'第二次更新后的损失',view:'value',values:[1]},
      ]}})
  })
  await page.goto('/courses/5?tab=preparation')
  await page.getByRole('tab',{name:/4.2 学习率实验/}).click()
  const first = page.getByTestId('r19-draft-activity-' + prediction.id)
  const second = page.getByTestId('r19-draft-activity-' + experiment.id)
  await expect(first).toBeVisible()
  await expect(second).toBeVisible()
  await expect(first).toContainText(prediction.objective)
  await expect(second).not.toContainText('完成本小节的教学目标')
  await expect(second).toContainText(experiment.instructions)
  expect((await first.boundingBox()).y).toBeLessThan((await second.boundingBox()).y)
  await first.getByRole('radio',{name:'2',exact:true}).check()
  await first.getByRole('button',{name:'提交预测'}).click()
  await expect(first.getByTestId('r19-answer-outcome')).toContainText('第一步得到 2')
  await expect(second.getByTestId('r19-output-1')).toHaveText('16 → 4 → 1')
  const start = second.getByTestId('r19-control-x0')
  await start.press('ArrowRight')
  await start.press('ArrowRight')
  await expect(second.getByTestId('r19-output-0')).toHaveText('-2 → 1 → -0.5')
  await expect(second.getByRole('button',{name:'确认完成活动'})).toHaveCount(0)
  expect(previews).toEqual([{activityId:prediction.id,revision:3,answer:{optionId:'positive-two'}}])
  expect(changes).toEqual([])
  expect(unhandled).toEqual([])
})

test('A07 opens a read-only source page and returns to the original project, lesson and activity',async({page})=>{
  const {unhandled,changes}=await workspace(page)
  await page.goto('/courses/5?tab=preparation')
  await page.getByRole('tab',{name:/4.2 学习率实验/}).click()
  const activity=page.getByTestId('r19-draft-activity-compare-experiment')
  await expect(activity).toBeVisible()
  await expect(page.getByRole('button',{name:/查找小节/})).toHaveCount(0)
  await activity.getByRole('button',{name:'查看资料出处'}).click()
  const preview=page.getByTestId('preparation-source-preview')
  await expect(preview).toContainText('教学大纲')
  await expect(preview).toContainText('比较两条损失曲线')
  await expect(preview.getByTestId('review-page-2')).toHaveClass(/active/)
  await expect(preview.getByTestId('page-text-preview')).toHaveText('提取文字 2')
  await expect(preview.getByAltText('原始页面预览')).toBeVisible()
  await expect(preview.getByTestId('edit-page-text')).toHaveCount(0)
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(page.getByTestId('r19-draft')).toHaveCount(0)
  await page.reload()
  await expect(preview.getByTestId('page-text-preview')).toHaveText('提取文字 2')
  await page.getByRole('button',{name:'返回原备课'}).click()
  await expect(activity).toBeFocused()
  await expect(page.getByTestId('r19-draft')).toContainText('手改的正文')
  expect(new URL(page.url()).searchParams.get('projectId')).toBe('21')
  await page.getByRole('button',{name:'查课程资料',exact:true}).click()
  await expect(page.getByRole('row',{name:/教学大纲/})).toBeVisible()
  await expect(preview).toHaveCount(0)
  await page.getByRole('button',{name:'返回原备课'}).click()
  await expect(activity).toBeVisible()
  expect(changes).toEqual([])
  expect(unhandled).toEqual([])
})

test('M75 a citation without a page locates the authorized chunk and never invents page one', async ({page}) => {
  const {unhandled,changes}=await workspace(page,{chunkPage:null})
  await page.goto('/courses/5?tab=preparation')
  await page.getByRole('tab',{name:/4.2 学习率实验/}).click()
  await page.getByTestId('r19-draft-activity-compare-experiment').getByRole('button',{name:'查看资料出处'}).click()
  const linked=page.getByTestId('preparation-source-preview')
  await expect(linked).toContainText('比较两条损失曲线')
  await expect(linked.getByTestId('document-page-review')).toHaveCount(0)
  expect(new URL(page.url()).searchParams.get('sourcePage')).toBeNull()
  expect(changes).toEqual([])
  expect(unhandled).toEqual([])
})

test('M75 many references stay on one keyboard-accessible line without stretching the draft', async ({page}) => {
  await page.setViewportSize({width: 1280, height: 850})
  const {unhandled, changes} = await workspace(page, {manySources:true})
  await page.goto('/courses/5?tab=preparation')
  await page.getByRole('tab',{name:/4.2 学习率实验/}).click()
  const row = page.getByTestId('r19-draft-activity-compare-experiment').locator('.sources')
  await expect(row).toBeVisible()
  const layout = await row.evaluate(element => ({
    overflow: element.scrollWidth > element.clientWidth,
    stretched: element.parentElement.scrollWidth > element.parentElement.clientWidth,
    tops: Array.from(element.querySelectorAll('.reference')).map(item => Math.round(item.getBoundingClientRect().top)),
  }))
  expect(layout.overflow).toBe(true)
  expect(layout.stretched).toBe(false)
  expect(new Set(layout.tops).size).toBe(1)
  const last = row.getByRole('button',{name:'查看资料出处9'})
  await last.focus()
  await last.press('Enter')
  await expect(page.getByTestId('page-text-preview')).toHaveText('提取文字 9')
  await page.getByRole('button',{name:'返回原备课'}).click()
  await expect(page.getByTestId('r19-draft-activity-compare-experiment')).toBeFocused()
  expect(changes).toEqual([])
  expect(unhandled).toEqual([])
})

test('A07 a mismatched citation cannot substitute a page and offers a safe return', async ({page}) => {
  const {unhandled,changes}=await workspace(page)
  await page.route('**/backend/api/rag/chunks/example', route=>route.fulfill({json:{code:'200',data:{
    documentId:'outline',documentVersion:3,chunkId:'different',page:1,content:'不得显示的其他段落',
  }}}))
  await page.goto('/courses/5?tab=preparation')
  await page.getByRole('tab',{name:/4.2 学习率实验/}).click()
  const activity=page.getByTestId('r19-draft-activity-compare-experiment')
  await activity.getByRole('button',{name:'查看资料出处'}).click()
  await expect(page.getByTestId('preparation-source-preview')).toContainText('原出处已不可用')
  await expect(page.getByText('不得显示的其他段落')).toHaveCount(0)
  await expect(page.getByTestId('document-page-review')).toHaveCount(0)
  await page.getByRole('button',{name:'返回原备课'}).click()
  await expect(activity).toBeFocused()
  await expect(page).toHaveURL(/tab=preparation/)
  expect(changes).toEqual([])
  expect(unhandled).toEqual([])
})

test('A07 narrow preview stacks the original above extraction and keeps the cited version during reprocessing', async ({page})=>{
  await page.setViewportSize({width:375,height:812})
  const {unhandled,changes}=await workspace(page)
  await page.route('**/backend/api/rag/knowledge-bases/kb/documents**',route=>route.fulfill({json:{code:'200',data:[
    {id:'outline',document_version:3,processing_version:4,title:'人工智能基础课程大纲及实验要求.pdf'}
  ]}}))
  await page.goto('/courses/5?tab=preparation&projectId=21&prepStep=2&lessonKey=experiment')
  const activity=page.getByTestId('r19-draft-activity-compare-experiment')
  await activity.getByRole('button',{name:'查看资料出处'}).click()
  const preview=page.getByTestId('preparation-source-preview')
  await expect(preview.getByTestId('page-text-preview')).toHaveText('提取文字 2')
  await expect(preview.getByAltText('原始页面预览')).toBeVisible()
  const layout=await preview.evaluate(el=>{
    const original=el.querySelector('.original-panel').getBoundingClientRect()
    const extracted=el.querySelector('.extracted-panel').getBoundingClientRect()
    return {stacked:original.bottom <= extracted.top, fits:el.scrollWidth<=el.clientWidth && extracted.right<=window.innerWidth}
  })
  expect(layout).toEqual({stacked:true,fits:true})
  await page.getByRole('button',{name:'返回原备课'}).click()
  await expect(activity).toBeFocused()
  expect(changes).toEqual([])
  expect(unhandled).toEqual([])
})

test('A07 returning during a pending request keeps the original draft in focus after that response arrives', async ({page})=>{
  const {unhandled,changes}=await workspace(page)
  let release
  const hold=new Promise(resolve=>{release=resolve})
  const request=page.waitForRequest('**/backend/api/rag/chunks/example')
  await page.route('**/backend/api/rag/chunks/example',async route=>{
    await hold
    await route.fulfill({json:{code:'200',data:{documentId:'outline',documentVersion:3,chunkId:'example',page:2,content:'迟到的原文'}}})
  })
  await page.goto('/courses/5?tab=preparation&projectId=21&prepStep=2&lessonKey=experiment')
  const activity=page.getByTestId('r19-draft-activity-compare-experiment')
  await activity.getByRole('button',{name:'查看资料出处'}).click()
  try {
    await request
    await page.getByRole('button',{name:'返回原备课'}).click()
    await expect(activity).toBeFocused()
  } finally { release() }
  await expect(page.getByTestId('r19-draft')).toContainText('手改的正文')
  await expect(page.getByText('迟到的原文')).toHaveCount(0)
  expect(changes).toEqual([])
  expect(unhandled).toEqual([])
})

test('M2 opens the right library page and provisions only on explicit request',async({page})=>{
  const {changes,unhandled}=await workspace(page,{noLibrary:true})
  await page.goto('/courses/5?tab=materials&from=course-libraries&libraryPage=2&libraryTitle=AI&redirect=https://invalid.test')
  await expect(page.getByRole('button',{name:'创建课程知识库'})).toBeVisible()
  expect(changes).toEqual([])
  await page.getByRole('button',{name:'创建课程知识库'}).click()
  await expect(page.getByRole('row',{name:/教学大纲/})).toBeVisible()
  expect(changes.map(([path])=>path)).toEqual(['/api/rag/courses/5/knowledge-base'])
  await page.route('**/backend/api/teacher/course-libraries?*',route=>route.fulfill({json:{code:'200',data:{records:[{courseId:5,title:'AI'}],total:15}}}))
  await page.getByRole('button',{name:'返回知识库总览'}).click()
  await expect(page).toHaveURL(/\/course-libraries\?title=AI&page=2$/)
  expect(unhandled).toEqual([])
})

for (const [scenario,options,reason] of [['changed',{version:4},'资料已更新'],['missing',{missing:true},'资料已移除或不可访问']]) {
  test('A07 source '+scenario+' stops before requesting the page or excerpt',async({page})=>{
    const {changes,unhandled}=await workspace(page,options)
    const lookups=[]
    page.on('request',r=>{if(/\/rag\/(chunks|documents)\//.test(r.url()))lookups.push(r.method())})
    await page.goto('/courses/5?tab=preparation')
    await page.getByRole('tab',{name:/4.2 学习率实验/}).click()
    await page.getByTestId('r19-draft-activity-compare-experiment').getByRole('button',{name:'查看资料出处'}).click()
    await expect(page.getByTestId('preparation-source-preview')).toContainText(reason)
    await expect(page.getByTestId('document-page-review')).toHaveCount(0)
    expect(lookups).toEqual([])
    expect(changes).toEqual([])
    expect(unhandled).toEqual([])
  })
  test('M2 linked document '+scenario+' does not silently substitute a source',async({page})=>{
    const {changes,unhandled}=await workspace(page,options)
    await page.goto('/courses/5?tab=materials&documentId=outline&documentVersion=3&projectId=21&prepStep=2&lessonKey=experiment')
    await expect(page.getByTestId('linked-document')).toContainText(reason)
    await expect(page.getByTestId('linked-document').getByRole('button',{name:'查看与修改'})).toHaveCount(0)
    await page.getByRole('button',{name:'返回原备课'}).click()
    await expect(page.getByTestId('r19-draft-activity-compare-experiment')).toBeVisible()
    expect(changes).toEqual([])
    expect(unhandled).toEqual([])
  })
}

test('M2 stale project cannot open a different course draft',async({page})=>{
  const {changes}=await workspace(page,{wrongCourse:true})
  await page.goto('/courses/5?tab=preparation&projectId=21')
  await expect(page.getByText('备课草稿未读取')).toBeVisible()
  await expect(page.getByTestId('r19-draft')).toHaveCount(0)
  expect(changes).toEqual([])
})

test('单门已开课程直接进入备课，保留草稿定位并区分原课编号',async({page})=>{
  const {changes,unhandled}=await workspace(page)
  await page.goto('/lesson-preparation?projectId=21&prepStep=1')
  await expect(page).toHaveURL(/\/courses\/5\?tab=preparation&projectId=21&prepStep=1/,{timeout:6500})
  await expect(page.locator('.lesson-skeleton input[placeholder="课时名称"]').last()).toHaveValue('4.2 学习率实验')
  await expect(page.locator('.lesson-skeleton').last()).not.toContainText('1.2')
  await expect(page.locator('.lesson-skeleton').last()).toContainText('02')
  expect(changes).toEqual([])
  expect(unhandled).toEqual([])
})

test('失效课程链接不自动打开另一门课',async({page})=>{
  const {changes}=await workspace(page)
  await page.goto('/lesson-preparation?courseId=66')
  await expect(page.getByRole('button',{name:'进入智能备课'})).toBeDisabled()
  await expect(page).toHaveURL(/lesson-preparation/)
  expect(changes).toEqual([])
})

test('D05 named course draft saves without publication and preserves its creation date',async({page})=>{
  const {changes,unhandled}=await workspace(page)
  await page.goto('/courses/5?tab=preparation&projectId=21&prepStep=4')
  await expect(page.getByRole('button',{name:'课时内容',exact:true})).toBeVisible()
  await expect(page.getByTestId('r19-publication-panel')).toHaveCount(0)
  await expect(page.getByText('返回互动课时')).toHaveCount(0)
  await expect(page.getByTestId('save-lesson-draft')).toContainText('2026-12-23')
  await page.setViewportSize({width:1440,height:960})
  const tools = page.getByRole('group',{name:'备课工具'})
  await expect.poll(()=>tools.evaluate(el=>new Set(Array.from(el.querySelectorAll('button.el-button'),button=>button.offsetTop)).size)).toBe(1)
  await page.setViewportSize({width:375,height:812})
  const saveButton = page.getByRole('button',{name:'保存草稿',exact:true})
  await expect(page.locator('.app-topbar').getByRole('button',{name:'打开智能助手'})).toBeVisible()
  await expect(page.locator('.agent-floating-launcher')).toHaveCount(0)
  await expect.poll(()=>saveButton.evaluate(button=>button.getBoundingClientRect().right)).toBeLessThanOrEqual(375)
  await expect.poll(()=>saveButton.evaluate(button=>button.getBoundingClientRect().width)).toBeGreaterThan(275)
  await page.getByLabel('草稿名称',{exact:true}).fill('第四章新讲解')
  await page.getByRole('button',{name:'保存草稿',exact:true}).click()
  await expect(page.getByTestId('save-lesson-draft')).toContainText('草稿已保存')
  expect(changes).toEqual([['/api/preparations/21/save-draft',{draftName:'第四章新讲解',expectedVersion:7,lessonRevisions:{intro:3,experiment:3}}]])
  expect(unhandled).toEqual([])
})

test('较短的备课草稿默认仅供编辑，明确确认整课后才可前往教学班',async({page})=>{
  const {changes,unhandled}=await workspace(page,{shorter:true})
  await page.goto('/courses/5?tab=preparation&projectId=21&prepStep=4')
  const panel=page.getByTestId('save-lesson-draft')
  const save=panel.getByRole('button',{name:'保存草稿',exact:true})
  const check=panel.getByRole('checkbox',{name:/重新编排的完整课程/})
  await expect(check).not.toBeChecked()
  await save.click()
  await expect(panel).toContainText('局部草稿仅在备课区保留')
  await expect(panel.getByRole('link')).toHaveCount(0)
  await panel.getByText('这是重新编排的完整课程',{exact:false}).click()
  await expect(check).toBeChecked()
  await save.click()
  await expect(panel.getByRole('link',{name:/前往教学班/})).toBeVisible()
  expect(changes.map(([path,body])=>[path,body.wholeCourse])).toEqual([
    ['/api/preparations/21/save-draft',false],['/api/preparations/21/save-draft',true]])
  expect(unhandled).toEqual([])
})

test('D05 new settings use a single suggestion and leave the editable fields visible',async({page})=>{
  const {changes}=await workspace(page)
  let calls=0
  await page.route('**/backend/api/preparations*',r=>new URL(r.request().url()).pathname.endsWith('/preparations')?r.fulfill({json:{code:'200',data:[]}}):r.fallback())
  await page.route('**/backend/api/preparations/courses/5/suggest-settings',r=>{
    calls++
    return r.fulfill({json:{code:'200',data:{settings:{audience:'本科一年级',teachingGoals:'理解收敛',totalHours:16,chapterCount:8,lessonsPerChapter:2},sources:['课程大纲.pdf'],origins:{audience:'MATERIAL'}}}})
  })
  await page.goto('/courses/5?tab=preparation')
  await expect(page.getByLabel('目标对象',{exact:true})).toHaveValue('本科一年级')
  await expect(page.getByTestId('settings-origin')).toContainText('课程大纲.pdf')
  await page.getByRole('button',{name:'只备一课时'}).click()
  await expect(page.getByRole('spinbutton').nth(1)).toHaveValue('1')
  await expect(page.getByRole('spinbutton').nth(2)).toHaveValue('1')
  expect(calls).toBe(1)
  expect(changes.some(([path])=>path.includes('generate'))).toBe(false)
})

test('D05 existing draft never invokes settings inference or overrides teacher edits',async({page})=>{
  const {changes}=await workspace(page)
  await page.goto('/courses/5?tab=preparation&projectId=21&prepStep=0')
  await expect(page.getByRole('button',{name:'生成设置',exact:true})).toHaveAttribute('aria-current','step')
  await expect(page.getByRole('button',{name:'新备课',exact:true})).toBeVisible()
  expect(changes).toEqual([])
})

test('D05 skip suggestions and keep teacher input when the response is late', async ({page})=>{
  await workspace(page)
  let resolve
  const pending = new Promise(done=>{resolve=done})
  await page.route('**/backend/api/preparations/courses/5/suggest-settings',async route=>{
    await pending
    await route.fulfill({json:{code:'200',data:{settings:{audience:'迟到的建议'}}}}).catch(()=>{})
  })
  await page.goto('/courses/5?tab=preparation&projectId=21&prepStep=0')
  await page.getByRole('button',{name:'新备课',exact:true}).click()
  await page.getByRole('button',{name:'跳过，使用默认值'}).click()
  const audience=page.getByLabel('目标对象',{exact:true})
  await expect(audience).toHaveValue('初次学习本课程的学生')
  await audience.fill('教师指定对象')
  resolve()
  await expect(page.getByTestId('settings-origin')).toContainText('默认设置')
  await expect(audience).toHaveValue('教师指定对象')
})

test('D05 an unreviewed lesson is not a generation failure and has a targeted return', async ({page})=>{
  await workspace(page)
  await page.route('**/backend/api/preparations/21',r=>{
    const lessons=['first','second'].map((lessonKey,i)=>({lessonKey,title:i?'待审核的课时':'已确认的课时',
        status:'GENERATED',r19Revision:3,reviewed:!i}))
    return r.fulfill({json:{code:'200',data:{id:21,currentStage:'LESSON_REVIEW',projectStatus:'DRAFT',
      generationStatus:'SUCCEEDED',version:3,config:{targetCourseId:5,lessonContentSchemaVersion:2,includeQuestions:false},
      outline:{chapters:[{lessons,title:'对比',chapterKey:'c'}]},lessons}}})
  })
  await page.goto('/courses/5?tab=preparation&projectId=21&prepStep=4')
  await expect(page.getByTestId('save-lesson-draft')).toContainText('已生成，待教师确认')
  await expect(page.getByText('生成失败')).toHaveCount(0)
  await page.getByRole('button',{name:'查看该课时'}).click()
  await expect(page.getByRole('tab',{name:/待审核的课时/})).toHaveAttribute('aria-selected','true')
})
