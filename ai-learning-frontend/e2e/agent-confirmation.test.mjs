import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { confirmationFields } from '../src/utils/agentConfirmation.js'

const schema = [
  { name: 'title', label: '课程名称', required: true },
  { name: 'categoryId', label: '分类编号' },
  { name: 'categoryName', label: '课程分类' },
  { name: 'description', label: '课程简介' },
  { name: 'status', label: '状态' },
]

test('course confirmation shows AA and BB and hides optional fields and generated defaults', () => {
  const fields = confirmationFields(schema, { title: 'AA', categoryName: 'BB', status: 'DRAFT' }, '新建一门课，名字叫AA，课程分类BB')
  assert.deepEqual(fields.map(field => field.name), ['title', 'categoryName'])
})

test('missing required fields remain available and any-of alternatives are collapsed', () => {
  assert.deepEqual(confirmationFields(schema, {}, '', [['categoryId', 'categoryName']]).map(field => field.name), ['title', 'categoryName'])
  assert.deepEqual(confirmationFields(schema, { title: 'AA', categoryName: 'BB' }, '', [['categoryId', 'categoryName']]).map(field => field.name), ['title', 'categoryName'])
})

test('explicit zero and false survive and empty values are omitted', () => {
  const fields = [{ name: 'sort', label: '排序' }, { name: 'enabled', label: '启用' }, { name: 'empty' }]
  assert.deepEqual(confirmationFields(fields, { sort: 0, enabled: false, empty: '' }, '排序0，启用false').map(field => field.name), ['sort', 'enabled'])
})

test('legacy pending actions without original text show populated fields', () => {
  assert.deepEqual(confirmationFields(schema, { title: 'AA', categoryId: 2 }).map(field => field.name), ['title', 'categoryId'])
})

test('selection preserves original field metadata and does not mutate execution values', () => {
  const parameters = { title: 'AA', status: 'DRAFT' }
  assert.equal(confirmationFields(schema, parameters, '名字AA')[0], schema[0])
  assert.deepEqual(parameters, { title: 'AA', status: 'DRAFT' })
})

test('the unified assistant renders filtered business fields', () => {
  const source = readFileSync(new URL('../src/components/assistant/AssistantConversation.vue', import.meta.url), 'utf8')
  assert.match(source, /confirmationFields\(/)
  assert.doesNotMatch(source, /Object\.entries\(parameters\)/)
})
