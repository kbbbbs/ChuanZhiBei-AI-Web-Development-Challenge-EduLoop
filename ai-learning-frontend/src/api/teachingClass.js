import request from '@/utils/request'
import { getRecords, requireSuccess } from '@/utils/apiHelpers'

export const getTeachingClasses = (params) => {
  return request.get('/teaching-classes', { params })
}

export const getTeachingClassById = (id) => {
  return request.get(`/teaching-classes/${id}`)
}

export const createTeachingClass = (data) => {
  return request.post('/teaching-classes', data)
}

export const updateTeachingClass = (id, data) => {
  return request.put(`/teaching-classes/${id}`, data)
}

export const deleteTeachingClass = (id) => {
  return request.delete(`/teaching-classes/${id}`)
}

export const getClassStudents = (classId, signal) => {
  return request.get(`/class-students/class/${classId}`, {signal})
}

// The membership endpoint may only contain IDs. Resolve display names once per
// roster read, ignoring cancelled navigations and keeping the ID as a fallback.
export async function getClassRoster(classId, signal) {
  const {data} = requireSuccess(await getClassStudents(classId, signal))
  const members = getRecords(data).filter(row => row.classId == null || Number(row.classId) === Number(classId))
  return Promise.all(members.map(async row => {
    if (signal?.aborted || row.studentName || !row.studentId) return row
    try {
      const {data:user} = requireSuccess(await request.get('/users/'+row.studentId, {signal}))
      return {...row,studentName:user.nickname || user.username,username:user.username}
    } catch {
      return row
    }
  }))
}

export const enrollStudent = (classId, studentId) =>
  request.post(`/class-students/class/${classId}/students/${studentId}`, null, {silentError:true})

export const withdrawStudent = (classId, studentId, membershipId) =>
  request.delete(`/class-students/class/${classId}/students/${studentId}`, {params:{membershipId},silentError:true})

export const addClassStudent = (data) => {
  return request.post('/class-students', data)
}

export const removeClassStudent = (id) => {
  return request.delete(`/class-students/${id}`)
}
