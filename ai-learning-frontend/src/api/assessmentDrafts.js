import request from '@/utils/request'

const base = '/api/assessment-drafts'
async function call(method, path, data, params) {
  const response = await request({url:base+path, method, data, params, silentError:true})
  if (response?.code !== '200') {
    throw Object.assign(new Error(response?.msg || '读取草稿失败'), {status:Number(response?.code), latest:response?.data})
  }
  return response.data
}

export const drafts = {
  list: params => call('get','',undefined,params),
  get: id => call('get','/'+id),
  create: data => call('post','',data),
  update: (id,data) => call('put','/'+id,data),
  discard: (id,expectedRevision) => call('post','/'+id+'/discard',{expectedRevision}),
  preview: (id,expectedRevision) => call('post','/'+id+'/preview',{expectedRevision}),
  publish: (id,data) => call('post','/'+id+'/publish',data),
}
export const statusOf = err => err.status || err.response?.status
