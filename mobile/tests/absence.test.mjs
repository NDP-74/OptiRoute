import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { runInNewContext } from 'node:vm'
import { compileScript, parse } from '@vue/compiler-sfc'
import ts from 'typescript'
import * as vue from 'vue'

function absencePage(fetch) {
  const source = readFileSync(new URL('../src/views/AbsenceView.vue', import.meta.url), 'utf8')
  const { descriptor } = parse(source)
  const script = compileScript(descriptor, { id: 'absence-test' })
  const compiled = ts.transpileModule(script.content, {
    compilerOptions: { module: ts.ModuleKind.CommonJS },
  }).outputText
  const exports = {}
  runInNewContext(compiled, {
    exports, fetch,
    require(id) {
      if (id === 'vue') return { ...vue, onMounted() {} }
      if (id === 'vue-router') return {}
      if (id === '@/api/baseUrl') return { apiBaseUrl: '' }
      if (id === '@/stores/driverAccess') return { useDriverAccessStore: () => ({ token: 'test' }) }
      throw new Error(`Unexpected import: ${id}`)
    },
  })
  return exports.default.setup({}, { expose() {} })
}

function request(id, status, startDate, endDate = startDate, startPart = 'MORNING') {
  return { id, status, startDate, endDate, startPart, endPart: 'AFTERNOON', typeName: 'Congés' }
}

test('shows ongoing and future pending or approved requests before history without mutating the list', () => {
  const state = absencePage()
  const requests = [
    request('past', 'APPROVED', '2026-12-20'),
    request('future', 'PENDING', '2027-01-05'),
    request('rejected', 'REJECTED', '2027-01-08'),
    request('ongoing', 'APPROVED', '2026-12-28', '2026-12-30'),
    request('cancelled', 'CANCELLED', '2027-01-07'),
    request('today-afternoon', 'PENDING', '2026-12-29', '2026-12-29', 'AFTERNOON'),
    request('today-morning', 'APPROVED', '2026-12-29'),
    request('old-pending', 'PENDING', '2026-12-19'),
  ]
  state.data.value = { today: '2026-12-29', types: [], requests }
  const ids = section => Array.from(section.requests, item => item.id)
  assert.deepEqual(ids(state.requestSections.value[0]), ['ongoing', 'today-morning', 'today-afternoon', 'future'])
  assert.deepEqual(ids(state.requestSections.value[1]), ['rejected', 'cancelled', 'past', 'old-pending'])
  assert.equal(state.data.value.requests[0].id, 'past')
  assert.equal(state.showForm.value, false)
})

test('opens the form on demand and returns to the list after a successful submission', async () => {
  let sent
  const created = request('new', 'PENDING', '2027-01-04')
  const state = absencePage(async (_url, options) => {
    sent = JSON.parse(options.body)
    return { ok: true, status: 201, json: async () => created }
  })
  state.data.value = { today: '2026-12-29', types: [{ id: '1', name: 'Congés' }], requests: [] }
  state.openForm()
  assert.equal(state.showForm.value, true)
  state.typeId.value = '1'
  state.startDate.value = '2027-01-04'
  state.endDate.value = '2027-01-04'
  await state.submit()
  assert.equal(sent.typeId, '1')
  assert.equal(state.showForm.value, false)
  assert.equal(state.requestSections.value[0].requests[0].id, 'new')
  assert.equal(state.typeId.value, '')
  assert.match(state.success.value, /en attente de validation/)
})

test('invalid dates keep the form open without sending a request', async () => {
  let calls = 0
  const state = absencePage(async () => { calls++ })
  state.data.value = { today: '2026-12-29', types: [], requests: [] }
  state.openForm()
  state.typeId.value = '1'
  state.startDate.value = '2026-12-28'
  state.endDate.value = '2026-12-30'
  await state.submit()
  assert.equal(calls, 0)
  assert.equal(state.showForm.value, true)
  assert.match(state.error.value, /Vérifiez les dates/)
})

test('an unconfirmed submission remains blocked until refreshing returns to the request list', async () => {
  let posts = 0
  const existing = request('existing', 'PENDING', '2027-01-04')
  const state = absencePage(async (_url, options) => {
    if (options.method === 'POST') {
      posts++
      throw new Error('Connection lost')
    }
    return {
      ok: true, status: 200,
      json: async () => ({ today: '2026-12-29', types: [], requests: [existing] }),
    }
  })
  state.data.value = { today: '2026-12-29', types: [], requests: [] }
  state.openForm()
  state.typeId.value = '1'
  state.startDate.value = '2027-01-04'
  state.endDate.value = '2027-01-04'
  await state.submit()
  assert.equal(state.showForm.value, true)
  assert.equal(state.resultUnknown.value, true)
  await state.submit()
  assert.equal(posts, 1)
  await state.load()
  assert.equal(state.resultUnknown.value, false)
  assert.equal(state.showForm.value, false)
  assert.equal(state.requestSections.value[0].requests[0].id, 'existing')
  assert.match(state.success.value, /Vérifiez vos demandes/)
})
