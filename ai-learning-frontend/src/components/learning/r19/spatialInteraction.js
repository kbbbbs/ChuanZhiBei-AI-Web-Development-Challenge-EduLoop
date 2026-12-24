const identifier = /^[a-z][a-z0-9_-]{0,63}$/
const boundaryTolerance = 1e-9

function fail(code) {
  throw Object.assign(new Error(code), { code })
}

function cap(value, ceiling) {
  return Number.isSafeInteger(value) && value > 0 ? Math.min(value, ceiling) : ceiling
}

function validateRange(min, max, step) {
  const count = (max - min) / step
  if (![min, max, step, count].every(Number.isFinite) || min >= max || step <= 0
    || count > Number.MAX_SAFE_INTEGER) fail('INVALID_BINDING')
}

function normalizedLine(line) {
  if (![line.a, line.b, line.c].every(Number.isFinite)) fail('INVALID_BINDING')
  const largest = Math.max(Math.abs(line.a), Math.abs(line.b))
  if (largest === 0) fail('INVALID_BINDING')
  const a = line.a / largest
  const b = line.b / largest
  const length = Math.hypot(a, b)
  const c = (line.c / largest) / length
  if (!Number.isFinite(c)) fail('INVALID_BINDING')
  return { a: a / length, b: b / length, c }
}

function pointInView(point, view) {
  return Number.isFinite(point.x) && point.x >= view.xMin && point.x <= view.xMax
    && Number.isFinite(point.y) && point.y >= view.yMin && point.y <= view.yMax
}

export function snapSpatialValue(value, min, max, step) {
  if (!Number.isFinite(value)) fail('INVALID_BINDING')
  const units = (max - min) / step
  const nearestEdge = Math.round(units)
  const edgeTolerance = Math.min(1e-8, 4 * Number.EPSILON * Math.max(1, Math.abs(units)))
  const lastStep = Math.abs(units - nearestEdge) <= edgeTolerance ? nearestEdge : Math.floor(units)
  const clamped = Math.min(max, Math.max(min, value))
  const index = Math.min(lastStep, Math.round((clamped - min) / step))
  return index === 0 ? min : Math.min(max, min + index * step)
}

export function prepareSpatialInteraction(config, limits = {}) {
  if (!config?.viewport || !Array.isArray(config.points) || config.points.length === 0
    || !Array.isArray(config.observations) || config.observations.length === 0
    || (config.lines !== undefined && !Array.isArray(config.lines))) fail('INVALID_STRUCTURE')

  const content = limits?.content ?? {}
  const lines = config.lines || []
  if (config.points.length > cap(content.maxChartPoints, 200)
    || lines.length > 30 || config.observations.length > 8) fail('DATA_LIMIT')
  if (new TextEncoder().encode(JSON.stringify(config)).byteLength
    > cap(content.maxActivityConfigUtf8Bytes, 100000)) fail('DATA_LIMIT')

  const viewport = { ...config.viewport }
  validateRange(viewport.xMin, viewport.xMax, viewport.step)
  validateRange(viewport.yMin, viewport.yMax, viewport.step)

  const occupied = new Set()
  function claim(shape) {
    if (typeof shape?.id !== 'string' || !identifier.test(shape.id) || occupied.has(shape.id)) fail('INVALID_BINDING')
    occupied.add(shape.id)
    if (typeof shape.label !== 'string' || typeof shape.movable !== 'boolean') fail('INVALID_STRUCTURE')
  }

  let variableCount = 0
  const points = config.points.map(point => {
    claim(point)
    if (!pointInView(point, viewport)) fail('INVALID_BINDING')
    if (point.movable) variableCount += 2
    return { ...point }
  })
  const clonedLines = lines.map(line => {
    claim(line)
    normalizedLine(line)
    if (!line.movable) {
      if (line.offsetRange !== undefined) fail('INVALID_STRUCTURE')
      return { ...line }
    }
    variableCount += 1
    const range = line.offsetRange
    if (!range) fail('INVALID_STRUCTURE')
    validateRange(range.min, range.max, range.step)
    const snapped = snapSpatialValue(line.c, range.min, range.max, range.step)
    const rounding = Math.min(range.step / 8, 4 * Number.EPSILON * Math.max(Math.abs(line.c), Math.abs(snapped)))
    if (line.c < range.min || line.c > range.max || Math.abs(line.c - snapped) > rounding) fail('INVALID_BINDING')
    // Validate the offset ends too: any usable knob value must have a finite normalized line.
    normalizedLine({ ...line, c: range.min })
    normalizedLine({ ...line, c: range.max })
    return { ...line, offsetRange: { ...range } }
  })
  if (variableCount > cap(content.maxAdjustableVariables, 8)) fail('DATA_LIMIT')

  const model = { viewport, points, lines: clonedLines, observations: config.observations.map(item => ({ ...item })) }
  evaluateSpatialObservations(model)
  return model
}

