import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'
import { setup as installStudent } from './helpers/interactive-lesson-fixtures.js'

const entry = '/teaching-classes/7?courseId=5&tab=content'
const base = '/courses/5/r19/publications/classes/'
const panel = page => page.getByTestId('r19-publication-panel')
const picker = page => panel(page).getByRole('combobox', {name:'选择版本', exact:true})
const publish = page => panel(page).getByRole('button', {name:'发布', exact:true})

async function confirmVersion(page) {
  await publish(page).click()
  await page.getByRole('button',{name:'确认发布',exact:true}).click()
}

test('U05 仅确认本班的整稿切换，取消不写入，二班保持原版本', async({page})=>{
  const s=await setup(page)
  await page.goto(entry+'&projectId=21')
  await publish(page).click()
  const box=page.getByRole('dialog')
  await expect(box).toContainText('一班')
  await expect(box).toContainText('原有课件')
  await expect(box).toContainText('人工智能概述')
  await expect(box).toContainText('8 章')
  await expect(box).toContainText('16 课时')
  await box.getByRole('button',{name:'取消'}).click()
  await expect(box).not.toBeVisible()
  expect(s.writes).toEqual([])
  await confirmVersion(page)
  await expect(panel(page)).toContainText('发布成功')
  await page.getByRole('combobox',{name:'切换教学班'}).selectOption('8')
  await expect(panel(page).locator('.version-info')).toContainText('二班内容')
  expect(s.writes.map(([path])=>path)).toEqual([base+'7'])
  expect(s.unexpected).toEqual([])
})

async function setup(page) {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const classes = [7,8].map(id=>({id,courseId:5,teacherId:2,status:1,className:id===7?'一班':'二班',courseOpen:true}))
  const draft = {projectId:21,versionKey:'saved-21',title:'人工智能概述',createdAt:'2026-12-23T23:08:05',chapterCount:8,lessonCount:16}
  const current = {...draft, projectId:20,versionKey:'saved-20',title:'原有课件',lessonCount:17}
  const activeByClass = new Map([[7,current],[8,{...current,title:'二班内容'}]])
  const s = {unexpected,writes:[],activeByClass,classes,versions:[draft,{...draft,projectId:24,versionKey:'saved-24',title:'人工智能基础·拓展版',chapterCount:8,lessonCount:18}],current}
  s.textbook = version => [{id:1,title:'第一章 人工智能',lessons:[
          {id:11,title:'概念导读',...(s.video ? {resourceType:'video_url',videoResourceId:90}:{}),page:{title:'概念导读',summary:'认识不同任务',
            blocks:[{type:'markdown',title:'概念导读',content:'# 概念导读\n\n## 引言\n\n'+version.title+'的正文'}]}},
          {id:12,title:'学习率实验',r19:{lessonId:12,content:{lesson:{schemaVersion:2,blocks:[
            {id:'predict',title:'课堂活动',type:'activity',componentId:'prediction-feedback',componentVersion:1,
              config:{prompt:'损失怎样变化？',options:[{id:'a',label:'逐步减小'},{id:'b',label:'持续上升'}]},completion:{mode:'submit'}}
          ]}}}}]},
          {id:2,title:'第二章 应用',lessons:[{id:13,title:'课后阅读',content:'阅读材料正文'}]}]
  await page.route('**/backend/**',async route=>{
    const request=route.request(), path=new URL(request.url()).pathname.replace('/backend','')
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if(path==='/teaching-classes')return ok({records:classes,total:classes.length})
    if(path==='/lessons/11/playback' && request.method()==='GET'){
      s.playback=new URL(request.url()).searchParams.get('classId')
      return ok({lessonId:11,videoResourceId:90,status:'READY',playUrl:'https://example.test/video/11'})
    }
    if(!path.startsWith(base))return route.fallback()
    const classId=Number(path.slice(base.length))
    if(path.endsWith('/preview/answer')){
      s.trial=request.postDataJSON()
      return ok({correct:true,feedback:'损失逐步减小'})
    }
    if(path.endsWith('/preview')){
      const query=new URL(request.url()).searchParams
      const id=Number(path.split('/').at(-2)), version=query.has('projectId')?s.versions.find(v=>v.projectId===Number(query.get('projectId'))):activeByClass.get(id)
      if(query.get('pointerVersion')!=='4'||!version||query.has('projectId')&&query.get('versionKey')!==version.versionKey)
        return route.fulfill({json:{code:'409',msg:'版本已变化'}})
      if(s.broken && query.has('projectId'))return route.fulfill({json:{code:'422',msg:'请处理并审核课时「梯度」'}})
      if(s.delayed && query.get('projectId')==='21')await s.delayed
      return ok({courseId:5,classId:id,pointerVersion:4,versionKey:version.versionKey,projectId:version.projectId,
        textbook:s.textbook(version)})
    }
    if(request.method()==='GET')return ok({courseId:5,classId:s.wrongClass?99:classId,pointerVersion:4,
      current:activeByClass.get(classId),versions:s.versions})
    const cmd=request.postDataJSON()
    s.writes.push([path,cmd])
    if(s.failure)return route.fulfill({json:s.failure})
    s.current=s.versions.find(v=>v.projectId===cmd.projectId)
    activeByClass.set(classId,s.current)
    return ok({courseId:5,classId,courseReleaseId:'new'})
  })
  return s
}

