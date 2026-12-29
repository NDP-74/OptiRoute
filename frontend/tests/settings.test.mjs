import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { runInNewContext } from 'node:vm'
import { compileScript, parse } from '@vue/compiler-sfc'
import ts from 'typescript'
import * as vue from 'vue'

function settingsPage(overrides = {}) {
    const source = readFileSync(new URL('../src/views/SettingsView.vue', import.meta.url), 'utf8')
    const { descriptor } = parse(source)
    const script = compileScript(descriptor, { id: 'settings-test' })
    const compiled = ts.transpileModule(script.content, {
        compilerOptions: { module: ts.ModuleKind.CommonJS },
    }).outputText
    const mounted = []
    const exports = {}
    const api = {
        getPlanningSettings: async () => ({ dayStartTime: '06:00', dayEndTime: '19:00' }),
        getAbsenceTypes: async () => [],
        ...overrides,
    }
    runInNewContext(compiled, {
        exports,
        require(id) {
            if (id === 'vue') return { ...vue, onMounted: callback => mounted.push(callback) }
            if (id === '@/api/utils') return { getApiErrorMessage: error => error.message }
            if (id.startsWith('@/api/')) return api
            throw new Error(`Unexpected import: ${id}`)
        },
    })
    return { state: exports.default.setup({}, { expose() {} }), mounted }
}

test('leave settings remain available when planning settings fail to load', async () => {
    const { state, mounted } = settingsPage({
        getPlanningSettings: async () => { throw new Error('Planning indisponible') },
        getAbsenceTypes: async () => [{ id: 1, name: 'Congés', paid: true, active: true }],
    })
    await Promise.all(mounted.map(callback => callback()))
    assert.equal(state.settingsLoaded.value, false)
    assert.equal(state.error.value, 'Planning indisponible')
    assert.equal(state.typesLoaded.value, true)
    assert.equal(state.types.value[0].name, 'Congés')
})

test('creates a paid leave type and deactivates it from settings', async () => {
    const { state, mounted } = settingsPage({
        createAbsenceType: async (name, paid) => {
            assert.equal(name, 'Congés')
            assert.equal(paid, true)
            return { id: 1, name, paid, active: true }
        },
        setAbsenceTypeActive: async (id, active) => ({ id, name: 'Congés', paid: true, active }),
    })
    await Promise.all(mounted.map(callback => callback()))
    state.typeName.value = ' Congés '
    state.typePaid.value = true
    await state.addType()
    assert.equal(state.types.value.length, 1)
    assert.equal(state.typeName.value, '')
    assert.equal(state.typePaid.value, false)
    await state.toggleType(state.types.value[0])
    assert.equal(state.types.value[0].active, false)
})

test('leave loading failures do not block planning and can be retried', async () => {
    let attempts = 0
    const { state, mounted } = settingsPage({
        getAbsenceTypes: async () => {
            if (++attempts === 1) throw new Error('Congés indisponibles')
            return []
        },
    })
    await Promise.all(mounted.map(callback => callback()))
    assert.equal(state.settingsLoaded.value, true)
    assert.equal(state.typesLoaded.value, false)
    assert.equal(state.typesError.value, 'Congés indisponibles')
    await state.loadTypes()
    assert.equal(state.typesLoaded.value, true)
    assert.equal(state.typesError.value, '')
})
