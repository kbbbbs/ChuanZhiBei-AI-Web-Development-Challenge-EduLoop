import request from "@/utils/request";

const unwrap = async (promise) => {
  const result = await promise;
  if (result?.code && String(result.code) !== "200") {
    const error = new Error(result.msg || "知识图谱请求失败");
    error.code = String(result.code);
    throw error;
  }
  return result?.data ?? result;
};

const base = (courseId) => `/api/courses/${courseId}/knowledge-graph`;
export const getCourseGraph = (courseId, config = {}) =>
  unwrap(request.get(base(courseId), { silent: true, ...config }));
export const getGraphNeighbors = (
  courseId,
  entityId,
  depth = 1,
  relationType = "",
) =>
  unwrap(
    request.get(`${base(courseId)}/neighbors`, {
      silent: true,
      params: { entityId, depth, relationType },
    }),
  );
export const getGraphPath = (courseId, from, to) =>
  unwrap(
    request.get(`${base(courseId)}/paths`, {
      silent: true,
      params: { from, to },
    }),
  );
export const generateCourseGraph = (courseId, requestId) =>
  unwrap(
    request.post(`${base(courseId)}/generate`, { requestId }, { silent: true }),
  );
export const cancelCourseGraph = (courseId, jobId) =>
  unwrap(
    request.post(
      `${base(courseId)}/jobs/${jobId}/cancel`,
      {},
      { silent: true },
    ),
  );
