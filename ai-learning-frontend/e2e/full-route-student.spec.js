import { test, expect } from '@playwright/test'
import { installStudentFixtures } from './helpers/full-route-student-fixtures'

async function tabTo(page, target) {
  for (let i = 0; i < 100; i++) {
    if (await target.evaluate(element => element === document.activeElement)) return
    await page.keyboard.press('Tab')
  }
  await expect(target).toBeFocused()
}

const routes = [
  { path: '/learning-routes', roles: ['student', 'admin'], title: '课时进度', content: '浏览器测试课程' },
  { path: '/learning-map/5', roles: ['student', 'admin'], title: '章节与课时', content: '测试课时' },
  { path: '/course-learn/5', roles: ['student', 'admin'], content: '请选择课时开始学习' },
  { path: '/exam-taking/21', roles: ['student', 'admin'], title: '考试样例', content: '暂无试题' },
  { path: '/exam-result/31', roles: ['student', 'admin'], title: '考试结果', content: '考试样例' },
  { path: '/recommendation', roles: ['student', 'admin'], title: '智能推荐', content: '暂无推荐结果' },
  { path: '/paper-search', roles: ['student', 'teacher', 'admin'], title: '论文查询', content: '请输入关键词搜索论文' },
  { path: '/knowledge-base', roles: ['student', 'teacher', 'admin'] },
  { path: '/knowledge-graph', roles: ['student', 'teacher', 'admin'], title: '知识图谱', content: '选择课程查看资料中的知识点和关系。' },
  { path: '/work-study-jobs', roles: ['student', 'admin'], title: '勤工俭学', content: '暂无招聘中的岗位' },
  { path: '/my-work-study', roles: ['student', 'admin'], title: '我的岗位', content: '暂无申请记录' },
]

for (const width of [375, 768, 1080, 1440]) {
  for (const theme of ['light', 'dark']) {
    for (const item of routes) {
      for (const role of item.roles) {
        test(`${role} ${item.path} at ${width}px ${theme}`, async ({ page }, testInfo) => {
          await page.setViewportSize({ width, height: 900 })
          const unexpected = await installStudentFixtures(page, role, theme)
          const errors = []
          page.on('pageerror', error => errors.push(error.message))
          page.on('console', message => {
            if (message.type() === 'error') errors.push(message.text())
          })
          try {
            await page.goto(item.path)
            const adminCourseRedirect = role === 'admin' && ['/learning-map/5', '/course-learn/5', '/knowledge-graph'].includes(item.path)
            if (adminCourseRedirect) {
              await expect(page).toHaveURL(/\/courses$/)
              await expect(page.getByRole('heading', { name: '课程管理', exact: true })).toBeVisible()
              await expect(page.getByRole('button', { name: '新建课程', exact: true })).toHaveCount(0)
              await expect(page.getByRole('combobox', { name: '图谱课程' })).toHaveCount(0)
            } else if (role === 'admin' && item.path === '/learning-routes') {
              await expect(page.getByRole('heading', { level: 1, name: '课时进度' })).toBeVisible()
              await expect(page.getByText('暂无已开放的教学班。课程开放后，课时进度会显示在这里。')).toBeVisible()
              await expect(page.getByRole('region', { name: '进度概览' }).locator('strong')).toHaveText(['0', '0', '0'])
              await expect(page.locator('.route-card')).toHaveCount(0)
            } else if (item.path === '/knowledge-base') {
              const name = role === 'student' ? '智能学伴' : '智能助手'
              await expect(page.getByRole('heading', { level: 1, name, exact: true })).toBeVisible()
              await expect(page.getByRole('group', { name: '会话列表' })).toContainText('暂无对话记录')
              const chat = page.getByTestId('assistant-conversation')
              await expect(chat.getByRole('heading', { level: 2, name, exact: true })).toBeVisible()
              await expect(chat.getByPlaceholder('输入问题')).toBeEditable()
              const picker = page.getByRole('combobox', { name: '对话课程' })
              if (role === 'admin') {
                await expect(picker).toHaveCount(0)
                await expect(page.getByRole('group', { name: '会话列表' }).getByRole('link', { name: '助手设置' })).toHaveAttribute('href', '/settings/assistants')
              } else {
                await expect(picker).toBeVisible()
                await expect(chat.locator('.scope-label')).toHaveText('通用对话')
              }
            } else {
              if (item.title) await expect(page.getByRole('heading', { level: 1, name: item.title, exact: true })).toBeVisible()
              await expect(page.getByText(item.content, { exact: true }).first()).toBeVisible()
              if (item.path === '/knowledge-graph') {
                await expect(page.getByRole('combobox', { name: '图谱课程' })).toBeVisible()
                await expect(page.getByRole('button', { name: role === 'student' ? '我的课程' : '课程管理', exact: true })).toBeVisible()
              }
              if (['/learning-map/5', '/course-learn/5'].includes(item.path)) {
                await expect(page).toHaveURL(/\/5\?classId=7$/)
              }
            }
            await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0)
            await expect(page.locator('html')).toHaveClass(theme === 'dark' ? /dark/ : /^(?!.*\bdark\b).*$/)
            await page.keyboard.press('Tab')
            expect(await page.evaluate(() => document.activeElement !== document.body)).toBeTruthy()
            expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBeTruthy()
            expect(unexpected).toEqual([])
            expect(errors).toEqual([])
          } finally {
            await page.screenshot({ path: testInfo.outputPath('page.png'), fullPage: true })
          }
        })
      }
    }
  }
}

