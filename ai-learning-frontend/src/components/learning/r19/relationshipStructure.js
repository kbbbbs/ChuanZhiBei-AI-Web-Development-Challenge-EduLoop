const identifier = /^[a-z][a-z0-9_-]{0,63}$/
const maxNodes = 30
const maxEdges = 60
const maxBytes = 100_000
const maxRuntimeMs = 1000

function fail(code, path, message) {
  throw Object.assign(new Error(message), { code, path })
}

function effectiveLimit(value, maximum) {
  return Number.isInteger(value) && value >= 0 ? Math.min(value, maximum) : maximum
}

function budgetCheck(deadline) {
  if (performance.now() >= deadline) {
    fail('RUNTIME_LIMIT', '', '关系结构计算超时')
  }
}

function checkObject(value, fields, path) {
  if (!value || typeof value !== 'object' || Array.isArray(value)
      || Object.keys(value).some(key => !fields.includes(key))) {
    fail('INVALID_STRUCTURE', path, '关系结构包含无效字段')
  }
}

function checkId(value, path) {
  if (typeof value !== 'string' || !identifier.test(value)) {
    fail('INVALID_BINDING', path, '关系结构标识无效')
  }
}

function checkText(value, maxLength, path) {
  if (typeof value !== 'string' || !value.length || value.length > maxLength * 2
      || Array.from(value).length > maxLength) {
    fail('INVALID_STRUCTURE', path, '关系结构说明无效')
  }
}

function checkCount(items, maximum, path) {
  if (!Array.isArray(items)) {
    fail('INVALID_STRUCTURE', path, '请提供关系结构列表')
  }
  if (items.length > maximum) {
    fail('DATA_LIMIT', path, '关系结构超出数量限制')
  }
}

export function prepareRelationshipStructure(config, limits) {
  const allowedRuntime = Number.isFinite(limits?.runtime?.interactionTimeoutMs)
    && limits.runtime.interactionTimeoutMs > 0
    ? Math.min(limits.runtime.interactionTimeoutMs, maxRuntimeMs)
    : maxRuntimeMs
  const deadline = performance.now() + allowedRuntime

  checkObject(config, ['layout', 'nodes', 'edges', 'initialExpanded'], '')
  if (config.layout !== 'tree' && config.layout !== 'graph') {
    fail('INVALID_STRUCTURE', '/layout', '关系结构布局不受支持')
  }
  checkCount(config.nodes, effectiveLimit(limits?.content?.maxGraphNodes, maxNodes), '/nodes')
  checkCount(config.edges, effectiveLimit(limits?.content?.maxGraphEdges, maxEdges), '/edges')
  if (!config.nodes.length) fail('INVALID_STRUCTURE', '/nodes', '关系结构需要节点')

  const nodesById = new Map()
  const children = new Map()
  const edgesById = new Map()
  const incoming = new Set()
  const nodes = config.nodes.map((node, index) => {
    budgetCheck(deadline)
    const path = '/nodes/' + index
    checkObject(node, ['id', 'label', 'description'], path)
    checkId(node.id, path + '/id')
    checkText(node.label, 120, path + '/label')
    if (Object.hasOwn(node, 'description')) checkText(node.description, 500, path + '/description')
    if (nodesById.has(node.id)) fail('INVALID_BINDING', path + '/id', '节点标识重复')
    const copy = { id: node.id, label: node.label, description: node.description }
    nodesById.set(node.id, copy)
    children.set(node.id, [])
    return copy
  })
  const edges = config.edges.map((edge, index) => {
    budgetCheck(deadline)
    const path = '/edges/' + index
    checkObject(edge, ['id', 'source', 'target', 'label'], path)
    checkId(edge.id, path + '/id')
    checkText(edge.label, 120, path + '/label')
    if (!nodesById.has(edge.source) || !nodesById.has(edge.target)) {
      fail('INVALID_BINDING', path, '连线两端必须是有效节点')
    }
    if (edgesById.has(edge.id)) fail('INVALID_BINDING', path + '/id', '连线标识重复')
    if (config.layout === 'tree' && incoming.has(edge.target)) {
      fail('INVALID_BINDING', path + '/target', '树的子节点只能有一个父节点')
    }
    const copy = { id: edge.id, source: edge.source, target: edge.target, label: edge.label }
    edgesById.set(edge.id, copy)
    incoming.add(edge.target)
    children.get(edge.source).push(copy)
    return copy
  })

  const hasInitialExpanded = Object.hasOwn(config, 'initialExpanded')
  const initialExpanded = hasInitialExpanded ? config.initialExpanded : []
  if (!Array.isArray(initialExpanded) || initialExpanded.length > nodes.length
      || (config.layout === 'graph' && hasInitialExpanded)
      || new Set(initialExpanded).size !== initialExpanded.length
      || initialExpanded.some(id => !nodesById.has(id))) {
    fail('INVALID_BINDING', '/initialExpanded', '初始展开节点无效')
  }

  const model = { layout: config.layout, nodes, edges, nodesById, edgesById, children,
    initialExpanded: [...initialExpanded], root: null }
  if (config.layout === 'tree') {
    const roots = nodes.filter(node => !incoming.has(node.id))
    if (roots.length !== 1) fail('INVALID_BINDING', '/edges', '树需要一个根节点')
    model.root = roots[0]
    if (visibleRelationshipTree(model, new Set(nodesById.keys())).length !== nodes.length) {
      fail('INVALID_BINDING', '/edges', '树需要连通且无环')
    }
  }

  const capacity = effectiveLimit(limits?.content?.maxActivityConfigUtf8Bytes, maxBytes)
  if (new TextEncoder().encode(JSON.stringify(config)).length > capacity) {
    fail('DATA_LIMIT', '', '关系结构超过活动配置容量')
  }
  budgetCheck(deadline)
  return model
}

export function visibleRelationshipTree(model, expanded) {
  if (!model.root) return []
  const rows = []
  const visited = new Set()
  const pending = [{ node: model.root, edge: null, depth: 0 }]
  while (pending.length) {
    const row = pending.pop()
    if (visited.has(row.node.id)) continue
    visited.add(row.node.id)
    rows.push(row)
    if (!expanded.has(row.node.id)) continue
    const edges = model.children.get(row.node.id)
    for (let i = edges.length - 1; i >= 0; i -= 1) {
      const edge = edges[i]
      pending.push({ node: model.nodesById.get(edge.target), edge, depth: row.depth + 1 })
    }
  }
  return rows
}

export function relationshipGraphLayout(nodes, edges) {
  const positions = nodes.map((node, index) => {
    const angle = index / nodes.length * Math.PI * 2 - Math.PI / 2
    const radius = nodes.length > 1 ? 40 : 0
    return { id: node.id, order: index + 1, x: 50 + Math.cos(angle) * radius, y: 50 + Math.sin(angle) * radius }
  })
  const positionsById = new Map(positions.map(position => [position.id, position]))
  const lines = edges.map(edge => {
    const source = positionsById.get(edge.source)
    const target = positionsById.get(edge.target)
    const horizontal = target.x - source.x
    const vertical = target.y - source.y
    return { id: edge.id, x: source.x, y: source.y, width: Math.hypot(horizontal, vertical),
      angle: Math.atan2(vertical, horizontal) * 180 / Math.PI, loop: edge.source === edge.target }
  })
  return { nodes: positions, edges: lines }
}
