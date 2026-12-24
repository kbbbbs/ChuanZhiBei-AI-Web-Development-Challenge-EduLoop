import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures'
import { installRouteFixtures } from './helpers/full-route-fixtures'

const button = (root, name) => root.getByRole('button',{name,exact:true})
async function writesTo(page, path) {
  const writes = []
  await page.route('**/backend/'+path, route => {
    if (route.request().method() === 'GET') return route.fallback()
    writes.push({ method:route.request().method(), body:route.request().postDataJSON() })
    return route.fulfill({json:{code:'200',data:{}}})
  })
  return writes
}
test('角色和禁用一起确认，取消不写，普通改名直接保存',async({page})=>{
  await installRouteFixtures(page,'admin','light')
  const writes=await writesTo(page,'users/8')
  await page.goto('/users')
  await button(page,'编辑').click()
  const dlg=page.getByRole('dialog',{name:'编辑用户'})
  await dlg.getByRole('combobox').press('Enter')
  await page.getByRole('option',{name:'教师'}).click()
  await dlg.getByText('禁用',{exact:true}).click()
  await button(dlg,'保存').click()
  const box=page.locator('.el-message-box')
  for(const label of ['fixture-user','学生 → 教师','正常 → 禁用'])await expect(box).toContainText(label,{timeout:2200})
  await button(box,'取消').click()
  expect(writes).toEqual([])
  await button(dlg,'取消').click()
  await button(page,'编辑').click()
  await dlg.getByLabel('昵称').fill('测试昵称')
  await button(dlg,'保存').click()
  await expect(dlg).toBeHidden()
  expect(writes).toHaveLength(1)
  expect(writes[0].body).toMatchObject({nickname:'测试昵称',status:1,roleCode:'student'})
  expect(writes[0].body).not.toHaveProperty('password')
})
test('全站发布须确认，取消保留正文，一次确认一次写入',async({page})=>{
  await installTeacherFixtures(page,'teacher','light',true)
  const writes=await writesTo(page,'notices')
  await page.goto('/notices')
  await button(page,'发布通知').click()
  const dlg=page.getByRole('dialog',{name:'发布通知'})
  await dlg.getByLabel('通知标题').fill('课程答疑时间')
  await dlg.getByLabel('通知正文').fill('周五下午')
  await button(dlg,'保存').click()
  const box=page.locator('.el-message-box')
  await expect(box).toContainText('全站',{timeout:2300})
  await expect(box).toContainText('课程答疑时间')
  await button(box,'取消').click()
  expect(writes).toEqual([])
  await expect(dlg.getByLabel('通知正文')).toHaveValue('周五下午')
  await button(dlg,'保存').click()
  await button(box,'确认发布').click()
  await expect(dlg).toBeHidden()
  expect(writes).toHaveLength(1)
  expect(writes[0].body.classId).toBeNull()
})
for(const path of ['users','categories','administrative-classes','work-studies','work-study-students','teacher-applications','home-course-recommendations','profile','operation-logs','settings/models']) {
  test('紧凑页头 '+path,async({page})=>{
    await installRouteFixtures(page,'admin','dark',{dashboard:true})
    await page.goto('/'+path)
    await expect(page.locator('main h1').first()).toBeVisible()
    await expect(page.locator('.header-eyebrow,.header-description,.center-head .loops')).toHaveCount(0,{timeout:600})
    expect(await page.locator('main').evaluate(el=>el.scrollWidth-el.clientWidth)).toBeLessThanOrEqual(1)
  })
}

test('操作日志遮盖敏感参数，按 Esc 关闭后焦点回到详情',async({page})=>{
  await installRouteFixtures(page,'admin','light')
  const marker='example-value-to-mask'
  await page.route('**/backend/operation-logs*',route=>route.fulfill({json:{code:'200',data:{total:1,records:[{
    id:11,operation:'查看课程',method:'GET',url:'/courses?access_token='+marker,
    params:JSON.stringify({status:200,query:'course=5&password='+marker,headers:{Authorization:marker},info:{apiKey:marker},durationMs:7})
  }]}}}))
  await page.goto('/operation-logs')
  const trigger=button(page,'详情')
  await trigger.click()
  const dlg=page.getByRole('dialog',{name:'日志详情'})
  await expect(dlg).toContainText('course=5')
  await expect(page.locator('body')).not.toContainText(marker,{timeout:1500})
  await page.keyboard.press('Escape')
  await expect(trigger).toBeFocused()
})
test('删除通知要确认目标，取消不发请求，确认只删除一次',async({page})=>{
  await installTeacherFixtures(page,'teacher','light')
  let count=0
  await page.route('**/backend/notices*',r=>r.fulfill({json:{code:'200',data:{total:1,records:[{id:17,title:'答疑安排',status:1}]}}}))
  await page.route('**/backend/notices/17',r=>{
    if(r.request().method()==='DELETE') count++
    return r.fulfill({json:{code:'200',data:null}})
  })
  await page.goto('/notices')
  const box=page.locator('.el-message-box')
  await button(page,'删除').click()
  await expect(box).toContainText('答疑安排')
  await button(box,'取消').click()
  await expect(box).toBeHidden()
  expect(count).toBe(0)
  await button(page,'删除').click()
  await button(box,'删除通知').click()
  await expect.poll(()=>count).toBe(1)
})

for(const path of ['users','categories','administrative-classes','work-studies','work-study-students','notices']){
  test('手机列表无需横滑查看主要信息 '+path,async({page})=>{
    await page.setViewportSize({width:375,height:812})
    if(path==='notices') await installTeacherFixtures(page,'admin','light')
    else await installRouteFixtures(page,'admin','light')
    await page.goto('/'+path)
    const header=page.locator('.table-panel .el-table__header').first()
    await expect(header).toBeVisible()
    await expect.poll(()=>header.evaluate(e=>e.getBoundingClientRect().width-e.closest('.el-table').getBoundingClientRect().width),{timeout:1300}).toBeLessThanOrEqual(2)
    await expect(page.locator('.table-panel .el-pagination:visible')).toHaveCount(0)
    if (path==='users') await expect(page.locator('.el-table__row').first()).toContainText('学生')
  })
}

test('手机推荐课程在同一行组内显示原因、状态和编辑入口',async({page})=>{
  await page.setViewportSize({width:375,height:812})
  await installRouteFixtures(page,'admin','light')
  await page.route('**/backend/api/home-course-recommendations/admin',r=>r.fulfill({
    json:{code:'200',data:[{id:11,courseId:5,courseTitle:'人工智能基础',courseStatus:1,status:1,sortOrder:2,reason:'跟随样例动手试验'}]}
  }))
  await page.goto('/home-course-recommendations')
  const item=page.locator('.manage-card article').first()
  await expect(item).toContainText('跟随样例动手试验')
  await expect(item).toContainText('已上架')
  await expect(item.getByRole('switch')).toBeChecked()
  await button(item,'人工智能基础 的操作').click()
  await button(page.getByRole('dialog'),'编辑').click()
  await expect(page.getByRole('dialog',{name:'编辑首页推荐'})).toBeVisible()
})
