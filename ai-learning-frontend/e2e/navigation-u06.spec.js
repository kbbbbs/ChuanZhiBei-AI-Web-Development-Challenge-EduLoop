import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'
import { installStudentFixtures } from './helpers/full-route-student-fixtures.js'

const button = (scope, name) => scope.getByRole('button', {name, exact:true})
const ok = (route, data) => route.fulfill({json:{code:'200',data}})
const shot = async (page, info, name) => {
  await page.evaluate(() => document.fonts.ready)
  await page.screenshot({path:info.outputPath(name+'.png'), animations:'disabled'})
  expect(await page.locator('html, main, .workspace-page').evaluateAll(nodes =>
    nodes.filter(n=>n.clientWidth + 1 < n.scrollWidth).map(n=>n.className))).toEqual([])
}

async function attempt(page, { homework = false, seconds = 1200, fail = false } = {}) {
  await installRouteFixtures(page,'student','light',{dashboard:true})
  const state = {submits:[], saves:[], fail}
  const base = homework ? 'homeworks' : 'exams'
  const draft = homework ? 'homework-submissions' : 'submissions'
  const work = { id:17, name:'人工智能基础 · 迭代与收敛', endTime:'2099-01-01', durationMinutes:homework ? null : 60 }
  await page.route('**/backend/api/**', route => {
    const req = route.request(), path = new URL(req.url()).pathname.replace('/backend/api/','')
    if(path===base+'/17') return ok(route,work)
    if(path===base+'/17/submissions/start') return ok(route,{id:35})
    if(path===draft+'/35/student') return ok(route,{
      id:35, startedAt:new Date(Date.now()-(3600-seconds)*1000).toISOString(), status:'IN_PROGRESS',
      answers:Array.from({length:10},(_,i)=>({ id:i+50, paperQuestionId:i+100,
        questionType:'SHORT_ANSWER', questionContent:'请解释学习率对实验结果的影响。', score:10 }))
    })
    if(path===draft+'/35/answers') {
      state.saves.push(req.postDataJSON().answers[0].answerContent)
      return ok(route,{})
    }
    if([draft+'/35/auto-submit', draft+'/35/submit'].includes(path)) {
      state.submits.push(path)
      if (state.fail) return route.fulfill({json:{code:'503',msg:'暂时不可用'}})
      return ok(route,{})
    }
    return route.fallback()
  })
  await page.goto('/exam-taking/17'+(homework?'?assessmentType=HOMEWORK':''))
  return state
}

test('U06 只设截止时间时，作业可暂存，关闭菜单和取消交卷后保留输入', async ({page},info) => {
  await page.setViewportSize({width:375,height:812})
  const state=await attempt(page,{homework:true})
  const input=page.getByRole('textbox',{name:'第 1 题答案',exact:true})
  await expect(input).toBeEditable()
  await expect(page.locator('.exam-side')).toContainText('截止时间')
  await expect(page.locator('.screen-switch-status')).toHaveCount(0)
  await input.fill('保留这些文字')
  await button(page,'打开导航菜单').click()
  await page.keyboard.press('Escape')
  await button(page,'提交作业').click()
  await button(page,'取消').click()
  await expect(input).toHaveValue('保留这些文字')
  await button(page,'暂存答案').click()
  await expect.poll(()=>state.saves.at(-1)).toBe('保留这些文字')
  expect(state.submits).toEqual([])
  await shot(page,info,'P44-homework')
})

test('U06 考试在确认打开期间到时，只有一次自动交卷，网络失败保留输入', async ({page},info) => {
  await page.setViewportSize({width:1366,height:768})
  await page.clock.install()
  const state=await attempt(page,{seconds:39,fail:true})
  const input=page.getByRole('textbox',{name:'第 1 题答案',exact:true})
  await input.fill('未提交内容')
  await button(page,'提交试卷').click()
  await expect(button(page,'取消')).toBeVisible()
  await page.clock.fastForward(41000)
  await expect.poll(()=>state.submits).toEqual(['submissions/35/auto-submit'])
  await expect(button(page,'取消')).toHaveCount(0)
  await expect(input).toHaveValue('未提交内容')
  await expect(page.locator('.exam-side')).toContainText('提交失败')
  await shot(page,info,'P44-retry')
  state.fail=false
  await button(page,'重试提交').click()
  await expect(page).toHaveURL(/my-exams/)
  expect(state.submits).toEqual(['submissions/35/auto-submit','submissions/35/auto-submit'])
})

test('U06 窄屏答题卡跳至末题，计时、规则、暂存与提交仍然可见', async ({page},info)=>{
  await page.setViewportSize({width:320,height:750})
  await attempt(page)
  await button(page,'第 10 题，未答').click()
  await expect(page.locator('#question-59')).toBeInViewport()
  await expect(page.getByRole('timer')).toBeInViewport()
  await expect(page.locator('.screen-switch-status')).toBeInViewport()
  await expect(button(page,'暂存答案')).toBeInViewport()
  await shot(page,info,'P44-exam')
})

