import { test, expect } from '@playwright/test'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

const roles = [
  ['teacher', 'AI 教学工作台', '教学班管理', '/teaching-classes'],
  ['student', 'AI 学习工作台', '我的课程', '/my-classes'],
  ['admin', '平台管理工作台', '服务总览', '/settings/services'],
]
const menuButton = page => page.getByRole('button', { name: '打开导航菜单' })
const drawer = page => page.locator('#workspace-panel')
const search = nav => nav.getByRole('textbox', { name: '搜索页面' })

async function setup(page, role, theme = 'light') {
  const unexpected = await installRouteFixtures(page, role, theme, { dashboard: true })
  const lessons = [{ id: 41, title: '4.1 梯度的定义', content: '沿负梯度方向更新。', unlocked: true }]
  const data = {
    '/class-students/class/7': [],
    '/courses/5/r19/classes/7/analytics': {periods:[],activities:[]},
    '/api/teacher/course-libraries': { records: [{ courseId: 5, title: '人工智能基础', setupStage: 'COMPLETED', libraryState: 'EMPTY' }], total: 1 },
    '/teaching-classes': { records: [{ id: 7, courseId: 5, teacherId: 2, className: '测试班级' }], total: 1 },
    '/courses/5/experience': {
      courseId: 5, classId: 7, courseReleaseId: 'v1', overview: { title: '人工智能基础' },
      path: lessons, textbook: [{ id: 4, title: '第四章', lessons }],
    },
    '/learning-progress': [],
    '/lessons/41/note': { title: '课堂笔记', contentMd: '' },
    '/api/admin/models/status': ['generation', 'planning', 'embedding', 'ocr'].map(role => ({
      role, model: 'example-' + role, configuration: 'CONFIGURED_UNVERIFIED', adapterImplemented: true,
    })),
  }
  await page.route('**/backend/**', route => {
    const request = route.request()
    const key = new URL(request.url()).pathname.replace(/^\/backend/, '')
    if (request.method() !== 'GET' || !Object.hasOwn(data, key)) return route.fallback()
    return route.fulfill({ json: { code: '200', data: data[key] } })
  })
  return unexpected
}

async function checkWidths(page, info, screen, focusedPage = false) {
  await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0)
  for (const width of [375, 768, 1080, 1440]) {
    await page.setViewportSize({ width, height: width < 768 ? 812 : 900 })
    await expect(page.locator('.desktop-nav')).toHaveCount(focusedPage || width < 1024 ? 0 : 1)
    await expect.poll(() => page.locator('html, .app-topbar, main.layout-main').evaluateAll(nodes =>
      nodes.filter(el => el.scrollWidth > el.clientWidth + 1).map(el => [el.tagName, el.scrollWidth, el.clientWidth])
    ), { message: screen + ' @' + width + ' should fit without clipped content' }).toEqual([])
    await page.screenshot({ path: info.outputPath(screen + '-' + width + '.png'), animations: 'disabled' })
  }
}

test.use({ hasTouch: true })

for (const [role, title, item, path] of roles) {
  for (const theme of ['light', 'dark']) {
    test('M6 responsive navigation ' + role + ' ' + theme, async ({ page }, info) => {
      const unexpected = await setup(page, role, theme)
      await page.goto('/console')
      await expect(page.getByRole('heading', { name: title, exact: true })).toBeVisible()
      expect(await page.locator('html').evaluate(el => el.classList.contains('dark'))).toBe(theme === 'dark')
      await checkWidths(page, info, 'console')
      const touch = theme === 'dark'
      if (touch) {
        await page.setViewportSize({ width: 375, height: 812 })
        await menuButton(page).tap()
        const group = {teacher:'教学管理',student:'课程学习',admin:'AI 服务管理'}[role]
        await drawer(page).getByRole('button',{ name:group,exact:true }).tap()
        await drawer(page).getByRole('link', { name: item, exact: true }).tap()
        await expect(drawer(page)).toBeHidden()
      } else {
        const input = search(drawer(page))
        await page.keyboard.press('Tab')
        await expect(page.getByRole('link', { name: '跳到主要内容' })).toBeFocused()
        await page.keyboard.press('Enter')
        await expect(page.locator('#main-content')).toBeFocused()
        await page.keyboard.press('Alt+m')
        await input.fill(item)
        await input.press('Enter')
      }
      await expect(page).toHaveURL(path)
      if (role === 'teacher') {
        if (touch) await page.getByRole('button',{name:'测试班级 的操作'}).tap()
        const enter = page.getByRole('button', { name: '进入班级', exact: true })
        if (touch) await enter.tap()
        else await enter.press('Enter')
        const list = page.getByRole('link', { name: '作业管理', exact:true })
        if (touch) await list.tap()
        else await list.press('Enter')
        const create = page.getByRole('button', { name: '新建作业', exact: true })
        if (touch) await create.tap()
        else await create.press('Enter')
        await expect(page.getByLabel('所属课程', { exact: true })).toBeEnabled()
        await expect(page.getByRole('heading', { name: '创建作业' })).toBeVisible()
      } else if (role === 'student') {
        const learn = page.getByRole('button', { name: '继续学习', exact: true })
        await expect(learn).toBeEnabled()
        await checkWidths(page, info, 'courses')
        if (touch) {
          await page.setViewportSize({ width: 375, height: 812 })
          await learn.tap()
        } else await learn.press('Enter')
        await expect(page).toHaveURL(/\/course-learn\/5\?.*classId=7/)
        await expect(page.getByRole('heading', { name: '4.1 梯度的定义', level: 1 })).toBeVisible()
      } else {
        await expect(page.getByTestId('capability-ocr')).toContainText('未检测')
        await expect(page.getByTestId('capability-ocr').getByRole('link', { name: /设置/ }))
          .toHaveAttribute('href', '/settings/models?role=ocr')
      }
      await checkWidths(page, info, 'destination', role === 'student')
      expect(unexpected).toEqual([])
    })
  }
}