export function evaluateSpatialObservations(model) {
  const points = new Map(model.points.map(point => [point.id, point]))
  const lines = new Map(model.lines.map(line => [line.id, line]))
  return model.observations.map(observation => {
    if (observation.type === 'distance') {
      const from = points.get(observation.fromPointId)
      const to = points.get(observation.toPointId)
      if (!from || !to || typeof observation.label !== 'string') fail('INVALID_BINDING')
      const distance = Math.hypot(from.x - to.x, from.y - to.y)
      if (!Number.isFinite(distance)) fail('INVALID_BINDING')
      return { type: 'distance', label: observation.label, distance }
    }
    if (observation.type !== 'side') fail('INVALID_STRUCTURE')
    const point = points.get(observation.pointId)
    const line = lines.get(observation.lineId)
    if (!point || !line || ![observation.negativeLabel, observation.onLabel, observation.positiveLabel]
      .every(label => typeof label === 'string')) fail('INVALID_BINDING')
    const { a, b, c } = normalizedLine(line)
    const distance = a * point.x + b * point.y + c
    if (!Number.isFinite(distance)) fail('INVALID_BINDING')
    const label = Math.abs(distance) <= boundaryTolerance
      ? observation.onLabel
      : distance < 0 ? observation.negativeLabel : observation.positiveLabel
    return { type: 'side', label, distance }
  })
}

export function visibleLineSegment(line, view) {
  const { a, b, c } = normalizedLine(line)
  const { xMin, xMax, yMin, yMax } = view
  const tolerance = (min, max) => Math.min((max - min) / 16,
    8 * Number.EPSILON * Math.max(Math.abs(min), Math.abs(max)))
  const tx = tolerance(xMin, xMax)
  const ty = tolerance(yMin, yMax)
  const hits = []
  function include(x, y) {
    if (!Number.isFinite(x) || !Number.isFinite(y)
      || x < xMin - tx || x > xMax + tx || y < yMin - ty || y > yMax + ty) return
    hits.push({ x: Math.min(xMax, Math.max(xMin, x)), y: Math.min(yMax, Math.max(yMin, y)) })
  }
  if (b !== 0) {
    include(xMin, -(a * xMin + c) / b)
    include(xMax, -(a * xMax + c) / b)
  }
  if (a !== 0) {
    include(-(b * yMin + c) / a, yMin)
    include(-(b * yMax + c) / a, yMax)
  }
  let length = 0
  let segment = null
  for (let first = 0; first < hits.length; first += 1) {
    for (let second = first + 1; second < hits.length; second += 1) {
      const p = hits[first]
      const q = hits[second]
      const distance = Math.hypot(p.x - q.x, p.y - q.y)
      if (distance > length) {
        length = distance
        segment = [p, q]
      }
    }
  }
  return segment?.sort((p, q) => p.x - q.x || p.y - q.y) ?? null
}

