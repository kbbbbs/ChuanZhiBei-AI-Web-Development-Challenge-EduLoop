import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'
import { setup } from './helpers/interactive-lesson-fixtures.js'

test('教师浅色导航保留搜索和面板开关，班级页助手不遮挡正文', async ({ page }) => {
  await page.setViewportSize({ width: 1366, height: 860 })
  await installRouteFixtures(page, 'teacher', 'light', { dashboard: true })
  await page.goto('/teaching-classes?courseId=5')
  const header = page.locator('.app-topbar')
  await expect(header).toHaveCSS('background-image', 'none')
  await header.getByRole('button',{name:'搜索页面'}).click()
  await expect(header.getByPlaceholder('搜索页面')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(page.locator('#workspace-panel')).toBeHidden()
  await expect(page.locator('.app-topbar').getByRole('button', {name:'打开智能助手'})).toBeVisible()
  await expect(page.locator('.agent-floating-launcher')).toHaveCount(0)
  await page.setViewportSize({width:375,height:812})
  await expect(page.locator('.brand-link')).toBeVisible()
  await page.getByRole('button',{name:'打开导航菜单'}).click()
  const title = page.locator('#workspace-panel .nav-item[aria-current=page]')
  await expect(title).toHaveText('教学班管理')
  await expect.poll(()=>title.evaluate(el => el.scrollWidth <= el.clientWidth+1)).toBe(true)
})

test('教师在题库和资料页面都有固定的助手入口，末行可直接操作',async({page})=>{
  await installRouteFixtures(page,'teacher','light',{dashboard:true})
  await page.setViewportSize({width:375,height:812})
  for(const route of ['learning-content/templates','courses/5/chapters']){
    await page.route('**/backend/'+route, r=>r.fulfill({json:{code:'200',data:[]}}))
  }
  for(const path of ['/questions?courseId=5','/courses/5?tab=materials']){
    await page.goto(path)
    await expect(page.locator('.app-topbar').getByRole('button',{name:'打开智能助手'})).toBeVisible()
    await expect(page.locator('.agent-floating-launcher')).toHaveCount(0)
  }
})

test('学生阅读时只使用课时内问答', async ({ page }) => {
  await setup(page)
  await page.goto('/course-learn/5?classId=7&lessonId=42')
  await expect(page.getByTestId('r19-student-lesson')).toBeVisible({timeout:15000})
  await expect(page.locator('.lesson-item.active .lesson-number')).toHaveCount(0)
  await expect(page.locator('.agent-floating-launcher')).toHaveCount(0)
})
