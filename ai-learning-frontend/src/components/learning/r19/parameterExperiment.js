const identifier = /^[a-z][a-z0-9_-]{0,63}$/
const mathOperations = {
  neg: { arity: 1, apply: x => -x },
  abs: { arity: 1, apply: Math.abs },
  sqrt: { arity: 1, apply: Math.sqrt },
  add: { arity: 2, apply: (x, y) => x + y },
  sub: { arity: 2, apply: (x, y) => x - y },
  mul: { arity: 2, apply: (x, y) => x * y },
  div: { arity: 2, apply: (x, y) => x / y },
  pow: { arity: 2, apply: Math.pow },
  min: { arity: 2, apply: Math.min },
  max: { arity: 2, apply: Math.max }
}
const maxMagnitude = 1e12
const maxExpressionDepth = 16
const maxExpressionNodes = 128
const floatBits = new DataView(new ArrayBuffer(8))

// Display only. Keep the same allowed operations and expression bounds as the worker.
export function describeFormula(expression, bindings) {
  const operators = { add: '+', sub: '−', mul: '×', div: '÷', pow: '^' }
  let count = 0
  function print(node, depth = 1) {
    if (!node || depth > maxExpressionDepth || ++count > maxExpressionNodes) return '…'
    if (node.op === 'var' || node.op === 'literal') {
      const value = node.op === 'literal' ? node.value : bindings.get(node.name) ?? node.name
      return value < 0 && depth > 1 ? '(' + value + ')' : String(value)
    }
    if (!Object.hasOwn(mathOperations, node.op) || !Array.isArray(node.args)
      || node.args.length !== mathOperations[node.op].arity) return '…'
    const args = node.args.map(item => print(item, depth + 1))
    if (node.op !== 'neg' && !Object.hasOwn(operators, node.op)) return node.op + '(' + args.join(', ') + ')'
    const text = node.op === 'neg' ? '−(' + args[0] + ')' : args.join(' ' + operators[node.op] + ' ')
    return depth > 1 ? '(' + text + ')' : text
  }
  return print(expression)
}

function fail(code) {
  throw Object.assign(new Error(code), { code })
}

function numberWithinBudget(value, code) {
  if (!Number.isFinite(value)) fail(code)
  if (Math.abs(value) > maxMagnitude) fail('DATA_LIMIT')
  return value
}

function compileExpression(expression, knownBindings) {
  let nodes = 0

  function compile(node, depth = 1) {
    nodes += 1
    if (depth > maxExpressionDepth || nodes > maxExpressionNodes) fail('DATA_LIMIT')
    if (!node || typeof node !== 'object') fail('INVALID_FORMULA')

    if (node.op === 'literal') {
      const value = numberWithinBudget(node.value, 'INVALID_FORMULA')
      return () => value
    }
    if (node.op === 'var') {
      if (!knownBindings.has(node.name)) fail('INVALID_BINDING')
      return bindings => bindings.get(node.name)
    }

    const operation = Object.hasOwn(mathOperations, node.op) ? mathOperations[node.op] : null
    if (!operation || !Array.isArray(node.args) || node.args.length !== operation.arity) fail('INVALID_FORMULA')
    const args = node.args.map(argument => compile(argument, depth + 1))
    return bindings => numberWithinBudget(operation.apply(...args.map(read => read(bindings))), 'INVALID_FORMULA')
  }

  return compile(expression)
}

function cap(requested, ceiling) {
  return Number.isSafeInteger(requested) && requested > 0 ? Math.min(requested, ceiling) : ceiling
}

function bind(bindings, id, value) {
  if (typeof id !== 'string' || !identifier.test(id) || bindings.has(id)) fail('INVALID_BINDING')
  bindings.set(id, value)
}

function floatSpacing(value) {
  floatBits.setFloat64(0, value)
  const exponent = (floatBits.getUint32(0) >>> 20) & 0x7ff
  return exponent === 0 ? Number.MIN_VALUE : 2 ** (exponent - 1023 - 52)
}

function requireOnGrid(value, min, max, step) {
  const units = (value - min) / step
  const lower = Math.floor(units)
  const rounded = units - lower === 0.5 && lower % 2 === 0 ? lower : Math.round(units)
  const offset = rounded * step
  const nearest = min + offset
  if (value < min || value > max || !Number.isFinite(nearest)) fail('INVALID_BINDING')

  // Allow IEEE-754 rounding, but reject points between the declared control steps.
  const rounding = 4 * Math.max(floatSpacing(value), floatSpacing(min), floatSpacing(offset))
  if (Math.abs(nearest - value) > Math.min(step / 8, rounding)) fail('INVALID_BINDING')
}

