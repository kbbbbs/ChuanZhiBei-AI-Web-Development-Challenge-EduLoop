import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

// The same course and paper fixtures make before/after checks reproducible.
export async function sample(page) {
  await installTeacherFixtures(page, 'teacher', 'light', true)
  const papers = ['考试二 · 目标函数与训练曲线', '考试一 · 评价、搜索与关系推理', '随堂测验 · 梯度下降的步长与损失变化'].map((title,i) => ({
    id:1010104-i, title, courseId:5, totalScore:100, duration:45, status:i===2?0:1, snapshotStatus:i===2?'DRAFT':'FROZEN',
  }))
  await page.route('**/backend/api/papers*', route=>route.fulfill({json:{code:'200',data:{
    records:papers,content:papers,total:3,totalElements:3,
  }}}))
  await page.goto('/papers?courseId=5')
  await expect(page.getByText(papers[0].title,{exact:false}).first()).toBeVisible()
}

for(const width of [1366,375]) test('卷库试用基线 '+width, async({page},info)=>{
  await page.setViewportSize({width,height:width===375?812:768})
  await sample(page)
  await page.evaluate(()=>document.fonts.ready)
  await page.screenshot({path:info.outputPath('papers-'+width+'.png'), animations:'disabled'})
  await expect(page.locator('.app-sidebar')).toHaveCount(0,{timeout:700})
  await expect(page.getByText(/在这里组卷/)).toHaveCount(0)
  await expect(page.locator('.brand-link')).toBeVisible()
  if(width===375) {
    await expect(page.locator('.brand-link .brand-words strong')).toBeVisible()
    await expect(page.locator('.app-topbar .breadcrumbs')).toHaveCSS('clip-path','inset(50%)')
  }
})
