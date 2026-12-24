import { test, expect } from '@playwright/test'

const roles = ['generation', 'planning', 'embedding', 'ocr']
const modelPath = '/settings/models'
const assistantPath = '/settings/assistants'
const roleCard = (page, name) => page.getByRole('article', {name,exact:true})

async function setup(page) {
  const active = roles.map(role=>({role,adapterImplemented:true,configuration:'CONFIGURED_UNVERIFIED',model:'server-'+role}))
  const settings = {editableRevision:'new',activeRevision:'v1',roles:Object.fromEntries(roles.map(role=>[role,{
    model:'draft-'+role,baseUrl:'https://example.invalid/v1',enabled:true,secretConfigured:true,timeoutSeconds:12,
    inheritFrom:role==='planning'?'generation':null,configuration:'CONFIGURED_UNVERIFIED',
  }]))}
  const state = {writes:[],summaries:0,active}
  await page.addInitScript(()=>{
    localStorage.setItem('token','synthetic-m5')
    localStorage.setItem('userId','7')
    localStorage.setItem('roleCode','admin')
  })
  await page.route('**/backend/api/**',async route=>{
    const path = new URL(route.request().url()).pathname.slice('/backend/api'.length)
    const ok=data=>route.fulfill({json:{code:'200',data}})
    const timeout=()=>route.fulfill({status:504,json:{code:'504',msg:'INTERNAL_DIAGNOSTICS_NOT_FOR_DISPLAY'}})
    if (route.request().method()!=='GET') state.writes.push(path)
    if(path==='/setup/status')return ok({state:'READY'})
    if(path==='/admin/settings/models')return ok(settings)
    if(path==='/admin/models/status')return ok(state.active)
    if(path==='/admin/models/ocr/probe'){
      if (state.writes.filter(x=>x===path).length===1)return timeout()
      return ok({role:'ocr',status:'PASS',checks:[{name:'OCR_IMAGE',status:'PASS',detail:'OK',latencyMs:42}]})
    }
    if(path==='/admin/models/generation/probe')return ok({
      role:state.wrongRole?'planning':'generation',status:'PASS',
      checks:['TEXT','JSON_OBJECT','STREAM','CONTEXT_SAMPLE'].map(name=>({
        name,status:'PASS',detail:'INTERNAL_DIAGNOSTICS_NOT_FOR_DISPLAY',latencyMs:8,
      })),
    })
    if(path==='/admin/settings/models/probe')return ok({role:'ocr',status:'PASS',checks:[]})
    if(path==='/agent/definitions')return ok([{
      id:8,code:'teacher_assistant',name:'教学助手',status:1,enabledTools:'["courses","course_search","retired_search"]',
      systemPrompt:'NOT_FOR_SUMMARY',model:null,
    }])
    if(path==='/agent/definitions/8/tool-summary'){
      state.summaries++
      if(state.failTools)return timeout()
      return ok({definitionId:8,enabled:true,declaredCount:3,unregisteredCount:1,reads:['course_search','learning_analysis_report'],plans:[]})
    }
    return route.fallback()
  })
  return state
}

test('M5 active OCR timeout retries the active service, never a draft or another capability',async({page},info)=>{
  const state=await setup(page)
  await page.goto(modelPath+'?role=ocr')
  const ocr=roleCard(page,'OCR 识别')
  await expect(ocr).toBeVisible()
  expect(state.writes).toEqual([])
  await roleCard(page,'内容生成').getByRole('button',{name:'探测当前生效配置'}).click()
  await ocr.getByRole('button',{name:'探测当前生效配置'}).click()
  await ocr.getByRole('button',{name:'重新探测'}).click()
  await expect.poll(()=>state.writes).toEqual(['/admin/models/generation/probe','/admin/models/ocr/probe','/admin/models/ocr/probe'])
  await expect(ocr).toContainText('探测对象：当前生效配置')
  await expect(roleCard(page,'内容生成')).toContainText('探测通过')
  await expect(roleCard(page,'Agent 规划')).toContainText('未探测')
  await expect(roleCard(page,'语义向量')).toContainText('未探测')
  await page.getByRole('button',{name:'刷新',exact:true}).click()
  await expect(ocr).toContainText('未探测')
  expect(state.writes).toHaveLength(3)
  await page.screenshot({path:info.outputPath('model.png')})
})