for (const width of [375, 1440]) {
  for (const theme of ['light', 'dark']) {
    for (const scenario of ['course', 'exam', 'knowledge', 'jobs']) {
      test(`populated ${scenario} at ${width}px ${theme}`, async ({ page }, testInfo) => {
        await page.setViewportSize({ width, height: 900 })
        const unexpected = await installStudentFixtures(page, 'student', theme, true)
        const errors = []
        page.on('pageerror', error => errors.push(error.message))
        page.on('console', message => { if (message.type() === 'error') errors.push(message.text()) })
        try {
          if (scenario === 'course') {
            await page.goto('/course-learn/5')
            if (width === 375) {
              const outline = page.getByRole('button', {name:'展开课程目录', exact:true})
              await expect(outline).toHaveAttribute('aria-expanded', 'false')
              await expect(page.locator('.lesson-sidebar-card')).toBeHidden()
              await outline.press('Enter')
              await expect(page.getByRole('button', {name:'隐藏课程目录', exact:true})).toHaveAttribute('aria-expanded','true')
            }
            await expect(page.getByText('第一章', { exact: true })).toBeVisible()
            const lesson = page.getByRole('button', { name: '测试课时' })
            await expect(lesson).toBeVisible()
            await tabTo(page, lesson)
            await page.keyboard.press('Enter')
            await expect(lesson).toHaveAttribute('aria-current', 'true')
          } else if (scenario === 'exam') {
            await page.goto('/exam-taking/21')
            await expect(page.getByText('测试题目')).toBeVisible()
            await expect(page.getByRole('button', { name: '第 1 题，未答' })).toBeVisible()
            const option = page.getByRole('radio', { name: /选项一/ })
            await tabTo(page, option)
            await page.keyboard.press('Space')
            await expect(page.getByText('已答 1 / 1')).toBeVisible()
          } else if (scenario === 'knowledge') {
            await page.goto('/knowledge-base?courseId=5')
            const chat = page.getByTestId('assistant-conversation')
            await expect(chat.locator('.scope-label')).toHaveText('浏览器测试课程')
            await expect(chat.getByText('上一段课程对话')).toBeVisible()
            const toggle = page.getByRole('button', {name:'会话记录'})
            if (width <= 600) {
              await tabTo(page, toggle)
              await page.keyboard.press('Enter')
            }
            const history = page.getByRole('button', { name: '测试资料问答', exact: true })
            await tabTo(page, history)
            await page.keyboard.press('Enter')
            if (width <= 600) {
              await expect(toggle).toHaveAttribute('aria-expanded','false')
              await toggle.press('Enter')
            }
            await expect(history).toHaveAttribute('aria-current', 'true')
            if (width <= 600) await toggle.press('Escape')
            await expect(page).toHaveURL(/sessionId=52.*courseId=5/)
            await expect(chat.getByText('课程资料依据', { exact: true })).toBeVisible()
            const source = chat.getByRole('button', { name: /测试文档.*第 2 页/ })
            await tabTo(page, source)
            await page.keyboard.press('Enter')
            const drawer = page.getByRole('dialog', { name: '原文出处' })
            await expect(drawer.getByRole('heading', { name: '测试文档' })).toBeVisible()
            await expect(drawer.getByTestId('source-page-image')).toBeVisible()
          } else {
            await page.goto('/work-study-jobs')
            await expect(page.getByText('测试岗位', { exact: true })).toBeVisible()
            await expect(page.getByRole('button', { name: '申请岗位' })).toBeVisible()
            const search = page.getByPlaceholder('请输入岗位名称')
            await tabTo(page, search)
            await page.keyboard.type('测试岗位')
            await page.keyboard.press('Enter')
            await expect(search).toHaveValue('测试岗位')
            await expect(page.getByText('测试岗位', { exact: true })).toBeVisible()
          }
          await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0)
          expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBeTruthy()
          expect(unexpected).toEqual([])
          expect(errors).toEqual([])
        } finally {
          await page.screenshot({ path: testInfo.outputPath('page.png'), fullPage: true })
        }
      })
    }
  }
}
