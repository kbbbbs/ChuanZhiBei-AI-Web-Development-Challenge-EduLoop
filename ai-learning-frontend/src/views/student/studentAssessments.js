import { normalizeStatus } from '../../utils/apiHelpers.js'

const submissionStatus = { IN_PROGRESS: 0, SUBMITTED: 1, GRADED: 2, PENDING_MANUAL_REVIEW: 3 }
const sessionStatus = { DRAFT: 0, PUBLISHED: 1, CLOSED: 3, RESULTS_SUBMITTED: 4 }

export function activeClassIds(memberships) {
  return new Set(memberships.filter(row => Number(row.status ?? 1) === 1)
    .map(row => Number(row.classId)).filter(id => Number.isSafeInteger(id) && id > 0))
}

export function canStartAssessment(item, now) {
  return Number.isFinite(item.openAt) && Number.isFinite(item.deadline) &&
    now >= item.openAt && now < item.deadline
}

export function assessmentTarget(row) {
  return {
    path: row.kind === 'HOMEWORK' ? '/my-homeworks' : '/my-exams',
    query: { sessionId: row.id, classId: row.classId },
  }
}

// The homework wizard encodes a deadline-only session as the entire opening window, rounded up.
export function hasPersonalLimit(session) {
  const minutes = Number(session.durationMinutes ?? session.duration)
  const windowMs = Date.parse(session.endTime) - Date.parse(session.startTime)
  return minutes > 0 && (!Number.isFinite(windowMs) || minutes * 60000 < windowMs)
}

// A missing personal time limit leaves the shared deadline in force.
export function assessmentDeadline(session, startedAt) {
  const end = Date.parse(session.endTime)
  const minutes = Number(session.durationMinutes ?? session.duration)
  if (!(minutes > 0)) return end
  const personal = Date.parse(startedAt) + minutes * 60000
  return Number.isFinite(end) ? Math.min(end, personal) : personal
}

// IDs are local to a session type. The homework service also returns the shared examId field.
export function studentAssessments(kind, studentId, classIds, sessions, submissions) {
  const classes = new Set(classIds)
  const byId = new Map()
  const pending = [], completed = []
  const homework = kind === 'HOMEWORK'
  for (const session of sessions) {
    const id = Number(session.id), classId = Number(session.classId)
    if (!Number.isSafeInteger(id) || id < 1 || !classes.has(classId)) continue
    byId.set(id, {
      ...session, id, classId, kind, title: session.name || session.title || (homework ? '作业' : '考试') + ' ' + id,
      duration: Number(session.durationMinutes ?? session.duration ?? 0),
      status: normalizeStatus(session.status, sessionStatus, 0),
    })
  }
  const unavailable = new Set()
  for (const record of submissions) {
    if (record.studentId != null && Number(record.studentId) !== Number(studentId)) continue
    const id = Number(homework ? (record.homeworkId ?? record.examId) : record.examId)
    const row = byId.get(id)
    if (!row) continue
    const status = normalizeStatus(record.status, submissionStatus, -1)
    if (status !== 0 || record.cheated) {
      unavailable.add(id)
      if ([1, 2, 3].includes(status)) completed.push({
        ...record, kind, assessmentId: id, classId: row.classId, title: row.title,
        duration: row.duration, submitTime: record.submittedAt, status,
      })
    } else {
      row.inProgress = true
      row.startedAt = record.startedAt
    }
  }
  for (const row of byId.values()) {
    if (unavailable.has(row.id) || row.status !== 1) continue
    row.openAt = Date.parse(row.startTime)
    row.deadline = Date.parse(row.endTime)
    if (row.inProgress) row.deadline = assessmentDeadline(row, row.startedAt)
    if (Number.isFinite(row.deadline) && row.openAt < row.deadline) pending.push(row)
  }
  pending.sort((a,b) => a.deadline - b.deadline || a.id - b.id)
  return { pending, completed }
}