function dimensions(config, limits) {
  if (!config || !Array.isArray(config.controls) || !Array.isArray(config.outputs)
    || config.controls.length === 0 || config.outputs.length === 0
    || (config.iteration && config.sampling)
    || (config.constants !== undefined && !Array.isArray(config.constants))) fail('INVALID_STRUCTURE')

  if (config.controls.length > cap(limits.maxAdjustableVariables, 8)
    || config.outputs.length > 8 || (config.constants || []).length > 32) fail('DATA_LIMIT')

  let encoded
  try {
    encoded = new TextEncoder().encode(JSON.stringify(config))
  } catch {
    fail('INVALID_STRUCTURE')
  }
  if (encoded.byteLength > cap(limits.maxActivityConfigUtf8Bytes, 100000)) fail('DATA_LIMIT')

  const steps = config.iteration?.steps
  const samples = config.sampling?.points
  if (config.iteration && (!Number.isSafeInteger(steps) || steps < 1)) fail('INVALID_STRUCTURE')
  if (config.sampling && (!Number.isSafeInteger(samples) || samples < 2)) fail('INVALID_STRUCTURE')
  if (steps > cap(limits.maxSteps, 100)) fail('DATA_LIMIT')

  const frameCount = config.iteration ? steps + 1 : config.sampling ? samples : 1
  const seriesCount = config.outputs.filter(output => output?.view === 'series').length
  if (seriesCount > 0 && !config.iteration && !config.sampling) fail('INVALID_STRUCTURE')
  if ((config.sampling && samples > 200)
    || seriesCount * frameCount > cap(limits.maxChartPoints, 200)) fail('DATA_LIMIT')
  return frameCount
}

function readControls(config, overrides) {
  const bindings = new Map()
  for (const control of config.controls) {
    if (!control || typeof control !== 'object') fail('INVALID_STRUCTURE')
    const min = numberWithinBudget(control.min, 'INVALID_BINDING')
    const max = numberWithinBudget(control.max, 'INVALID_BINDING')
    const step = numberWithinBudget(control.step, 'INVALID_BINDING')
    if (min >= max || step <= 0) fail('INVALID_BINDING')
    const initial = numberWithinBudget(control.initial, 'INVALID_BINDING')
    const value = Object.hasOwn(overrides, control.id)
      ? numberWithinBudget(overrides[control.id], 'INVALID_BINDING')
      : initial
    requireOnGrid(initial, min, max, step)
    if (value !== initial) requireOnGrid(value, min, max, step)
    bind(bindings, control.id, value)
  }
  if (Object.keys(overrides).some(id => !bindings.has(id))) fail('INVALID_BINDING')

  for (const constant of config.constants || []) {
    if (!constant || typeof constant !== 'object') fail('INVALID_STRUCTURE')
    bind(bindings, constant.id, numberWithinBudget(constant.value, 'INVALID_BINDING'))
  }
  return bindings
}

export function calculateParameterExperiment(config, overrides = {}, limits = {}) {
  const frameCount = dimensions(config, limits?.content ?? {})
  const bindings = readControls(config, overrides)
  const iteration = config.iteration
  const sampling = config.sampling
  let updateState
  let samplesAt

  if (iteration) {
    const start = compileExpression(iteration.initial, bindings)(bindings)
    bind(bindings, iteration.stateId, start)
    updateState = compileExpression(iteration.update, bindings)
  } else if (sampling) {
    const from = numberWithinBudget(sampling.from, 'INVALID_BINDING')
    const to = numberWithinBudget(sampling.to, 'INVALID_BINDING')
    if (from >= to) fail('INVALID_BINDING')
    bind(bindings, sampling.sampleId, from)
    samplesAt = index => index === frameCount - 1 ? to : from + (to - from) * (index / (frameCount - 1))
  }

  const outputs = config.outputs.map(output => {
    if (!output || typeof output.label !== 'string' || !['value', 'series'].includes(output.view)) fail('INVALID_STRUCTURE')
    return {
      result: { label: output.label, view: output.view, values: [] },
      read: compileExpression(output.expression, bindings)
    }
  })

  for (let index = 0; index < frameCount; index += 1) {
    if (updateState && index > 0) bindings.set(iteration.stateId, updateState(bindings))
    if (samplesAt) bindings.set(sampling.sampleId, samplesAt(index))
    for (const { result, read } of outputs) {
      if (result.view === 'series' || index === frameCount - 1) result.values.push(read(bindings))
    }
  }
  return outputs.map(output => output.result)
}

