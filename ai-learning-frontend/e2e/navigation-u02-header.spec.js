import { test, expect } from './fixtures/navigation.js'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

for (const [role, group, name, count] of [
  ['teacher','题库与试卷','考试卷管理',15],
  ['student','课程学习','课时进度',13],
  ['admin','AI 服务管理','模型设置',21],
]) {
  test(role+' 全宽导航仅点击展开，支持搜索和焦点返回', async ({ page }, info) => {
    await installRouteFixtures(page,role,'light',{ dashboard:true })
    await page.setViewportSize({width:1366,height:768})
    await page.goto('/console')
    const bar=page.locator('.app-topbar')
    const trigger=bar.getByRole('button',{name:group,exact:true})
    const panel=page.locator('#workspace-panel')
    await expect(trigger).toBeVisible({timeout:5000})
    await trigger.hover()
    await expect(panel).toBeHidden()
    await trigger.click()
    await expect(panel.getByRole('link',{name,exact:true})).toBeVisible()
    expect((await panel.boundingBox()).width).toBeGreaterThanOrEqual(1365)
    await page.screenshot({ path:info.outputPath('menu-'+role+'.png'), animations:'disabled' })
    await trigger.click()
    await expect(panel).toBeHidden()
    await trigger.press('Space')
    await expect(panel.getByRole('link').first()).toBeFocused()
    await page.keyboard.press('Escape')
    await expect(trigger).toBeFocused()
    await page.keyboard.press('Alt+m')
    const search=panel.getByPlaceholder('搜索页面')
    await expect(search).toBeFocused()
    await expect(panel.getByRole('link')).toHaveCount(count)
    await search.fill('没有这个页面')
    await expect(panel.getByRole('link')).toHaveCount(0)
    await search.fill(name)
    await expect(panel.getByRole('link',{name,exact:true})).toBeVisible()
    await page.mouse.click(20,750)
    await expect(panel).toBeHidden()
    await page.setViewportSize({width:375,height:812})
    await bar.getByRole('button',{name:'打开导航菜单'}).click()
    await panel.getByRole('button',{name:group,exact:true}).click()
    await expect(panel.getByRole('link',{name,exact:true})).toBeVisible()
    expect((await panel.boundingBox()).width).toBeGreaterThanOrEqual(374)
    await page.screenshot({path:info.outputPath('mobile-'+role+'.png'),animations:'disabled'})
  })
}

test('同一答题页区分作业和正式考试，正式考试隐藏全局入口', async({page})=>{
  await installRouteFixtures(page,'student','light',{dashboard:true})
  await page.route('**/backend/api/**', route=>{
    const path=new URL(route.request().url()).pathname
    if(!/\/(?:exams|homeworks|submissions|homework-submissions)\//.test(path))return route.fallback()
    return route.fulfill({json:{code:'200',data:{id:17, name:'课程测试', duration:40, startedAt:new Date().toISOString(),answers:[]}}})
  })
  await page.goto('/exam-taking/17?assessmentType=HOMEWORK')
  await expect(page.getByRole('button',{name:'打开导航菜单'})).toBeVisible()
  await expect(page.locator('.breadcrumbs [aria-current="page"]')).toHaveText('作业作答')
  await page.goto('/exam-taking/17')
  await expect(page.locator('#main-content')).toBeVisible()
  await expect(page.getByRole('timer')).toBeVisible()
  await expect(page.getByText(/到时自动交卷/)).toBeVisible({timeout:1800})
  await page.keyboard.press('Alt+m')
  await expect(page.locator('.app-topbar, .agent-floating-launcher, #workspace-panel')).toHaveCount(0)
  await page.goto('/my-exams')
  await expect(page.locator('.desktop-nav')).toBeVisible()
})

for(const role of ['teacher','student','admin']) test(role+' 断点、长用户名、连续切换与减弱动画', async({page})=>{
  await installRouteFixtures(page,role,'dark',{dashboard:true})
  await page.emulateMedia({reducedMotion:'reduce'})
  await page.goto('/console')
  const top=page.locator('.app-topbar')
  await expect(top).toBeVisible()
  await page.evaluate(async()=>{
    const {useUserStore}=await import('/src/store/user.js')
    useUserStore().nickname='一个名字非常长的用户'
  })
  for(const width of [1440,1301,1151,1080,1024,1023,768,481,375,320]) {
    await page.setViewportSize({width,height:752})
    await expect(top.locator('.desktop-nav')).toHaveCount(width>=1024 ? 1 : 0)
    await page.evaluate(()=>document.fonts.ready)
    const extra=await top.locator('.bar-line').evaluate(el=>el.scrollWidth-el.clientWidth)
    expect(extra,'width='+width).toBeLessThanOrEqual(1)
  }
  await page.setViewportSize({width:1366,height:768})
  const groups=top.locator('.group-trigger')
  await groups.first().click()
  await groups.nth(1).click()
  await expect(groups.first()).toHaveAttribute('aria-expanded','false')
  await expect(groups.nth(1)).toHaveAttribute('aria-expanded','true')
  // The common reduced-motion stylesheet uses a .01ms event-compatible duration.
  await expect(top.locator('.menu-layer')).toHaveCSS('transition-property','none')
  await expect(top.locator('.menu-group')).toHaveCount(1)
  await page.keyboard.press('Escape')
  await expect(groups.nth(1)).toBeFocused()
})
