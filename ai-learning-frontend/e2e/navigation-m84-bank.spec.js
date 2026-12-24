import { test, expect } from './fixtures/navigation.js'
import { installTeacherFixtures } from './helpers/teacher-route-fixtures.js'

const bank='/questions?courseId=5'
const sample = {id: 3000041, teacherId: 2, courseId: 5, type: 'SHORT_ANSWER', content:'如何判断梯度下降正在收敛？', difficulty:'MEDIUM'}
const button = (inPage, name) => inPage.getByRole('button', {name, exact:true})
async function setup(page, rows = [sample]) {
  const unexpected = await installTeacherFixtures(page, 'teacher', 'light', true)
  const state = { calls:[], writes:[], unexpected, rows }
  await page.route('**/backend/**', route=>{
    const req = route.request(), url = new URL(req.url()), path = url.pathname.replace('/backend','')
    const ok = data => route.fulfill({json:{code:'200',data}})
    if (req.method()!=='GET') state.writes.push(path)
    if (path === '/api/questions') {
      state.calls.push(Object.fromEntries(url.searchParams))
      return ok({content:state.rows, totalElements:state.total ?? state.rows.length})
    }
    if (path === '/api/questions/'+sample.id && req.method()==='GET') return ok(sample)
    if (path === '/api/questions/'+sample.id && req.method()==='DELETE') {
      state.total=10
      state.rows=[{...sample,id:39,content:'第 1 页的题目'}]
      return ok(null)
    }
    return route.fallback()
  })
  await page.goto(bank)
  return state
}

for(const width of [1366,375]) test('题库行内可编辑，删除收进更多，单页隐藏翻页 '+width, async({page},info)=>{
  await page.setViewportSize({width,height:812})
  const state = await setup(page,[sample,{...sample,id:3000042,content:'解释梯度',difficulty:{name:'EASY'}},{...sample,id:3000043,content:'比较学习率',difficulty:'hard'}])
  const list = page.getByRole('region',{name:'题目列表'})
  const row = list.getByRole('row').filter({hasText:sample.content})
  await expect(row).toBeVisible()
  await expect(row).toContainText('中等',{timeout:1800})
  await expect(list).toContainText('简单')
  await expect(list).toContainText('困难')
  await expect(list).not.toContainText(/medium|easy|hard/i)
  await expect(list.locator('.el-pagination')).toHaveCount(0)
  await expect(button(row,'删除')).toHaveCount(0)
  expect(await list.locator('.el-table__body-wrapper .el-scrollbar__wrap').evaluate(el=>el.scrollWidth<=el.clientWidth+1)).toBe(true)
  await button(row,'编辑').click()
  const edit = page.getByRole('dialog',{name:'编辑题目'})
  await expect(edit.getByLabel('题目内容')).toHaveValue(sample.content)
  expect(await edit.locator('.el-dialog').evaluate(el=>el.getBoundingClientRect().width)).toBeLessThanOrEqual(width-16)
  await button(edit,'取消').click()
  await expect(edit).toBeHidden()
  await row.getByRole('button',{name:/更多/}).click()
  await page.getByRole('menuitem',{name:/删除/}).click()
  const confirm = page.getByRole('dialog')
  await expect(confirm).toContainText('确认删除')
  await button(confirm,'取消').click()
  await expect(confirm).toHaveCount(0)
  await expect(page.getByRole('heading',{name:'浏览器测试课程 · 题库'})).toBeVisible({timeout:1500})
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
  await page.screenshot({path:info.outputPath('bank.png')})
  expect(state.writes).toEqual([])
  expect(state.unexpected).toEqual([])
})

test('题库区分无题、筛选无结果，并可清空筛选回到本课程',async({page})=>{
  const state = await setup(page,[])
  await expect(page.getByText('本课程暂无题目')).toBeVisible({timeout:5000})
  await page.getByPlaceholder('请输入题目内容').fill('找不到的题')
  await button(page,'查询').click()
  await expect(page.getByText('没有符合筛选条件的题目')).toBeVisible()
  state.rows=[sample]
  await button(page,'清空筛选').click()
  await expect(page.getByText(sample.content)).toBeVisible()
  expect(state.calls.at(-1)).toMatchObject({courseId:'5',page:'0'})
  expect(state.calls.at(-1).keyword).toBeUndefined()
  expect(state.writes).toEqual([])
})

test('删除末页唯一题目后重新加载有效页，显示所属课程名',async({ page })=>{
  const state = await setup(page,Array.from({length:11}, (_,i)=>({...sample,id:sample.id+i})))
  await expect(page.locator('.el-pager')).toBeVisible()
  state.rows=[sample]
  state.total=11
  await page.locator('.el-pager li').filter({hasText:/^2$/}).click()
  await expect.poll(()=>state.calls.at(-1)?.page).toBe('1')
  await page.getByRole('button',{name:/更多操作/}).click()
  await page.getByRole('menuitem',{name:/删除题目/}).click()
  await button(page.getByRole('dialog'),'删除').click()
  await expect(page.locator('.el-pagination')).toHaveCount(0)
  await expect(page.getByText('第 1 页的题目')).toBeVisible()
  await expect(page.getByRole('heading',{name:'浏览器测试课程 · 题库'})).toBeVisible({timeout:1500})
  expect(state.calls.at(-1)).toMatchObject({courseId:'5',page:'0'})
  expect(state.writes).toEqual(['/api/questions/'+sample.id])
  expect(state.unexpected).toEqual([])
})