test('M5 model link focuses one role, missing status stays unknown and timeout never exposes raw diagnostics',async({page})=>{
  const state=await setup(page)
  state.active=state.active.filter(row=>row.role!=='embedding')
  await page.setViewportSize({width:375,height:812})
  await page.goto(modelPath+'?role=ocr')
  const ocr=roleCard(page,'OCR 识别')
  await expect(ocr).toBeFocused()
  await expect(ocr).toBeInViewport()
  expect(state.writes).toEqual([])
  const embedding=page.getByRole('row',{name:/语义向量/})
  await expect(embedding).toContainText('状态缺失')
  await ocr.getByRole('button',{name:'探测当前生效配置'}).click()
  await expect(ocr).toContainText('超时')
  await expect(page.locator('body')).not.toContainText('INTERNAL_DIAGNOSTICS_NOT_FOR_DISPLAY')
  await expect(ocr).not.toContainText('未探测')
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
})

test('M5 tool summary separates saved declarations from resolved tools, without execution',async({page},info)=>{
  const state=await setup(page)
  await page.setViewportSize({width:375,height:812})
  await page.goto(assistantPath)
  const inspect=page.getByRole('button',{name:'核对工具',exact:true})
  await expect(inspect).toBeVisible()
  expect(state.summaries).toBe(0)
  await inspect.click()
  const dialog=page.getByRole('dialog',{name:'教学助手 · 工具核对'})
  await expect(dialog).toContainText('定义中填写了 3 项')
  await expect(dialog).toContainText('1 项未注册')
  await expect(dialog).toContainText('learning_analysis_report')
  await expect(dialog).not.toContainText('NOT_FOR_SUMMARY')
  await expect(dialog).not.toContainText('retired_search')
  await expect(dialog).toContainText('学生')
  await page.screenshot({path:info.outputPath('assistant-tools.png'),animations:'disabled'})
  expect(state.writes).toEqual([])
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
})

test('M5 tool failures retry only the definition check',async({page})=>{
  const state=await setup(page)
  state.failTools=true
  await page.goto(assistantPath)
  await page.getByRole('button',{name:'核对工具'}).click()
  const dialog=page.getByRole('dialog',{name:'教学助手 · 工具核对'})
  await expect(dialog).toContainText('工具目录暂不可用')
  state.failTools=false
  await dialog.getByRole('button',{name:'重新核对'}).click()
  await expect(dialog).toContainText('course_search')
  expect(state.summaries).toBe(2)
  expect(state.writes).toEqual([])
})

test('M5 service overview opens the chosen settings card and protects unsaved changes',async({page})=>{
  const state=await setup(page)
  await page.goto('/settings/services')
  await page.getByTestId('capability-ocr').getByRole('link').click()
  const ocr=roleCard(page,'OCR 识别')
  await expect(ocr).toBeFocused()
  await ocr.getByLabel('模型名称').fill('saved-later')
  await page.getByRole('button',{name:'返回服务总览'}).click()
  await page.getByRole('button',{name:'继续编辑'}).click()
  await expect(ocr.getByLabel('模型名称')).toHaveValue('saved-later')
  await page.getByRole('button',{name:'返回服务总览'}).click()
  await page.getByRole('button',{name:'放弃修改',exact:true}).click()
  await expect(page).toHaveURL(/settings\/services$/)
  expect(state.writes).toEqual([])
})

test('M5 active results for another role cannot be shown as passing or display diagnostic text',async({page})=>{
  const state=await setup(page)
  state.wrongRole=true
  await page.goto(modelPath+'?role=generation')
  const role=roleCard(page,'内容生成')
  await role.getByRole('button',{name:'探测当前生效配置'}).click()
  await expect(role).toContainText('无法核对')
  await expect(role).not.toContainText('探测通过')
  state.wrongRole=false
  await role.getByRole('button',{name:'重新探测'}).click()
  await expect(role).toContainText('探测通过')
  await expect(page.locator('body')).not.toContainText('INTERNAL_DIAGNOSTICS_NOT_FOR_DISPLAY')
})