for(const width of [1440,375]) test('选定整版后确认发布，仅本班切换并清空待选项 '+width,async({page},info)=>{
  await page.setViewportSize({width,height:900})
  const s=await setup(page)
  await page.goto(entry)
  await expect(panel(page)).toContainText('原有课件')
  await expect(panel(page).locator('.lesson-sidebar-card')).toContainText('课程目录')
  await expect(panel(page).locator('.lesson-main-card')).toContainText('原有课件的正文')
  const reading=panel(page).locator('.lesson-main-card')
  await expect(reading.getByRole('heading',{name:'概念导读',exact:true})).toHaveCount(1)
  await expect(reading.getByRole('heading',{name:'引言',exact:true})).toHaveCount(1)
  await expect(reading.locator('.page-nav')).toHaveCount(0)
  await expect(panel(page)).toContainText('17 课时')
  await expect(picker(page).locator('option:checked')).toHaveText('本班当前版本')
  await expect(panel(page).locator('.lesson-context')).not.toContainText('原有课件')
  await expect(panel(page).getByRole('combobox')).toHaveCount(1)
  await expect(panel(page)).not.toContainText(/安排课时|回滚|历史|预览发布|仅应用|追加/)
  await expect(publish(page)).toBeDisabled()
  await picker(page).selectOption('21')
  await expect(panel(page).locator('.lesson-main-card')).toContainText('人工智能概述的正文')
  await expect(panel(page)).toContainText('16 课时')
  await expect(panel(page)).toContainText('一班')
  expect(s.writes).toEqual([])
  await expect.poll(()=>page.locator('html,main,.class-workspace,.publication-panel').evaluateAll(nodes=>
    nodes.filter(n=>n.scrollWidth>n.clientWidth+1).map(n=>n.className||n.tagName))).toEqual([])
  await page.locator('main').evaluate(main=>{main.scrollTop=main.scrollHeight})
  await expect.poll(()=>publish(page).evaluate(el=>{
    const rect=el.getBoundingClientRect(), assistant=document.querySelector('.agent-floating-launcher')?.getBoundingClientRect()
    return !assistant||rect.bottom<=assistant.top||rect.right<=assistant.left
  })).toBe(true)
  await page.screenshot({path:info.outputPath('versions.png'),animations:'disabled'})
  await confirmVersion(page)
  await expect(panel(page)).toContainText('发布成功')
  await expect(panel(page)).not.toContainText('原有课件')
  await expect(picker(page)).toHaveValue('')
  await expect(publish(page)).toBeDisabled()
  expect(s.writes).toEqual([[base+'7',{projectId:21,versionKey:'saved-21',pointerVersion:4,requestId:expect.any(String)}]])
  await page.reload()
  await expect(panel(page)).toContainText('人工智能概述')
  expect(s.unexpected).toEqual([])
})

test('从教学班列表直接预览保存的整稿，切换班级清空选择',async({page})=>{
  const s=await setup(page)
  await page.goto('/teaching-classes?courseId=5&projectId=21')
  await page.getByRole('row').filter({hasText:'一班'}).getByRole('button',{name:'预览草稿'}).click()
  await expect(picker(page)).toHaveValue('21')
  await expect(panel(page).locator('.lesson-main-card')).toContainText('人工智能概述的正文')
  await expect(panel(page).locator('.version-info')).toContainText('原有课件')
  await expect(panel(page).locator('.actions')).toContainText('发布到一班')
  expect(s.writes).toEqual([])
  await page.getByRole('combobox',{name:'切换教学班'}).selectOption('8')
  await expect(panel(page)).toContainText('二班内容')
  await expect(picker(page)).toHaveValue('')
  await picker(page).selectOption('24')
  await expect(panel(page)).toContainText('18 课时')
  await confirmVersion(page)
  await expect(panel(page)).toContainText('发布成功')
  expect(s.writes[0][0]).toBe(base+'8')
  expect(s.unexpected).toEqual([])
})

test('发布整稿后保留教师在预览时选择的课时',async({page})=>{
  const s=await setup(page)
  await page.goto(entry+'&projectId=21')
  await expect(picker(page)).toHaveValue('21')
  await panel(page).getByRole('button',{name:'学习率实验'}).click()
  await confirmVersion(page)
  await expect(panel(page)).toContainText('发布成功')
  await expect(picker(page)).toHaveValue('')
  await expect(panel(page).locator('h1')).toHaveText('学习率实验')
  await expect(panel(page).locator('.version-info')).toContainText('人工智能概述')
  expect(s.writes).toHaveLength(1)
})

