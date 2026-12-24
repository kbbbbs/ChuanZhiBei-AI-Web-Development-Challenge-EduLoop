import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures'
import { installStudentFixtures } from './helpers/full-route-student-fixtures'

test('访客登录聚焦表单，保留站内目标和参数', async ({page})=>{
  await installRouteFixtures(page,null,'light')
  await page.route('**/backend/auth/login',r=>r.fulfill({json:{code:'200',data:{id:2,userId:2,username:'student',roleCode:'student',token:'synthetic-route-token'}}}))
  await page.goto('/login?redirect='+encodeURIComponent('/profile?from=trial'))
  await expect(page.locator('.auth-panel h1')).toBeVisible()
  await expect(page.locator('.auth-story,.auth-description')).toHaveCount(0,{timeout:1200})
  await page.getByPlaceholder('请输入用户名').fill('student')
  await page.locator('input[type=password]').fill(crypto.randomUUID())
  await page.getByRole('button',{name:'登录',exact:true}).click()
  await expect(page).toHaveURL(/profile\?from=trial$/)
})
for(const teacher of [true,false]) test('注册表单按当前角色提交 '+teacher, async({page})=>{
  await installRouteFixtures(page,null,'light')
  const bodies=[]
  await page.route(/\/backend\/(teacher-applications|auth\/register)$/,route=>{
    const {reason}=route.request().postDataJSON()
    bodies.push({path:new URL(route.request().url()).pathname, reason})
    return route.fulfill({json:{code:'200',data:{}}})
  })
  await page.goto('/register')
  await page.getByText('教师入驻申请',{exact:true}).click()
  await page.getByPlaceholder(/请填写授课方向/).fill('教师申请材料')
  if(!teacher) await page.getByText('学生注册',{exact:true}).click()
  await page.getByPlaceholder('请输入用户名').fill('example-user')
  await page.getByPlaceholder('请输入昵称').fill('示例用户')
  const synthetic=crypto.randomUUID()
  for(const field of await page.locator('input[type=password]').all())await field.fill(synthetic)
  await page.getByRole('button',{name:teacher?'提交申请':'注册',exact:true}).click()
  if(teacher) await expect(page.getByRole('heading',{name:'申请已提交'})).toBeVisible({timeout:2600})
  else await expect(page).toHaveURL(/\/login$/)
  expect(bodies).toEqual([{path:teacher?'/backend/teacher-applications':'/backend/auth/register',reason:teacher?'教师申请材料':undefined}])
})
test('论文来源失败可带原词转本地',async({page})=>{
  await installStudentFixtures(page,'student','light')
  const reads=[]
  await page.route('**/backend/api/paper/search*',r=>{
    const q=new URL(r.request().url()).searchParams
    reads.push([q.get('keyword'),q.get('source')])
    return r.fulfill({json:q.get('source')==='local'?{code:'200',data:[]}:{code:'503',msg:'来源暂时不可用'}})
  })
  await page.goto('/paper-search?keyword=gradient')
  await page.getByRole('button',{name:'改用本地检索'}).click({timeout:3300})
  await expect.poll(()=>reads).toEqual([['gradient','arxiv'],['gradient','local']])
})
test('手机旧链接保留查询，会话记录按需展开',async({page})=>{
  await installStudentFixtures(page,'student','light')
  await page.setViewportSize({width:375,height:812})
  await page.goto('/agent-chat?from=lesson')
  await expect(page).toHaveURL(/knowledge-base\?from=lesson$/)
  const sessions=page.locator('.session-list')
  await expect(page.getByRole('button',{name:'会话记录'})).toBeVisible()
  await expect(sessions).toBeHidden({timeout:1500})
  await page.getByRole('button',{name:'会话记录'}).click()
  await expect(sessions).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(sessions).toBeHidden()
})
