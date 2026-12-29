import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { runInNewContext } from 'node:vm'
import { compileScript, parse } from '@vue/compiler-sfc'
import ts from 'typescript'
import * as vue from 'vue'

function feesPage(fetch) {
  const source = readFileSync(new URL('../src/views/FeesView.vue', import.meta.url), 'utf8')
  const { descriptor } = parse(source)
  const compiled = ts.transpileModule(compileScript(descriptor, { id: 'fees-test' }).content, {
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

const overview = { today: '2026-12-29', types: [{ id: 4, label: 'Repas' }], pending: [], month: [] }

test('manual declaration sends only the action type and date', async () => {
  let payload
  const state = feesPage(async (_url, options) => {
    if (options.method === 'POST') {
      payload = JSON.parse(options.body)
      return { ok: true }
    }
    return { ok: true, json: async () => overview }
  })
  state.data.value = overview
  state.typeId.value = '4'
  state.actionDate.value = '2026-12-28'
  await state.create()
  assert.deepEqual(payload, { costParameterId: 4, actionDate: '2026-12-28' })
  assert.equal(state.tab.value, 'month')
  assert.equal(state.showForm.value, false)
})

test('an uncertain submission cannot be repeated before refreshing', async () => {
  let posts = 0
  const state = feesPage(async (_url, options) => {
    if (options.method === 'POST') {
      posts++
      throw new Error('Connection lost')
    }
    return { ok: true, json: async () => overview }
  })
  state.data.value = overview
  state.showForm.value = true
  state.typeId.value = '4'
  state.actionDate.value = '2026-12-28'
  await state.create()
  await state.create()
  assert.equal(posts, 1)
  assert.equal(state.unknown.value, true)
  await state.load()
  assert.equal(state.unknown.value, false)
  assert.equal(state.showForm.value, false)
  assert.match(state.success.value, /Vérifiez vos frais/)
})