test('草稿链接失效不误选其他草稿，保留当前版阅读',async({page})=>{
  const s=await setup(page)
  await page.goto(entry+'&projectId=404')
  await expect(panel(page)).toContainText('指定草稿不可用')
  await expect(panel(page).locator('.lesson-main-card')).toContainText('原有课件的正文')
  await expect(publish(page)).toBeDisabled()
  expect(s.writes).toEqual([])
})

test('选择器只为同名草稿补充日期，正文不重复版本名',async({page})=>{
  const s=await setup(page)
  s.versions.push({...s.versions[0],projectId:31,versionKey:'saved-31',createdAt:'2026-12-24T12:23:00'})
  await page.goto(entry)
  await expect(picker(page).locator('option')).toHaveText(['本班当前版本','人工智能概述 · 2026-12-23 23:08',
    '人工智能基础·拓展版','人工智能概述 · 2026-12-24 12:23'])
  expect(s.writes).toEqual([])
})

test('无可选版本时保留当前内容，引导到智能备课',async({page})=>{
  const s=await setup(page)
  s.versions=[]
  await page.goto(entry+'&projectId=22')
  await expect(panel(page)).toContainText('原有课件')
  await expect(panel(page).getByRole('link',{name:/智能备课/})).toBeVisible()
  await expect(panel(page).getByRole('button',{name:'发布'})).toHaveCount(0)
  expect(s.writes).toEqual([])
})

test('重试复用发布标识，版本冲突后须重新选择',async({page})=>{
  const s=await setup(page)
  await page.goto(entry+'&projectId=21')
  await picker(page).selectOption('21')
  s.failure={code:'503',msg:'回执读取失败'}
  await confirmVersion(page)
  await expect(panel(page)).toContainText('回执读取失败')
  s.failure={code:'409',msg:'本班当前版本已变化，请重新选择'}
  await publish(page).click()
  await expect(picker(page)).toHaveValue('')
  await expect(panel(page)).toContainText('重新选择')
  expect(s.writes[0]).toEqual(s.writes[1])
  expect(s.unexpected).toEqual([])
})

test('未审核版本不能发布，保留修复入口和当前内容',async({page})=>{
  const s=await setup(page)
  s.failure={code:'422',msg:'请处理并审核课时「梯度」'}
  await page.goto(entry+'&projectId=21')
  await picker(page).selectOption('21')
  await confirmVersion(page)
  await expect(panel(page)).toContainText('原有课件')
  await expect(panel(page)).toContainText('请处理并审核课时')
  await expect(panel(page).getByRole('link',{name:/智能备课/})).toHaveAttribute('href',/projectId=21/)
  expect(s.writes).toHaveLength(1)
})

test('视频课时读取本班播放地址，同时显示讲解，预览不会提交学习进度',async({page})=>{
  const s=await setup(page)
  s.video=true
  await page.goto(entry)
  await expect(panel(page).getByRole('link',{name:'打开学习视频'})).toHaveAttribute('href','https://example.test/video/11')
  await expect(panel(page)).toContainText('原有课件的正文')
  expect(s.playback).toBe('7')
  expect(s.unexpected).toEqual([])
  expect(s.writes).toEqual([])
})

test('班级范围不符不显示发布按钮',async({page})=>{
  const s=await setup(page)
  s.wrongClass=true
  await page.goto(entry+'&projectId=21')
  await expect(panel(page).getByRole('alert')).toBeVisible()
  await expect(publish(page)).toHaveCount(0)
  expect(s.writes).toEqual([])
})

test('普通入口先看当前版，试答不记入学生端，切回当前版不发布',async({page})=>{
  const s=await setup(page)
  await page.goto(entry)
  const main=panel(page).locator('.lesson-main-card')
  await expect(main).toContainText('原有课件的正文')
  await panel(page).getByRole('button',{name:'学习率实验'}).click()
  await expect(main.getByTestId('r19-student-lesson')).toBeVisible()
  await main.getByLabel('逐步减小').check()
  await main.getByRole('button',{name:'提交预测'}).click()
  await expect(main).toContainText('损失逐步减小')
  expect(s.trial).toEqual({lessonId:12,activityId:'predict',answer:{optionId:'a'}})
  await expect(main).not.toContainText(/我的作答历史|标记完成|反例挑战/)
  await main.getByRole('button',{name:'下一课时'}).click()
  await expect(main).toContainText('阅读材料正文')
  await main.getByRole('button',{name:'上一课时'}).click()
  await expect(main).toContainText('损失怎样变化')
  await picker(page).selectOption('21')
  await expect(publish(page)).toBeEnabled()
  await expect(main.locator('h1')).toHaveText('学习率实验')
  await picker(page).selectOption('')
  await expect(main.locator('h1')).toHaveText('学习率实验')
  await expect(publish(page)).toBeDisabled()
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})

