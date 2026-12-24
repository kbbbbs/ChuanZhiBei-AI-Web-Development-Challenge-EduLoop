import {test, expect} from './fixtures/navigation.js'
import {installRouteFixtures} from './helpers/full-route-fixtures.js'

const adminPath='/settings/services'
const roles=['generation','planning','embedding','ocr']
const row=(role,config={})=>({role,configuration:'CONFIGURED_UNVERIFIED',model:'example-'+role,
  declaredContextWindowTokens:0,adapterImplemented:true,...config})
const card=(page,role)=>page.getByTestId('capability-'+role)
const overview=page=>page.getByRole('region',{name:'平台概览'})
const inbox=page=>page.getByRole('region',{name:'教师入驻审核'})
async function setup(page,theme='light',user='admin'){
  const unexpected=await installRouteFixtures(page,user,theme,{dashboard:true})
  const s={unexpected,reads:[],writes:[],roles:roles.map(role=>row(role)),fail:new Set()}
  await page.route('**/backend/**',async route=>{
    const req=route.request(),url=new URL(req.url()),p=url.pathname.slice(8)
    const ok=data=>route.fulfill({json:{code:'200',data}})
    if(req.method()==='GET')s.reads.push({p,q:Object.fromEntries(url.searchParams)})
    else s.writes.push([req.method(),p])
    if(s.fail.has(p))return route.fulfill({status:503,json:{code:'503',msg:'internal-marker'}})
    if(p==='/api/admin/models/status')return ok(s.roles)
    if(p.endsWith('/probe'))return s.probe? s.probe(route,ok) : route.abort()
    if(p==='/courses')return ok({records:[{id:1,setupStage:'BASIC'}],total:128})
    if(p==='/teacher-applications')return ok({total:17,records:[{id:53,nickname:'王老师',reason:'教师入驻',status:0,createTime:'2026-12-10T08:42:31'}]})
    return route.fallback()
  })
  return s
}
test('M5 platform uses exact totals and safe links to the filtered queue and management lists',async({page})=>{
  const s=await setup(page)
  await page.goto('/console')
  await expect(overview(page)).toContainText('128')
  await expect(inbox(page)).toContainText('17')
  await expect(inbox(page).getByRole('link',{name:/王老师/})).toHaveAttribute('href','/teacher-applications?status=0&applicationId=53')
  await expect(inbox(page).getByRole('link',{name:/查看全部/})).toHaveAttribute('href','/teacher-applications?status=0')
  const main=page.locator('main')
  for(const path of ['users','administrative-classes','teaching-classes','courses','categories','questions','papers','homeworks','exams','operation-logs','home-course-recommendations','work-studies','notices']){
    await expect(main.locator('a[href="/'+path+'"]').first()).toBeVisible()
  }
  expect(s.reads.find(x=>x.p==='/courses').q).toMatchObject({box:'all',pageSize:'1'})
  expect(s.reads.find(x=>x.p==='/teacher-applications').q.status).toBe('0')
  expect(s.reads.filter(x=>x.p.startsWith('/api/admin/')||x.p.includes('draft')).map(x=>x.p))
    .toEqual(['/api/admin/models/status'])
  await main.getByRole('link',{name:/AI 服务管理/}).first().click()
  await expect(page).toHaveURL(/settings\/services$/)
  await expect(card(page,'ocr')).toContainText('未检测')
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
test('M5 one failed summary is not zero and retries only its own source',async({page})=>{
  const s=await setup(page)
  s.fail.add('/teacher-applications')
  await page.goto('/console')
  await expect(inbox(page)).toContainText('暂时无法读取')
  await expect(inbox(page)).not.toContainText('暂无待审核')
  await expect(overview(page)).toContainText('128')
  s.fail.clear()
  await inbox(page).getByRole('button',{name:/重试/}).click()
  await expect(inbox(page)).toContainText('王老师')
  expect(s.reads.filter(x=>x.p==='/courses')).toHaveLength(1)
  expect(s.reads.filter(x=>x.p==='/teacher-applications')).toHaveLength(2)
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
test('M5 services never read editable settings on entry and validate every role independently',async({page})=>{
  const s=await setup(page)
  s.roles=[row('generation'),row('planning',{inheritsGeneration:true}),row('embedding',{configuration:'MODEL_NOT_CONFIGURED'}),row('unknown')]
  await page.goto(adminPath)
  for(const role of roles){
    const slot=card(page,role)
    await expect(slot).toContainText('未检测')
    await expect(slot.getByRole('link',{name:/设置/})).toHaveAttribute('href','/settings/models?role='+role)
  }
  await expect(card(page,'planning')).toContainText('继承内容生成')
  await expect(card(page,'embedding')).toContainText('未配置')
  await expect(card(page,'ocr')).toContainText('缺少状态')
  await expect(card(page,'ocr').getByRole('button',{name:/检测/})).toBeDisabled()
  await expect(card(page,'embedding').getByRole('button',{name:/检测/})).toBeDisabled()
  await expect(page.locator('main a[href="/settings/assistants"]').first()).toBeVisible()
  expect(s.reads.filter(x=>x.p.startsWith('/api/admin/')).map(x=>x.p)).toEqual(['/api/admin/models/status'])
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
test('M5 timeout is isolated, repeated click does not charge twice, explicit refresh invalidates old results',async({page})=>{
  const s=await setup(page)
  const target=card(page,'ocr')
  let release
  s.probe=(r,ok)=>s.writes.length===1?r.fulfill({status:504,json:{code:'504',msg:'sensitive-marker'}}):
    new Promise(resolve=>{release=()=>resolve(ok({role:'ocr',status:'PASS',checks:[
      {name:'OCR_IMAGE',status:'PASS',latencyMs:250,detail:'sensitive-marker'}]}))})
  await page.goto(adminPath)
  await expect(target).toContainText('未检测')
  expect(s.writes).toEqual([])
  await target.getByRole('button',{name:/检测/}).click()
  await expect(target).toContainText('超时')
  await expect(page.locator('main')).not.toContainText('sensitive-marker')
  for(const role of roles.slice(0,3))await expect(card(page,role)).toContainText('未检测')
  await target.getByRole('button',{name:/重试/}).evaluate(b=>{b.click();b.click()})
  await expect.poll(()=>typeof release).toBe('function')
  await expect(target).toContainText('检测中')
  release()
  await expect(target).toContainText('检测通过')
  await expect(target).toContainText('250')
  await expect(page.locator('main')).not.toContainText('sensitive-marker')
  expect(s.writes).toEqual(Array(2).fill(['POST','/api/admin/models/ocr/probe']))
  s.roles[3]=row('ocr',{model:'new-ocr'})
  await page.getByRole('button',{name:'刷新配置状态'}).click()
  await expect(target).toContainText('new-ocr')
  await expect(target).toContainText('未检测')
  expect(s.unexpected).toEqual([])
})
test('M5 reports a missing status service, recovers without probing and refuses wrong-role success',async({page})=>{
  const s=await setup(page)
  s.fail.add('/api/admin/models/status')
  await page.goto(adminPath)
  await expect(page.getByRole('alert')).toContainText('无法读取')
  await expect(page.locator('main')).not.toContainText('internal-marker')
  s.fail.clear()
  await page.getByRole('button',{name:'刷新配置状态'}).click()
  await expect(card(page,'planning')).toContainText('example-planning')
  s.probe=(_,ok)=>ok({role:'ocr',status:'PASS',checks:[{name:'OCR_IMAGE',status:'PASS'}]})
  await card(page,'planning').getByRole('button',{name:/检测/}).click()
  await expect(card(page,'planning')).toContainText('无法核对')
  await expect(card(page,'ocr')).toContainText('未检测')
  expect(s.writes).toEqual([['POST','/api/admin/models/planning/probe']])
  expect(s.unexpected).toEqual([])
})
for (const role of ['teacher','student'])test('M5 admin center unavailable to '+role,async({page})=>{
  const s=await setup(page,'light',role)
  await page.goto(adminPath)
  await expect(page).toHaveURL(/console$/)
  await expect(page.locator('.role-dashboard h1')).toBeVisible()
  expect(s.reads.some(x=>x.p.startsWith('/api/admin/'))).toBe(false)
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
for(const [width,theme] of [[375,'dark'],[1440,'light']])test('M5 centers support '+width,async({page},info)=>{
  const s=await setup(page,theme)
  await page.setViewportSize({width,height:940})
  for(const [path,name] of [['/console','operations'],[adminPath,'services']]){
    await page.goto(path)
    await expect(name==='operations'?inbox(page):card(page,'ocr')).toBeVisible()
    if(width===375){
      await expect(page.locator('.app-topbar').getByRole('button',{name:'打开智能助手'})).toBeVisible()
      await expect(page.locator('.agent-floating-launcher')).not.toBeVisible()
    }
    await page.screenshot({path:info.outputPath(name+'.png'),animations:'disabled'})
    expect(await page.locator('main').evaluate(m=>m.scrollWidth-m.clientWidth)).toBeLessThanOrEqual(1)
  }
  expect(s.writes).toEqual([])
  expect(s.unexpected).toEqual([])
})
