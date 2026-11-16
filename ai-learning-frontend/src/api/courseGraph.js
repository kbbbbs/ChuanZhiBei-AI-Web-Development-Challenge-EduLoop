import request from '@/utils/request'

const unwrap = async (promise) => {
  const result = await promise
  if (result?.code && String(result.code) !== '200') {
    const error = new Error(result.msg || '知识图谱请求失败')
    error.code = String(result.code)
    throw error
  }
  return result?.data ?? result
}

const base = (courseId) => `/api/courses/${courseId}/knowledge-graph`
export const getCourseGraph = (courseId, config = {}) =>
  unwrap(request.get(base(courseId), { silent: true, ...config }))
export const generateCourseGraph = (courseId, requestId) =>
  unwrap(
    request.post(`${base(courseId)}/generate`, { requestId }, { silent: true }),
  )
export const cancelCourseGraph = (courseId, jobId) =>
  unwrap(
    request.post(
      `${base(courseId)}/jobs/${jobId}/cancel`,
      {},
      { silent: true },
    ),
  )
