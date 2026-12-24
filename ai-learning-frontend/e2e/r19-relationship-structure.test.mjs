import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
import test from 'node:test'
import {
  prepareRelationshipStructure,
  relationshipGraphLayout,
  visibleRelationshipTree
} from '../src/components/learning/r19/relationshipStructure.js'

const fixture = relative => JSON.parse(readFileSync(new URL(relative, import.meta.url), 'utf8'))
const lesson = fixture('../../ai-learning-backend/src/main/resources/learning-content/r19/examples/relationship-structure.json')
const limits = fixture('../../ai-learning-backend/src/main/resources/learning-content/r19/limits.json')
const original = lesson.blocks.find(block => block.type === 'activity').config
const visibleIds = rows => rows.map(row => row.node.id)

test('expands the shared two-level fixture and resolves the selected relationship', () => {
  const model = prepareRelationshipStructure(original, limits)
  assert.equal(model.root.id, 'book')
  assert.deepEqual(visibleIds(visibleRelationshipTree(model, new Set())), ['book'])
  assert.deepEqual(visibleIds(visibleRelationshipTree(model, new Set(['book']))), ['book', 'chapter'])
  const rows = visibleRelationshipTree(model, new Set(['book', 'chapter']))
  assert.deepEqual(visibleIds(rows), ['book', 'chapter', 'section'])
  assert.equal(rows[2].depth, 2)
  assert.deepEqual(
    [model.nodesById.get(rows[2].edge.source).label, rows[2].edge.label, model.nodesById.get(rows[2].edge.target).label],
    ['第一章', '包含小节', '第一节']
  )
})

test('configured expansion sets the initial visible path for a reset', () => {
  const model = prepareRelationshipStructure({ ...original, initialExpanded: ['book', 'chapter'] }, limits)
  assert.deepEqual(visibleIds(visibleRelationshipTree(model, new Set(model.initialExpanded))), ['book', 'chapter', 'section'])
})

test('accepts cycles in graphs and places shared nodes inside a bounded static layout', () => {
  const config = { layout: 'graph', nodes: original.nodes, edges: [
    ...original.edges,
    { id: 'section-book', source: 'section', target: 'book', label: '回到课本' }
  ] }
  const model = prepareRelationshipStructure(config, limits)
  assert.equal(model.edges.length, 3)
  const layout = relationshipGraphLayout(model.nodes, model.edges)
  assert.equal(layout.nodes.length, 3)
  assert.equal(layout.edges.length, 3)
  assert.ok(layout.nodes.every(node => node.x >= 10 && node.x <= 90 && node.y >= 10 && node.y <= 90))
  assert.ok(layout.edges.every(edge => edge.width > 0 && Number.isFinite(edge.angle)))
  assert.deepEqual(layout, relationshipGraphLayout(model.nodes, model.edges))
})

test('rejects missing endpoints, duplicate IDs and invalid expanded items', () => {
  const variants = [
    { ...original, edges: [{ ...original.edges[0], target: 'unknown' }, ...original.edges.slice(1)] },
    { ...original, nodes: [...original.nodes, original.nodes[0]] },
    { ...original, edges: [...original.edges, original.edges[0]] },
    { ...original, initialExpanded: ['unknown'] },
    { ...original, initialExpanded: ['book', 'book'] },
    { ...original, layout: 'graph' }
  ]
  for (const variant of variants) {
    assert.throws(() => prepareRelationshipStructure(variant, limits), { code: 'INVALID_BINDING' })
  }
})

test('a tree needs a single root, a single parent per child, and no unreachable cycles', () => {
  const node = { id: 'extra', label: '另一节点' }
  const variants = [
    { ...original, nodes: [...original.nodes, node] },
    { ...original, edges: [...original.edges, { id: 'book-section', source: 'book', target: 'section', label: '包含' }] },
    { ...original, nodes: [...original.nodes, node], edges: [...original.edges, { id: 'extra-loop', source: 'extra', target: 'extra', label: '环' }] },
    { ...original, edges: [...original.edges, { id: 'root-cycle', source: 'section', target: 'book', label: '环' }] }
  ]
  for (const variant of variants) {
    assert.throws(() => prepareRelationshipStructure(variant, limits), { code: 'INVALID_BINDING' })
  }
})

test('enforces active node, edge and encoded configuration budgets', () => {
  assert.throws(() => prepareRelationshipStructure(original, { content: { maxGraphNodes: 2 } }), { code: 'DATA_LIMIT' })
  assert.throws(() => prepareRelationshipStructure(original, { content: { maxGraphEdges: 1 } }), { code: 'DATA_LIMIT' })
  assert.throws(() => prepareRelationshipStructure(original, { content: { maxActivityConfigUtf8Bytes: 120 } }), { code: 'DATA_LIMIT' })
  const largeGraph = {
    layout: 'graph',
    nodes: Array.from({ length: 31 }, (_, i) => ({ id: 'node-' + i, label: '节点' })),
    edges: []
  }
  assert.throws(() => prepareRelationshipStructure(largeGraph, { content: { maxGraphNodes: 100 } }), { code: 'DATA_LIMIT' })
})
