// Each activity counts distinct learners separately. The report has no
// cross-activity deduplicated headcount, so never sum those numbers.
export function classOutcome({ rosterSize, activities }) {
  const graded = activities.filter(row => row.attempts != null)
  const only = graded.length === 1 ? graded[0] : null
  if (only?.answered != null && only.answered <= rosterSize) {
    const answered = only.answered
    const corrected = only.firstMistakes?.reduce((total, row) => total + row.corrected, 0)
    const change = corrected > 0 ? (answered === 1 ? '，重答后改对了' : '，其中 ' + corrected + ' 人重答后改对') : ''
    return {
      headline: rosterSize ? rosterSize + ' 人中 ' + answered + ' 人作答' + change : '本期名册暂无学生',
      answered, unanswered: rosterSize - answered,
    }
  }
  const headline = graded.length
    ? graded.length + ' 项作答活动，累计 ' + graded.reduce((total,row) => total + row.attempts,0) + ' 次作答'
    : activities.length + ' 项互动活动，按参与和完成情况统计'
  return { headline, unanswered: null }
}

function metric(label, rate, base, count) {
  // Correct rates are returned unrounded, with answered (not attempts)
  // as denominator. Leave missing rates blank even if other data is present.
  const value = count === undefined && rate != null ? Math.round(rate * base) : count
  return { label, rate, fraction: base > 0 && value != null ? value + '/' + base : '—' }
}

export function metricRows(activity, rosterSize) {
  return [
    metric('参与', activity.participationRate, rosterSize, activity.participants),
    metric('完成', activity.completionRate, rosterSize, activity.completed),
    {...metric('首次正确率', activity.firstCorrectRate, activity.answered), correctness:true},
    {...metric('最近正确率', activity.latestCorrectRate, activity.answered), correctness:true},
  ]
}

export function lessonGroups(activities) {
  const groups = new Map()
  for (const row of activities) {
    if (!groups.has(row.lessonReleaseId)) {
      groups.set(row.lessonReleaseId, {
        release: row.lessonReleaseId, lessonId: row.lessonId, title: row.lessonTitle, activities: [], gradedCount:0,
      })
    }
    groups.get(row.lessonReleaseId).activities.push(row)
    if (row.attempts != null) groups.get(row.lessonReleaseId).gradedCount++
  }
  return [...groups.values()]
}
