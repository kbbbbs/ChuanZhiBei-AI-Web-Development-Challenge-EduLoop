// The backend orders a teacher's history by creation time, newest first.
export function preferredReport(entries) {
  return entries.find(row => row.status === 'SUCCESS') ?? entries[0] ?? null
}

export function accessibleReport(report, id, courseId, courses) {
  const actual = Number(report?.courseId)
  return String(report?.id) === String(id) && Number.isSafeInteger(actual) && actual > 0 &&
    (courseId == null || actual === Number(courseId)) &&
    (!report.snapshot || actual === Number(report.snapshot.courseId)) &&
    courses.some(course => Number(course.id) === actual)
}

export function reviewableAssessments(assessments = []) {
  return assessments.filter(row => ['HOMEWORK', 'EXAM'].includes(row.type))
    .map(row => ({
      ...row,
      key: row.type + '_' + row.id,
      students: (row.students || []).filter(s => ['GRADED', 'PENDING_MANUAL_REVIEW', 'SUBMITTED'].includes(s.status)),
    })).filter(row => row.students.length > 0)
}
