import { test, expect } from '@playwright/test'

test.beforeEach(async ({ page }) => {
  await page.route('**/backend/**', route => {
    const url = new URL(route.request().url())
    const path = url.pathname.slice('/backend'.length)
    const ok = data => route.fulfill({ json: { code: '200', data } })
    const course = { id: 41, title: '从梯度到学习率', status: 1, teacherId: 7, setupStage: 'COMPLETED' }
    if (path === '/courses') return ok({ records: [course,...Array.from({length:12},(_,i)=>({
      ...course,id:42+i,title:'教学课程 '+(i+2),
    }))], total: 13 })
    if (path === '/api/teacher/work-items') return ok({items:[],counts:{TODO:0,PROCESSING:0,UPCOMING:0}})
    if (path === '/courses/41') return ok(course)
    if (path === '/courses/41/r19/publications') return ok({
      classes: [{id: 11, name: '一班'}, {id: 12, name: '未开放班'}],
      releases: [{id:'published-1', state:'CANDIDATE',projectId:3}, {id:'base', state:'BASELINE'}],
      active: [{classId:11,releaseId:'published-1'}, {classId:12,releaseId:'base'}]
    })
    if (path.endsWith('/knowledge-base')) return ok({ id: 'test', owner_id: 7 })
    if (path.endsWith('/teaching-classes')) return ok({ records: [], total: 0 })
    return ok([])
  })
})
test('entry lets visitors explore two updates locally and reset the example', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(/从一份讲义，\s*到一堂互动课。/)
  const lab = page.getByRole('region', { name: '学习率实验' })
  await expect(lab).toBeVisible({ timeout: 2200 })
  const values = lab.getByTestId('demo-trajectory')
  await expect(values).toHaveText('−4 → 2 → −1')
  await lab.getByRole('slider', { name: '学习率' }).press('End')
  await expect(values).toHaveText('−4 → 4 → −4')
  await lab.getByRole('button', { name: '重置实验' }).click()
  await expect(values).toHaveText('−4 → 2 → −1')
  await page.setViewportSize({ width: 375, height: 812 })
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page.getByLabel('用户名', { exact: true })).toBeVisible()
})

test('teaching dashboard opens the selected course in preparation and offers all courses beyond the preview', async ({page}) => {
  await page.addInitScript(() => {
    localStorage.setItem('token', 'synthetic-interface')
    localStorage.setItem('roleCode', 'teacher')
    localStorage.setItem('userId', '7')
  })
  await page.goto('/console')
  const tools = page.getByRole('region', { name: '我的教学课程' })
  await expect(tools).toBeVisible()
  const picker = page.getByRole('region',{name:'教学概览'}).getByRole('combobox',{name:'课程'})
  await picker.click()
  await expect(page.getByRole('option')).toHaveCount(13)
  await expect(page.getByRole('option').last()).toHaveText('教学课程 13')
  await picker.press('Escape')
  await tools.locator('.course-line').filter({hasText:'从梯度到学习率'}).getByRole('button', {name:'备课',exact:true}).click()
  await expect(page).toHaveURL(/courses\/41\?tab=preparation/)
  await expect(page.getByRole('tab', {name:'智能备课'})).toHaveAttribute('aria-selected','true')
  await expect(page.locator('.course-workspace-heading')).not.toContainText('0 个课时')
  await expect(page.getByRole('button',{name:'检查与发布'})).toHaveCount(0)
  await page.getByRole('tab',{name:'课程内容',exact:true}).click()
  const directory = page.getByRole('navigation', { name: '章节课时目录' })
  await expect(directory).toBeVisible()
  await expect(directory.getByRole('button', { name: '新增章节', exact: true })).toBeEnabled()
  const releases = page.getByRole('region',{name:'已开放的互动课件'})
  await expect(releases).toContainText('一班', {timeout: 3000})
  await expect(releases).not.toContainText('未开放班')
  await releases.getByRole('button',{name:'查看备课项目'}).click()
  await expect(page).toHaveURL(/tab=preparation&projectId=3/)
})

test('course questions can start from a prompt without sending it', async ({page}) => {
  await page.addInitScript(() => {
    localStorage.setItem('token','synthetic-interface')
    localStorage.setItem('roleCode','teacher')
    localStorage.setItem('userId','7')
  })
  const writes = []
  page.on('request', req => { if(req.method()==='POST' && req.url().includes('/assistant/')) writes.push(req.url()) })
  await page.goto('/courses/41?tab=chat')
  const text = page.getByPlaceholder('输入问题')
  await expect(text).toBeVisible()
  await page.getByRole('button',{name:'梳理教学重点'}).click({timeout:3000})
  await expect(text).toHaveValue(/教学重点/)
  expect(writes).toEqual([])
})
