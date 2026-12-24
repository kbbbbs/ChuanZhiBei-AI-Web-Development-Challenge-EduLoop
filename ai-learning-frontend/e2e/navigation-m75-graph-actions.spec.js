import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

async function openGraph(page, width) {
  await page.setViewportSize({ width, height: 940 })
  const unexpected = await installTeacherFixtures(page, 'teacher', width === 375 ? 'dark' : 'light', true)
  const course = { id: 5, teacherId: 2, title: '人工智能基础', status: 1, setupStage: 'COMPLETED' }
  const graph = {
    courseId: 5, title: course.title, status: 'READY', canManage: true, storage: 'NEO4J',
    nodes: [
      { id: 'gd', label: '梯度下降', type: 'ALGORITHM', description: '用学习率控制每次沿负梯度方向移动的距离。' },
      { id: 'rate', label: '学习率', type: 'CONCEPT' },
      { id: 'loss', label: '损失函数', type: 'METRIC' },
      { id: 'train', label: '模型训练', type: 'TASK' },
    ],
    relations: [
      { id: 'r1', source: 'gd', target: 'rate', label: '使用' },
      { id: 'r2', source: 'gd', target: 'loss', label: '优化' },
      { id: 'r3', source: 'train', target: 'gd', label: '采用' },
    ],
  }
  await page.route('**/backend/**', route => {
    const url = new URL(route.request().url())
    if (route.request().method() !== 'GET') return route.fallback()
    const ok = data => route.fulfill({ json: { code: '200', data } })
    switch (url.pathname.replace('/backend', '')) {
      case '/courses/5':
      case '/courses/5/setup': return ok(course)
      case '/api/courses/5/knowledge-graph': return ok(graph)
      case '/api/courses/5/knowledge-graph/scope-options': return ok({ chapters: [], documents: [] })
      case '/api/courses/5/knowledge-graph/neighbors':
        expect(url.searchParams.get('entityId')).toBe('gd')
        return ok(graph)
      default: return route.fallback()
    }
  })
  await page.goto('/courses/5?tab=materials&material=graph')
  const stage = page.getByTestId('graph-stage')
  await stage.scrollIntoViewIfNeeded()
  await expect(stage).toHaveAttribute('data-layout-state', 'ready')
  expect(unexpected).toEqual([])
  return page.getByTestId('knowledge-network')
}

for (const width of [1440, 1024, 768, 375]) {
  test('M7.5 graph action spacing and toolbar fit at ' + width, async ({ page }) => {
    const network = await openGraph(page, width)
    const details = page.locator('.graph-details')
    await details.getByRole('button', { name: '梯度下降' }).first().click()
    const ask = details.getByRole('button', { name: '围绕此知识点提问' })
    const explore = details.getByRole('button', { name: '查看相邻知识' })
    await expect(ask).toBeVisible()
    const [a, b] = await Promise.all([ask.boundingBox(), explore.boundingBox()])
    expect(Math.abs(a.width - b.width)).toBeLessThan(1)
    if (Math.abs(a.y - b.y) < 1) {
      expect(b.x - a.x - a.width).toBeGreaterThanOrEqual(8)
    } else {
      expect(Math.abs(a.x - b.x)).toBeLessThan(1)
      expect(b.y - a.y - a.height).toBeGreaterThanOrEqual(8)
    }
    for (const item of [details, ask, explore, page.getByTestId('graph-stage')]) {
      expect(await item.evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true)
    }
    const controls = page.getByRole('group', { name: '图谱视图控制' })
    const canvas = await network.boundingBox()
    expect((await controls.boundingBox()).y).toBeGreaterThanOrEqual(canvas.y + canvas.height - 1)
    expect(await controls.getByRole('button').evaluateAll(buttons =>
      buttons.every(el => el.scrollWidth <= el.clientWidth + 1),
    )).toBe(true)
    await explore.click()
    await expect(page.getByText('已找到 3 条关联关系', { exact: true })).toBeVisible()
  })
}

const view = network => network.evaluate(el => {
  const cy = el._cyreg.cy
  return { zoom: cy.zoom(), pan: { ...cy.pan() }, point: cy.getElementById('node:gd').renderedPosition() }
})

test('M7.5 graph zoom anchors the mouse, pan mode moves the entire graph, and fit restores it', async ({ page }) => {
  const network = await openGraph(page, 1440)
  const box = await network.boundingBox()
  const before = await view(network)
  const x = Math.floor(box.width * 0.42), y = Math.floor(box.height * 0.45)
  await page.mouse.move(box.x + x, box.y + y)
  await page.mouse.wheel(0, -100)
  await expect.poll(async () => (await view(network)).zoom).toBeGreaterThan(before.zoom * 1.08)
  const zoomed = await view(network)
  await expect(page.getByLabel('当前缩放比例')).toHaveText(Math.round(zoomed.zoom * 100) + '%')
  for (const [axis, cursor] of [['x', x], ['y', y]]) {
    const anchor = cursor - (cursor - before.pan[axis]) * zoomed.zoom / before.zoom
    expect(Math.abs(zoomed.pan[axis] - anchor)).toBeLessThan(1)
  }
  const hand = page.getByRole('button', { name: '平移画布' })
  await hand.click()
  await expect(hand).toHaveAttribute('aria-pressed', 'true')
  await network.scrollIntoViewIfNeeded()
  const frame = await network.boundingBox()
  const start = await view(network)
  const pointer = { x: frame.x + start.point.x, y: frame.y + start.point.y }
  await page.mouse.move(pointer.x, pointer.y)
  await page.mouse.down()
  await page.mouse.move(pointer.x + 46, pointer.y - 37, { steps: 6 })
  await page.mouse.up()
  const dragged = await view(network)
  expect(Math.abs(dragged.pan.x - start.pan.x - 46)).toBeLessThan(2)
  expect(Math.abs(dragged.pan.y - start.pan.y + 37)).toBeLessThan(2)
  await expect(page.getByRole('button', { name: '围绕此知识点提问' })).toHaveCount(0)
  await page.getByRole('button', { name: '适应视图' }).click()
  await expect.poll(async () => (await view(network)).zoom).toBeCloseTo(before.zoom, 2)
  await hand.click()
  await network.focus()
  const initial = await view(network)
  await page.keyboard.press('ArrowRight')
  await expect.poll(async () => (await view(network)).pan.x).toBeGreaterThan(initial.pan.x)
  await page.keyboard.press('=')
  await expect.poll(async () => (await view(network)).zoom).toBeGreaterThan(initial.zoom)
  await page.keyboard.press('0')
  await expect.poll(async () => (await view(network)).zoom).toBeCloseTo(initial.zoom, 2)
})

test('M7.5 compact graph supports zoom buttons and keeps a node tap distinct from panning', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  const network = await openGraph(page, 375)
  const start = await view(network)
  await page.getByRole('button', { name: '放大图谱' }).click()
  expect((await view(network)).zoom).toBeCloseTo(start.zoom * 1.25)
  await page.getByRole('button', { name: '缩小图谱' }).click()
  expect((await view(network)).zoom).toBeCloseTo(start.zoom)
  await page.getByRole('button', { name: '平移画布' }).click()
  await network.click({ position: (await view(network)).point })
  await expect(page.getByRole('heading', { name: '梯度下降', exact: true })).toBeVisible()
  const selected = await view(network)
  expect(selected.zoom).toBeCloseTo(start.zoom, 3)
  expect(selected.pan).toEqual(start.pan)
})