test('M6 mobile menu is dismissible by keyboard or touch and restores focus', async ({ page }, info) => {
  const unexpected = await setup(page, 'teacher')
  await page.setViewportSize({ width: 375, height: 812 })
  await page.goto('/console')
  const trigger = menuButton(page)
  await trigger.press('Enter')
  await expect(drawer(page)).toBeVisible()
  await expect(trigger).toHaveAttribute('aria-expanded', 'true')
  const close = drawer(page).getByRole('button', { name: '关闭导航菜单' })
  await expect(close).toBeFocused()
  await page.keyboard.press('Tab')
  await expect(search(drawer(page))).toBeFocused()
  await search(drawer(page)).fill('智能备课')
  await page.keyboard.press('Escape')
  await expect(trigger).toBeFocused()
  await expect(trigger).toHaveAttribute('aria-expanded', 'false')
  await trigger.tap()
  await expect(search(drawer(page))).toHaveValue('')
  await expect(close).toBeFocused()
  await page.screenshot({ path: info.outputPath('menu-375.png') })
  await close.tap()
  await expect(drawer(page)).toBeHidden()
  await expect(trigger).toBeFocused()
  expect(unexpected).toEqual([])
})

test('M6 open mobile menu gives way to desktop navigation on resize', async ({ page }) => {
  const unexpected = await setup(page, 'teacher')
  await page.setViewportSize({ width: 768, height: 1024 })
  await page.goto('/console')
  await menuButton(page).tap()
  await search(drawer(page)).fill('作业题卷')
  await page.setViewportSize({ width: 1080, height: 768 })
  await expect(drawer(page)).toBeHidden()
  const trigger = page.getByRole('button',{name:'搜索页面'})
  await expect(trigger).toBeFocused()
  await trigger.press('Enter')
  const input = search(drawer(page))
  await expect(input).toBeFocused()
  await expect(page.locator('#nav-group-overview')).toHaveCount(1)
  await input.fill('作业题卷')
  await input.press('Enter')
  await expect(page).toHaveURL('/homework-papers')
  await expect(page.locator('.desktop-nav .current')).toHaveText('题库与试卷')
  await page.locator('.desktop-nav .current').click()
  await expect(drawer(page).locator('.nav-item.is-active')).toHaveText('作业卷管理')
  expect(unexpected).toEqual([])
})

test('M6 legacy assistant bookmark, role highlight and focus across breakpoints',async({page})=>{
  const unexpected=await setup(page,'admin','dark')
  await page.setViewportSize({width:1080,height:768})
  await page.goto('/agent-chat?from=bookmark')
  await expect(page).toHaveURL('/knowledge-base?from=bookmark')
  const trigger=page.getByRole('button',{name:'搜索页面'})
  await page.locator('.desktop-nav .current').press('Enter')
  await expect(drawer(page).locator('.nav-item.is-active')).toHaveText('管理助手')
  await page.setViewportSize({width:375,height:812})
  await expect(menuButton(page)).toBeFocused()
  await menuButton(page).press('Enter')
  await expect(drawer(page).getByRole('button',{name:'关闭导航菜单'})).toBeFocused()
  await page.setViewportSize({width:1080,height:768})
  await expect(trigger).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(search(drawer(page))).toBeVisible()
  expect(unexpected).toEqual([])
})
