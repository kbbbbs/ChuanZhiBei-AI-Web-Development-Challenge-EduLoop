import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import test from 'node:test'
import { calculateParameterExperiment, describeFormula } from '../src/components/learning/r19/parameterExperiment.js'

const fixture = relative => JSON.parse(readFileSync(new URL(relative, import.meta.url), 'utf8'))
const lesson = fixture('../../ai-learning-backend/src/main/resources/learning-content/r19/examples/parameter-experiment.json')
const limits = fixture('../../ai-learning-backend/src/main/resources/learning-content/r19/limits.json')
const config = lesson.blocks.find(block => block.type === 'activity').config

test('displayed formulas reflect declared bindings and keep nested operations grouped', () => {
  const bindings = new Map([['two', 2], ['x0', -2], ['alpha', 0.75]])
  assert.equal(describeFormula(config.iteration.initial, bindings), '-2')
  assert.equal(describeFormula(config.iteration.update, bindings), 'x − (0.75 × (2 × x))')
  assert.equal(describeFormula({ op: 'call', args: [] }, bindings), '…')
  assert.equal(describeFormula({ op: 'pow', args: [{ op: 'var', name: 'x0' }, { op: 'literal', value: 2 }] }, bindings), '(-2) ^ 2')
  const negate = { op: 'neg', args: [{ op: 'var', name: 'x' }] }
  assert.equal(describeFormula({ op: 'pow', args: [negate, { op: 'literal', value: 2 }] }, bindings), '(−(x)) ^ 2')
})

test('shared gradient fixture matches the trajectory and both loss outputs', () => {
  const [trajectory, losses, finalLoss] = calculateParameterExperiment(config, {}, limits)
  assert.deepEqual(trajectory.values, [-4, 2, -1])
  assert.deepEqual(losses.values, [16, 4, 1])
  assert.deepEqual(finalLoss, { label: '第二次更新后的损失', view: 'value', values: [1] })
})

test('changed initial point still uses the declared recurrence', () => {
  const [trajectory, losses] = calculateParameterExperiment(config, { x0: -2 }, limits)
  assert.deepEqual(trajectory.values, [-2, 1, -0.5])
  assert.deepEqual(losses.values, [4, 1, 0.25])
})

test('unknown operations and division by zero fail as formulas', () => {
  const bad = structuredClone(config)
  bad.iteration.update = { op: 'call', args: [] }
  assert.throws(() => calculateParameterExperiment(bad, {}, limits), { code: 'INVALID_FORMULA' })

  bad.iteration.update = { op: 'div', args: [{ op: 'literal', value: 1 }, { op: 'literal', value: 0 }] }
  assert.throws(() => calculateParameterExperiment(bad, {}, limits), { code: 'INVALID_FORMULA' })
})

test('structure and bindings reject a misplaced or unauthorized control value', () => {
  assert.throws(() => calculateParameterExperiment(config, { x0: -2.5 }, limits), { code: 'INVALID_BINDING' })
  assert.throws(() => calculateParameterExperiment(config, { internal: 0 }, limits), { code: 'INVALID_BINDING' })
  assert.throws(() => calculateParameterExperiment({ ...config, sampling: {} }, {}, limits), { code: 'INVALID_STRUCTURE' })
})

test('binary rounding tolerance does not admit a nearby off-grid value', () => {
  assert.doesNotThrow(() => calculateParameterExperiment(config, { alpha: 0.15 }, limits))
  assert.throws(() => calculateParameterExperiment(config, { x0: -2 + 1e-10 }, limits), { code: 'INVALID_BINDING' })
})

test('series share a point budget and each AST has a depth budget', () => {
  const dense = structuredClone(config)
  dense.iteration.steps = 100
  assert.throws(() => calculateParameterExperiment(dense, {}, limits), { code: 'DATA_LIMIT' })

  const nested = structuredClone(config)
  for (let n = 0; n < 17; n += 1) {
    nested.iteration.update = { op: 'abs', args: [nested.iteration.update] }
  }
  assert.throws(() => calculateParameterExperiment(nested, {}, limits), { code: 'DATA_LIMIT' })
})

test('prototype keys do not resolve as bindings', () => {
  const invalid = structuredClone(config)
  invalid.outputs[0].expression = { op: 'var', name: 'constructor' }
  assert.throws(() => calculateParameterExperiment(invalid, {}, limits), { code: 'INVALID_BINDING' })
})

test('computes uniform motion using both sampling endpoints and the final value', () => {
  const sample = fixture('../../ai-learning-backend/src/test/resources/learning-content/r19/parameter-uniform-motion.json')
  const initial = calculateParameterExperiment(sample, {}, limits)
  const slower = calculateParameterExperiment(sample, { speed: 3 }, limits)
  assert.deepEqual(initial.map(output => output.values), [[0, 6, 12, 18], [18]])
  assert.deepEqual(slower.map(output => output.values), [[0, 3, 6, 9], [9]])
})