test('U06 岗位状态读取期间及失败后均不允许申请，重试后仅能申请一次',async({page},info)=>{
  await page.setViewportSize({width:375,height:812})
  await installStudentFixtures(page,'student','dark',true)
  let release, attempts=0, writes=0
  const pending=new Promise(r=>{release=r})
  await page.route('**/backend/work-studies/my-applications*',async route=>{
    if(attempts++)return ok(route,{records:[],total:0})
    await pending
    return route.fulfill({json:{code:'503'}})
  })
  await page.route('**/backend/work-studies/apply', route=>{writes++;return ok(route,{})})
  await page.goto('/work-study-jobs')
  const apply=button(page,'申请岗位')
  await expect(apply).toBeDisabled({timeout:2200})
  release()
  await expect(page.getByText('申请状态未加载')).toBeVisible()
  await expect(apply).toBeDisabled()
  await button(page,'重新加载').click()
  await apply.click()
  await expect(button(page,'已申请')).toBeDisabled()
  expect(writes).toBe(1)
  await shot(page,info,'P48')
})

test('U06 同课选课和进入图谱分开，选课后可修改',async({page},info)=>{
  await installStudentFixtures(page,'student','light',true)
  await page.goto('/knowledge-graph')
  const open=button(page,'打开图谱')
  await expect(open).toBeDisabled()
  await page.getByRole('combobox',{name:'图谱课程'}).click()
  await page.getByRole('option',{name:'浏览器测试课程'}).click()
  await expect(open).toBeEnabled()
  await expect(page).toHaveURL(/knowledge-graph$/)
  await shot(page,info,'P14')
})

test('U06 作业和考试单页只展示安排，未到开放时间不能进入',async({page},info)=>{
  await installRouteFixtures(page,'student','dark',{dashboard:true})
  await page.setViewportSize({width:375,height:812})
  for (const [path,label] of [['/my-homeworks','作业'],['/my-exams','考试']]) {
    await page.goto(path)
    const list=page.getByRole('region',{name:label+'列表'})
    await expect(button(list,'开始'+label)).toBeEnabled()
    await shot(page,info,'P42-43-'+label)
    await expect(page.locator('.metric-grid,.el-pagination:visible')).toHaveCount(0)
  }
})

test('U06 推荐理由仅显示一次，四个类别均可单独查看，失效目标有说明',async({page},info)=>{
  await installStudentFixtures(page,'student','light')
  await page.setViewportSize({width:375,height:812})
  const types = {course:'课程',lesson:'课时',exercise:'练习',paper:'论文'}
  await page.route('**/backend/api/recommendations/my*',route=>ok(route,{
    items:Object.keys(types).map(type=>({type, id:type, title:types[type]+'示例', reason:'适合复习'+types[type],score:90})),
  }))
  await page.goto('/recommendation')
  await expect(page.locator('.recommendation-page article')).toHaveCount(4)
  await shot(page,info,'P47')
  for (const label of Object.values(types)) {
    await page.getByRole('radio',{name:label,exact:true}).check()
    await expect(page.locator('.recommendation-page article')).toHaveCount(1)
    await expect(page.getByText('适合复习'+label,{exact:true})).toHaveCount(1)
    await expect(page.locator('.recommendation-page article')).toContainText('暂不可用')
  }
})

test('U06 拒绝原因与劳务详情互斥，仅通过的岗位能查看金额', async({page},info)=>{
  await installStudentFixtures(page,'student','light')
  const rows=[0,1,2].map(status=>({id:status+1, jobName:'岗位'+status, auditStatus:status, workHours:10, totalAmount:200+status,rejectReason:'岗位已满'}))
  await page.route('**/backend/work-studies/my-applications*',route=>{
    const filter=new URL(route.request().url()).searchParams.get('auditStatus')
    return ok(route,rows.filter(row=>filter==null || String(row.auditStatus)===filter))
  })
  await page.goto('/my-work-study')
  await expect(page.getByText('岗位1')).toBeVisible()
  await shot(page,info,'P49')
  for(const label of ['待审核','已通过','已拒绝','全部']) {
    await page.getByRole('tab',{name:label}).click()
    await expect(page.locator('.my-work-study article')).toHaveCount(label==='全部'?3:1)
    if(label==='已通过') {
      await page.getByText('劳务详情').click()
      await expect(page.getByText('劳务费 201 元')).toBeVisible()
    }
    if(label==='已拒绝') {
      await page.getByText('拒绝原因').click()
      await expect(page.getByText('岗位已满')).toBeVisible()
    }
    await expect(page.locator('.my-work-study')).not.toContainText(/200 元|202 元/)
  }
})

