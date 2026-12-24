import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import test from 'node:test'
import {
  evaluateSpatialObservations, prepareSpatialInteraction, snapSpatialValue, visibleLineSegment
} from '../src/components/learning/r19/spatialInteraction.js'

const fixture = relative => JSON.parse(readFileSync(new URL(relative, import.meta.url), 'utf8'))
const lesson = fixture('../../ai-learning-backend/src/main/resources/learning-content/r19/examples/spatial-interaction.json')
const limits = fixture('../../ai-learning-backend/src/main/resources/learning-content/r19/limits.json')
const config = lesson.blocks.find(block => block.type === 'activity').config

test('shared classification fixture evaluates (1,1), (2,1), and (3,1)', () => {
  const model = prepareSpatialInteraction(config, limits)
  for (const [x, label, distance] of [[1, 'A 类', -1], [2, '边界', 0], [3, 'B 类', 1]]) {
    model.points[0].x = x
    assert.deepEqual(evaluateSpatialObservations(model), [{ type: 'side', label, distance }])
  }
  assert.equal(config.points[0].x, 1)
})

test('signed distance is normalized and points within tolerance count as on the line', () => {
  const model = prepareSpatialInteraction(config, limits)
  Object.assign(model.lines[0], { a: 6, b: 8, c: -20 })
  const [side] = evaluateSpatialObservations(model)
  assert.ok(Math.abs(side.distance + 0.6) < 1e-12)
  assert.equal(side.label, 'A 类')
  Object.assign(model.lines[0], { a: 5, b: 0, c: -5 + 1e-10 })
  assert.equal(evaluateSpatialObservations(model)[0].label, '边界')
})

test('distance between points is Euclidean and updates with coordinates', () => {
  const pair = structuredClone(config)
  pair.viewport = { xMin: -2, xMax: 6, yMin: -2, yMax: 7, step: 1 }
  pair.points.push({ id: 'q', label: '点 Q', x: 4, y: 5, movable: false })
  pair.observations = [{ type: 'distance', fromPointId: 'p', toPointId: 'q', label: '间距' }]
  const model = prepareSpatialInteraction(pair, limits)
  assert.deepEqual(evaluateSpatialObservations(model), [{ type: 'distance', label: '间距', distance: 5 }])
  model.points[0].x = 4
  assert.equal(evaluateSpatialObservations(model)[0].distance, 4)
})

test('clip vertical, horizontal and slanted lines to the viewport', () => {
  const view = { xMin: -1, xMax: 5, yMin: -2, yMax: 3 }
  assert.deepEqual(visibleLineSegment({ a: 1, b: 0, c: -2 }, view), [{ x: 2, y: -2 }, { x: 2, y: 3 }])
  assert.deepEqual(visibleLineSegment({ a: 0, b: 1, c: -1 }, view), [{ x: -1, y: 1 }, { x: 5, y: 1 }])
  assert.deepEqual(visibleLineSegment({ a: 1, b: 1, c: -2 }, view), [{ x: -1, y: 3 }, { x: 4, y: -2 }])
  assert.equal(visibleLineSegment({ a: 1, b: 0, c: -8 }, view), null)
})

test('snap a drag coordinate or line offset to a legal grid point', () => {
  assert.equal(snapSpatialValue(2.8, -1, 5, 1), 3)
  assert.equal(snapSpatialValue(-4, -1, 5, 1), -1)
  assert.ok(Math.abs(snapSpatialValue(1, 0, 1, 0.3) - 0.9) < 1e-12)
  assert.equal(snapSpatialValue(-2.8, -4, -1, 1), -3)
  assert.equal(snapSpatialValue(2, 0, 2, 0.1), 2)
})

test('invalid or ambiguous spatial references fall back rather than calculating nonsense', () => {
  const invalid = structuredClone(config)
  invalid.lines[0].a = 0
  assert.throws(() => prepareSpatialInteraction(invalid, limits), { code: 'INVALID_BINDING' })
  invalid.lines[0].a = 1
  invalid.observations[0].pointId = 'unknown'
  assert.throws(() => prepareSpatialInteraction(invalid, limits), { code: 'INVALID_BINDING' })
  invalid.observations[0].pointId = 'p'
  invalid.lines[0].id = 'p'
  assert.throws(() => prepareSpatialInteraction(invalid, limits), { code: 'INVALID_BINDING' })
})

test('movable coordinates and offsets share the variable budget', () => {
  const invalid = structuredClone(config)
  invalid.lines[0].movable = true
  invalid.lines[0].offsetRange = { min: -4, max: -1, step: 1 }
  assert.throws(() => prepareSpatialInteraction(invalid, {
    content: { ...limits.content, maxAdjustableVariables: 2 }
  }), { code: 'DATA_LIMIT' })
  const valid = prepareSpatialInteraction(invalid, limits)
  valid.lines[0].c = -1
  assert.equal(evaluateSpatialObservations(valid)[0].label, '边界')
})

