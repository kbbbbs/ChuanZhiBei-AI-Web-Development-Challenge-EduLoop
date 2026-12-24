import request from '@/utils/request.js'

const base = '/api/preparations'

export const suggestPreparationSettings = (courseId, signal) =>
  request.post(`${base}/courses/${courseId}/suggest-settings`, null, { signal, timeout: 15000, silent: true, silentError: true })
export const saveNamedPreparation = (id, data) =>
  request.put(`${base}/${id}/save-draft`, data, { silentError: true })

export const createPreparation = data => request.post(base, data)
export const listPreparations = (params = {}) => request.get(base, { params })
export const getPreparation = (id, { silent = false } = {}) => request.get(`${base}/${id}`, { silent })
export const updatePreparationConfig = (id, data) => request.put(`${base}/${id}/config`, data)

export const uploadPreparationSources = (id, files) => {
  const formData = new FormData()
  files.forEach(file => formData.append('files', file))
  return request.post(`${base}/${id}/sources`, formData)
}

export const generatePreparationOutline = id => request.post(`${base}/${id}/generate-outline`)
export const savePreparationOutline = (id, data, config = {}) => request.put(`${base}/${id}/outline`, data, config)
// mode: 'all' regenerates lessons the teacher has not edited; 'missing' fills only empty or failed ones.
export const generatePreparationLessons = (id, mode = 'all') => request.post(`${base}/${id}/generate-lessons`, null, { params: { mode } })
export const regeneratePreparationLesson = (id, lessonKey) => request.post(`${base}/${id}/lessons/${encodeURIComponent(lessonKey)}/regenerate`)
const interactiveDraftPath = (id, lessonKey) => `${base}/${id}/r19/drafts/${encodeURIComponent(lessonKey)}`
export const getPreparationInteractiveDraft = (id, lessonKey, signal) =>
  request.get(interactiveDraftPath(id, lessonKey), { signal, silent: true })
export const retryPreparationInteractiveActivity = (id, lessonKey, activityId, expectedRevision) =>
  request.post(`${interactiveDraftPath(id, lessonKey)}/activities/${encodeURIComponent(activityId)}/retry`, { expectedRevision })
export const editPreparationInteractiveDraft = (id, lessonKey, body) =>
  request.patch(interactiveDraftPath(id, lessonKey), body, { silentError: true })
export const reviewPreparationInteractiveDraft = (id, lessonKey, expectedRevision) =>
  request.post(`${interactiveDraftPath(id, lessonKey)}/review`, { expectedRevision }, { silentError: true })
export const getPreparationInteractiveHistory = (id, lessonKey) =>
  request.get(`${interactiveDraftPath(id, lessonKey)}/history`, { silentError: true })
export const previewPreparationInteractiveRestore = (id, lessonKey, body) =>
  request.post(`${interactiveDraftPath(id, lessonKey)}/restore`, body, { silentError: true })
export const previewPreparationInteractiveRewrite = (id, body) =>
  request.post(`${base}/${id}/r19/regenerate`, body, { silentError: true })
const changePath = (id, token) => `${base}/${id}/r19/changes/${encodeURIComponent(token)}`
export const getPreparationInteractiveChange = (id, token, signal) =>
  request.get(changePath(id, token), { signal, silentError: true })
export const applyPreparationInteractiveChange = (id, token) =>
  request.post(`${changePath(id, token)}/apply`, null, { silentError: true })
export const getPreparationInteractiveComponent = (id, componentId) =>
  request.get(`${base}/${id}/r19/components/${encodeURIComponent(componentId)}`, { silentError: true })
export const savePreparationLessons = (id, data, config = {}) => request.put(`${base}/${id}/lessons`, data, config)
export const generatePreparationQuestions = (id, mode = 'all') => request.post(`${base}/${id}/generate-questions`, null, { params: { mode } })
export const regeneratePreparationQuestions = (id, chapterKey) => request.post(`${base}/${id}/questions/${encodeURIComponent(chapterKey)}/regenerate`)
// One background run: outline, lessons and (if chosen) questions. Without restart it continues what is missing.
export const generatePreparationAll = (id, restart = false) => request.post(`${base}/${id}/generate-all`, null, { params: { restart } })
export const markPreparationReady = id => request.post(`${base}/${id}/ready`)
export const savePreparationQuestions = (id, data, config = {}) => request.put(`${base}/${id}/questions`, data, config)
export const publishPreparation = id => request.post(`${base}/${id}/publish`)

export const previewPreparationApplication = id => request.get(`${base}/${id}/apply-preview`)
export const applyPreparationToCourse = (id, data) => request.post(`${base}/${id}/apply`, data)
export const rollbackPreparationApplication = (id, applicationId) => request.post(`${base}/${id}/rollback`, { applicationId })
export const bindPreparationCourse = (id, courseId) => request.post(`${base}/${id}/bind-course`, { courseId })