test('U06 只读成绩保留未知满分和已知记录，失败来源不参与概览', async({page},info)=>{
  await installRouteFixtures(page,'student','light',{dashboard:true})
  await page.route('**/backend/api/homework-submissions?*',route=>ok(route,[{id:3,homeworkId:4,homeworkName:'第一章作业',status:2,totalScore:13}]))
  await page.route('**/backend/api/submissions?*',route=>route.fulfill({json:{code:'503'}}))
  await page.goto('/my-grades')
  await expect(page.getByText('考试成绩未加载')).toBeVisible()
  await shot(page,info,'P46')
  await expect(page.getByRole('region',{name:'成绩概览'})).toHaveCount(0)
  await expect(page.getByRole('region',{name:'成绩记录'})).toContainText('第一章作业')
  await expect(page.getByRole('region',{name:'成绩记录'})).toContainText('13 / 未知')
})

for (const homework of [true,false]) test('U06 '+(homework?'作业':'考试')+' 手动提交须先明确确认且仅交一次',async({page})=>{
  const state=await attempt(page,{homework})
  const action=homework?'提交作业':'提交试卷'
  await page.getByRole('textbox',{name:'第 1 题答案',exact:true}).fill('本次应提交的答案')
  await button(page,action).click()
  const dialog=page.locator('.el-message-box')
  await expect(dialog).toContainText('人工智能基础 · 迭代与收敛')
  expect(state.submits).toEqual([])
  await button(dialog,action).click()
  await expect(page).toHaveURL(homework?/my-homeworks/:/my-exams/)
  expect(state.submits).toEqual([homework?'homework-submissions/35/submit':'submissions/35/submit'])
  if(homework)expect(state.saves.at(-1)).toBe('本次应提交的答案')
})

test('U06 试卷信息读取失败时不创建答卷，保留安全返回入口', async ({page})=>{
  await installRouteFixtures(page,'student','light',{dashboard:true})
  const calls=[]
  await page.route('**/backend/api/exams/21*',route=>{
    calls.push(route.request().method())
    return route.fulfill({json:{code:'503'}})
  })
  await page.goto('/exam-taking/21')
  await expect(page.getByText('试卷未加载')).toBeVisible()
  await page.getByRole('link',{name:'返回我的考试'}).click()
  await expect(page).toHaveURL(/my-exams/)
  expect(calls).toEqual(['GET'])
})

test('U06 作业满开放周期不另计个人限时，临近截止已暂存的答案不在到时重复写入',async({page})=>{
  await page.clock.install()
  await installRouteFixtures(page,'student','light',{dashboard:true})
  const calls=[]
  await page.route('**/backend/api/**',route=>{
    const path=new URL(route.request().url()).pathname.replace('/backend/api/','')
    if(path==='homeworks/12')return ok(route,{id:12,name:'本周作业',durationMinutes:2880,
      startTime:new Date(Date.now()-172390000).toISOString(),endTime:new Date(Date.now()+410000).toISOString()})
    if(path==='homeworks/12/submissions/start')return ok(route,{id:14})
    if(path==='homework-submissions/14/student')return ok(route,{id:14,startedAt:new Date().toISOString(),answers:[{
      id:1,paperQuestionId:1,questionType:'SHORT_ANSWER',questionContent:'问题',score:10,
    }]})
    if(path.startsWith('homework-submissions/14/')) {
      calls.push(path.split('/').at(-1))
      return ok(route,{})
    }
    return route.fallback()
  })
  await page.goto('/exam-taking/12?assessmentType=HOMEWORK')
  await expect(page.locator('.timer-label')).toContainText('截止时间')
  await page.getByRole('textbox',{name:'第 1 题答案'}).fill('已保存的作业')
  await button(page,'暂存答案').click()
  await expect(page.getByTestId('answer-save-status')).toContainText('已自动保存')
  await page.clock.fastForward(420000)
  await expect(page).toHaveURL(/my-homeworks/)
  expect(calls).toEqual(['answers','submit'])
})

for (const [resourceId,target] of [[12,'assigned'],[13,'old']]) test('U06 video_url 只使用匹配的播放地址，保留当前班级快照 '+target, async({page})=>{
  const unexpected=await installStudentFixtures(page,'student','light',true)
  await page.route('**/backend/chapters/11/lessons*',route=>ok(route,[
    {id:41,title:'测试课时',resourceType:'video_url',videoResourceId:12,videoUrl:'https://example.invalid/old'}
  ]))
  const reads=[]
  await page.route('**/backend/lessons/41/playback*',route=>{
    reads.push(new URL(route.request().url()).searchParams.get('classId'))
    return ok(route,{status:'READY',lessonId:41,videoResourceId:resourceId,playUrl:'https://example.invalid/assigned'})
  })
  await page.goto('/course-learn/5?classId=7&lessonId=41')
  const link=page.getByRole('link',{name:'打开学习视频'})
  await expect(link).toHaveAttribute('href','https://example.invalid/'+target,{timeout:6000})
  await expect(link).toHaveAttribute('rel',/noopener/)
  expect(reads).toEqual(['7'])
  expect(unexpected).toEqual([])
})
