import { test, expect } from '@playwright/test'
import { installRouteFixtures } from './helpers/full-route-fixtures.js'

const path = '/teacher-applications'
const url = path + '?status=0&applicationId=7'
const detail = page => page.getByRole('dialog', {name:'教师申请详情'})
const button = (node,name) => node.getByRole('button',{name,exact:true})

async function setup(page,theme='light') {
  const unexpected = await installRouteFixtures(page,'admin',theme,{dashboard:true})
  const app = {id:7,username:'sample-007',nickname:'沈老师',status:0,reason:'申请开设人工智能基础实验课程。',createTime:'2026-12-17T09:23:11'}
  const data = {app,unexpected,reads:[],writes:[],list:[]}
  await page.route('**/backend/teacher-applications**',async route=>{
    const req=route.request()
    const u=new URL(req.url())
    const suffix=u.pathname.slice('/backend'.length+path.length)
    const reply=(data,code='200',msg='')=>route.fulfill({json:{data,code,msg}})
    if(req.method()==='GET') {
      data.reads.push(suffix)
      if(!suffix){
        const q=Object.fromEntries(u.searchParams)
        data.list.push(q)
        const visible=String(app.status)===q.status
        const rows=data.outside ? Array.from({length:10},(_,i)=>({
          ...app,username:'sample'+(i+10),nickname:'教师'+(i+10),id:i+10,
        })) : visible?[app]:[]
        return reply({records:rows,total:data.outside?17:rows.length})
      }
      if(suffix==='/7') {
        if(data.deny) return reply(null,'403','无权访问')
        return reply(app)
      }
    } else {
      data.writes.push({suffix,body:req.postDataJSON()})
      if(req.method()==='POST' && suffix==='/7/review') {
        if(data.wait) await data.wait
        if(data.conflict){
          Object.assign(app,{status:2,reviewComment:'已有管理员完成审核'})
          return reply(null,'409','该申请已处理')
        }
        Object.assign(app,req.postDataJSON())
        if(data.lostResponse) return route.abort('connectionreset')
        return reply(app)
      }
    }
    return route.fallback()
  })
  return data
}

test('M5 admin opens one application by id with the server total, without making a decision',async({page},info)=>{
  const state=await setup(page)
  state.outside=true
  await page.goto(url)
  const dialog=detail(page)
  await expect(dialog).toContainText('申请开设人工智能基础实验课程。')
  await expect(dialog).toContainText('沈老师')
  await expect(page.getByTestId('application-total')).toHaveText('待审核 · 17 份')
  await expect(page.getByRole('region',{name:'申请列表'})).not.toContainText('沈老师')
  expect(state.list[0].status).toBe('0')
  expect(state.reads).toContain('/7')
  await page.screenshot({path:info.outputPath('review.png'),animations:'disabled'})
  await button(dialog,'通过').click()
  await button(dialog,'取消').click()
  await button(dialog,'关闭详情').click()
  await expect(page).not.toHaveURL(/applicationId/)
  expect(state.writes).toEqual([])
  expect(state.unexpected).toEqual([])
})

test('M5 cancelled comments are not reused for an opposite decision, even after a lost response',async({page})=>{
  const state=await setup(page)
  state.lostResponse=true
  await page.goto(url)
  const dialog=detail(page)
  await button(dialog,'拒绝').click()
  await dialog.getByLabel('审核意见').fill('请补交材料')
  await button(dialog,'取消').click()
  await button(dialog,'通过').click()
  await expect(dialog.getByLabel('审核意见')).toHaveValue('')
  await button(dialog,'确认通过').click()
  await expect(dialog).toContainText('已通过')
  await expect(button(dialog,'通过')).toHaveCount(0)
  expect(state.writes).toEqual([{suffix:'/7/review',body:{status:1,reviewComment:''}}])
  expect(state.unexpected).toEqual([])
})

test('M5 an already handled application refreshes without review actions',async({page})=>{
  const state=await setup(page)
  Object.assign(state.app,{status:2,reviewComment:'已办结'})
  await page.goto(url+'&decision=1')
  await expect(detail(page)).toContainText('该申请已处理')
  await expect(detail(page)).toContainText('已办结')
  await expect(button(detail(page),'通过')).toHaveCount(0)
  await expect.poll(()=>state.list.length).toBeGreaterThan(1)
  await expect(page.getByTestId('application-total')).toHaveText('待审核 · 0 份')
  expect(state.writes).toEqual([])
  expect(state.unexpected).toEqual([])
})

test('M5 invalid IDs never target another application or enable actions',async({page})=>{
  const state=await setup(page)
  await page.goto(url+'&applicationId=23')
  await expect(detail(page).getByRole('alert')).toBeVisible()
  await expect(button(detail(page),'通过')).toHaveCount(0)
  expect(state.reads.filter(Boolean)).toEqual([])
  expect(state.writes).toEqual([])
  expect(state.unexpected).toEqual([])
})

test('M5 concurrency conflict refreshes the queue and result without a second post',async({page})=>{
  const state=await setup(page)
  state.conflict=true
  await page.goto(path+'?status=0')
  await button(page,'查看申请').click()
  const dialog=detail(page)
  await button(dialog,'通过').click()
  await button(dialog,'确认通过').click()
  await expect(dialog).toContainText('该申请已处理')
  await expect(dialog).toContainText('已有管理员完成审核')
  await expect(button(dialog,'通过')).toHaveCount(0)
  await expect(page.getByTestId('application-total')).toHaveText('待审核 · 0 份')
  expect(state.list.length).toBeGreaterThan(1)
  expect(state.writes).toHaveLength(1)
  expect(state.unexpected).toEqual([])
})

test('M5 approved link is read-only and inaccessible detail cannot reuse an earlier record',async({page})=>{
  const state=await setup(page)
  Object.assign(state.app,{status:1,reviewComment:'审核通过'})
  await page.goto(path+'?status=1&applicationId=7')
  const dialog=detail(page)
  await expect(dialog).toContainText('审核通过')
  await expect(button(dialog,'通过')).toHaveCount(0)
  await expect(page.getByTestId('application-total')).toHaveText('已通过 · 1 份')
  await button(dialog,'关闭详情').click()
  state.deny=true
  await button(page,'查看申请').click()
  await expect(dialog.getByRole('alert')).toBeVisible()
  await expect(dialog).not.toContainText('沈老师')
  await expect(button(dialog,'通过')).toHaveCount(0)
  expect(state.writes).toEqual([])
  expect(state.unexpected).toEqual([])
})

test('M5 mobile review checks a comment and suppresses repeated confirmations',async({page},info)=>{
  const state=await setup(page,'dark')
  await page.setViewportSize({width:375,height:780})
  let release
  state.wait=new Promise(done=>{release=done})
  await page.goto(url)
  const dialog=detail(page)
  await expect(dialog).toBeVisible()
  await button(dialog,'拒绝').click()
  await dialog.getByLabel('审核意见').fill('请补充课程信息')
  const confirm=button(dialog,'确认拒绝')
  await expect(confirm).toBeInViewport()
  expect(await dialog.evaluate(node=>node.scrollWidth<=node.clientWidth)).toBe(true)
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await page.screenshot({path:info.outputPath('mobile.png'),animations:'disabled'})
  await confirm.evaluate(node=>{ node.click(); node.click() })
  await expect.poll(()=>state.writes.length).toBe(1)
  release()
  await expect(page.getByTestId('application-total')).toHaveText('待审核 · 0 份')
  expect(state.writes).toEqual([{suffix:'/7/review',body:{status:2,reviewComment:'请补充课程信息'}}])
  expect(state.unexpected).toEqual([])
})