test('切换预览清除旧课文，过期响应不能覆盖新选项，获取失败禁止发布',async({page})=>{
  const s=await setup(page)
  await page.goto(entry)
  const main=panel(page).locator('.lesson-main-card')
  await expect(main).toContainText('原有课件的正文')
  let unlock
  s.delayed=new Promise(resolve=>{unlock=resolve})
  const get=page.waitForRequest(r=>r.url().includes('/preview?') && r.url().includes('projectId=21'))
  await picker(page).selectOption('21')
  await get
  await expect(publish(page)).toBeDisabled()
  await expect(main).toHaveCount(0)
  await picker(page).selectOption('24')
  await expect(main).toContainText('人工智能基础·拓展版的正文')
  unlock()
  await expect(picker(page)).toHaveValue('24')
  s.broken=true
  await picker(page).selectOption('21')
  await expect(panel(page)).toContainText('请处理并审核课时')
  await expect(publish(page)).toBeDisabled()
  await expect(main).toHaveCount(0)
  expect(s.writes).toEqual([])
})

test('U09 V05 同一份整稿回执关联两名学生的版本、顺序和视频，拒绝无权读取',async({page,context})=>{
  const s=await setup(page)
  s.video=true
  await page.goto(entry+'&projectId=21')
  await expect(panel(page).getByRole('link',{name:'打开学习视频'})).toBeVisible()
  await publish(page).click()
  await page.getByRole('dialog').getByRole('button',{name:'取消'}).click()
  expect(s.writes).toHaveLength(0)
  expect(s.activeByClass.get(7).versionKey).toBe('saved-20')
  await confirmVersion(page)
  await expect(panel(page)).toContainText('发布成功')
  expect(s.writes.map(([path])=>path)).toEqual([base+'7'])
  expect(s.activeByClass.get(7).versionKey).toBe('saved-21')
  expect(s.activeByClass.get(8).versionKey).toBe('saved-20')
  expect(s.classes.filter(item=>item.courseOpen).map(item=>item.id)).toEqual([7,8])

  for (const [student,allowed,expected] of [['A02',7,'人工智能概述'],['B01',8,'二班内容'],['A01',null,null]]) {
    const learner=await context.newPage()
    const state=await installStudent(learner,student)
    const videoRequests=[], denied=[]
    await learner.route('**/backend/**',route=>{
      const req=route.request(),url=new URL(req.url()),path=url.pathname.replace('/backend','')
      const id=Number(url.searchParams.get('classId'))
      const ok=data=>route.fulfill({json:{code:'200',data}})
      if(path==='/teaching-classes/my') return ok(s.classes.filter(group=>group.id===allowed&&group.courseOpen))
      if(path==='/courses/5/experience'){
        if (!allowed||id!==allowed) {
          denied.push(id)
          return route.fulfill({status:403,json:{code:'403',msg:'无权限'}})
        }
        const version=s.activeByClass.get(id)
        const textbook=s.textbook(version)
        const path=textbook.flatMap(chapter=>chapter.lessons.map(({id,title})=>({id,title,unlocked:true})))
        return ok({courseId:5,classId:id,courseReleaseId:version.versionKey,overview:{title:'人工智能基础'},textbook,path})
      }
      if(path==='/lessons/11/playback'){
        videoRequests.push(id)
        return ok({lessonId:11,videoResourceId:90,status:'READY',playUrl:'https://example.test/video/11'})
      }
      if(path==='/learning-progress'&&req.method()==='GET')return ok([])
      return route.fallback()
    })
    await learner.goto('/course-learn/5?classId='+(allowed||7)+'&lessonId=11')
    if(allowed){
      await expect(learner.locator('.lesson-content')).toContainText(expected+'的正文')
      await expect(learner.getByRole('link',{name:'打开学习视频'})).toHaveAttribute('href','https://example.test/video/11')
      const outline=learner.locator('.lesson-sidebar-card')
      await expect(outline).toContainText(/概念导读[\s\S]*学习率实验[\s\S]*第二章/,{timeout:2500})
      expect(videoRequests).toEqual([allowed])
      expect(denied).toEqual([])
    } else {
      await expect(learner.getByText('当前课程或教学班不可用，请重新选择。')).toBeVisible()
      await expect(learner.locator('.lesson-content')).toHaveCount(0)
      expect(denied).toEqual([7])
      expect(videoRequests).toEqual([])
    }
    expect(state.events).toEqual([])
    expect(state.unexpected).toEqual([])
    await learner.close()
  }
  expect(s.unexpected).toEqual([])
})
