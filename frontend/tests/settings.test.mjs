import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { runInNewContext } from 'node:vm'
import { compileScript, parse } from '@vue/compiler-sfc'
import ts from 'typescript'
import * as vue from 'vue'
import { isAxiosError } from 'axios'

function settingsPage(overrides = {}, fileName = 'SettingsView.vue') {
    const source = readFileSync(new URL(`../src/views/${fileName}`, import.meta.url), 'utf8')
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
        getDrivers: async () => [],
        ...overrides,
    }
    runInNewContext(compiled, {
        exports,
        require(id) {
            if (id === 'vue') return { ...vue, onMounted: callback => mounted.push(callback) }
            if (id === '@/api/utils') return { getApiErrorMessage: error => error.message }
            if (id === '@/composables/useNotification') return {
                useNotification: () => ({
                    success: overrides.notifySuccess ?? (() => {}),
                    error: overrides.notifyError ?? (() => {}),
                    warning: overrides.notifyWarning ?? (() => {}),
                }),
            }
            if (id === 'axios') return { isAxiosError }
            if (id.startsWith('@/api/')) return api
            if ([
                'vue-router', 'lucide-vue-next', '@/utils/formatters',
                '@/components/absence/AbsenceMonthGrid.vue',
                '@/components/ui/AppModal.vue',
            ].includes(id)) return { default: {} }
            throw new Error(`Unexpected import: ${id}`)
        },
    })
    return { state: exports.default.setup({}, { expose() {} }), mounted }
}

test('leave settings remain available when planning settings fail to load', async () => {
    const { state, mounted } = settingsPage({
        getPlanningSettings: async () => { throw new Error('Planning indisponible') },
        getAbsenceTypes: async () => [{ id: 1, name: 'Congés', paid: true }],
    })
    await Promise.all(mounted.map(callback => callback()))
    assert.equal(state.settingsLoaded.value, false)
    assert.equal(state.error.value, 'Planning indisponible')
    assert.equal(state.typesLoaded.value, true)
    assert.equal(state.types.value[0].name, 'Congés')
})

test('creates a paid leave type and deletes it from settings', async () => {
    let deletedId
    const { state, mounted } = settingsPage({
        createAbsenceType: async (name, paid) => {
            assert.equal(name, 'Congés')
            assert.equal(paid, true)
            return { id: 1, name, paid }
        },
        deleteAbsenceType: async id => { deletedId = id },
    })
    await Promise.all(mounted.map(callback => callback()))
    state.typeName.value = ' Congés '
    state.typePaid.value = true
    await state.addType()
    assert.equal(state.types.value.length, 1)
    assert.equal(state.typeName.value, '')
    assert.equal(state.typePaid.value, false)
    await state.removeType(state.types.value[0])
    assert.equal(deletedId, 1)
    assert.equal(state.types.value.length, 0)
})

test('failed deletion keeps the type visible and displays the error', async () => {
    const { state, mounted } = settingsPage({
        getAbsenceTypes: async () => [{ id: 1, name: 'Congés', paid: true }],
        deleteAbsenceType: async () => { throw new Error('Type utilisé par des demandes') },
    })
    await Promise.all(mounted.map(callback => callback()))
    await state.removeType(state.types.value[0])
    assert.equal(state.types.value.length, 1)
    assert.equal(state.typesError.value, 'Type utilisé par des demandes')
    assert.equal(state.typesSuccess.value, '')
})

test('edits label and paid flag using a draft and updates the list after saving', async () => {
    const { state, mounted } = settingsPage({
        getAbsenceTypes: async () => [{ id: 1, name: 'Congés', paid: true }],
        updateAbsenceType: async (id, name, paid) => {
            assert.equal(id, 1)
            assert.equal(name, 'Repos')
            assert.equal(paid, false)
            return { id, name, paid }
        },
    })
    await Promise.all(mounted.map(callback => callback()))
    state.editType(state.types.value[0])
    state.editingType.value.name = ' Repos '
    state.editingType.value.paid = false
    assert.equal(state.types.value[0].name, 'Congés')
    assert.equal(state.types.value[0].paid, true)
    await state.saveType()
    assert.equal(state.types.value[0].name, 'Repos')
    assert.equal(state.types.value[0].paid, false)
    assert.equal(state.editingType.value, null)
})

test('failed edit preserves the original type and the draft for correction', async () => {
    const { state, mounted } = settingsPage({
        getAbsenceTypes: async () => [{ id: 1, name: 'Congés', paid: true }],
        updateAbsenceType: async () => { throw new Error('Libellé déjà utilisé') },
    })
    await Promise.all(mounted.map(callback => callback()))
    state.editType(state.types.value[0])
    state.editingType.value.name = 'Repos'
    await state.saveType()
    assert.equal(state.types.value[0].name, 'Congés')
    assert.equal(state.editingType.value.name, 'Repos')
    assert.equal(state.typesError.value, 'Libellé déjà utilisé')
    assert.equal(state.typesBusy.value, false)
})

test('requests default to pending and other statuses remain selectable', async () => {
    const { state, mounted } = settingsPage({
        getAbsenceRequests: async () => [
            { id: 1, status: 'PENDING' }, { id: 2, status: 'APPROVED' }, { id: 3, status: 'REJECTED' },
        ],
    }, 'AbsenceManagementView.vue')
    await Promise.all(mounted.map(callback => callback()))
    assert.equal(state.visibleRequests.value.length, 1)
    assert.equal(state.visibleRequests.value[0].id, 1)
    state.statusFilter.value = 'ALL'
    assert.equal(state.visibleRequests.value.length, 3)
    state.statusFilter.value = 'APPROVED'
    assert.equal(state.visibleRequests.value[0].id, 2)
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

test('refreshing leave requests uses site notifications instead of an inline success message', async () => {
    const notifications = []
    const { state } = settingsPage({
        getAbsenceRequests: async () => [{ id: 1, status: 'PENDING' }],
        notifySuccess: (...args) => notifications.push(args),
    }, 'AbsenceManagementView.vue')
    await state.refreshRequests()
    assert.equal(state.requests.value[0].id, 1)
    assert.deepEqual(notifications, [
        ['Congés actualisés', 'Les demandes et le calendrier ont été actualisés.'],
    ])
    assert.equal(state.busy.value, false)
})

test('failed leave refresh displays the error without a success notification', async () => {
    const notifications = []
    const errors = []
    const { state } = settingsPage({
        getAbsenceRequests: async () => { throw new Error('Actualisation impossible') },
        notifySuccess: (...args) => notifications.push(args),
        notifyError: (...args) => errors.push(args),
    }, 'AbsenceManagementView.vue')
    await state.refreshRequests()
    assert.deepEqual(errors, [['Actualisation impossible', 'Actualisation impossible']])
    assert.equal(notifications.length, 0)
    assert.equal(state.busy.value, false)
})

test('failed initial leave loading notifies and remains retryable', async () => {
    let attempts = 0
    const errors = []
    const { state } = settingsPage({
        getAbsenceRequests: async () => {
            if (++attempts === 1) throw new Error('Chargement indisponible')
            return [{ id: 1 }]
        },
        notifyError: (...args) => errors.push(args),
    }, 'AbsenceManagementView.vue')
    await state.load()
    assert.equal(state.loadFailed.value, true)
    assert.deepEqual(errors, [['Chargement impossible', 'Chargement indisponible']])
    await state.load()
    assert.equal(state.loadFailed.value, false)
    assert.equal(state.requests.value[0].id, 1)
})

test('leave approval and rejection use success notifications and close the modal', async () => {
    for (const status of ['APPROVED', 'REJECTED']) {
        const notifications = []
        const { state } = settingsPage({
            decideAbsenceRequest: async () => ({ id: 1, status }),
            notifySuccess: (...args) => notifications.push(args),
        }, 'AbsenceManagementView.vue')
        state.requests.value = [{ id: 1, status: 'PENDING' }]
        state.openDecision(state.requests.value[0], status)
        await state.submitDecision()
        assert.equal(state.requests.value[0].status, status)
        assert.equal(state.selected.value, null)
        assert.deepEqual(notifications, [[status === 'APPROVED' ? 'Demande acceptée.' : 'Demande refusée.']])
    }
})

test('leave decision failures notify and preserve decision retry safeguards', async () => {
    for (const status of [400, 409, 500]) {
        const errors = []
        const warnings = []
        let calls = 0
        const { state } = settingsPage({
            getAbsenceRequests: async () => [],
            decideAbsenceRequest: async () => {
                calls++
                throw { isAxiosError: true, response: { status }, message: 'Décision indisponible' }
            },
            notifyError: (...args) => errors.push(args),
            notifyWarning: (...args) => warnings.push(args),
        }, 'AbsenceManagementView.vue')
        state.openDecision({ id: 1, status: 'PENDING' }, 'APPROVED')
        await state.submitDecision()
        assert.equal(state.selected.value.id, 1)
        assert.equal(state.busy.value, false)
        assert.equal(state.needsRefresh.value, status !== 400)
        assert.equal(errors.length, status === 400 ? 1 : 0)
        assert.equal(warnings.length, status === 400 ? 0 : 1)
        if (status !== 400) {
            await state.submitDecision()
            assert.equal(calls, 1)
            await state.refreshRequests()
            assert.equal(state.needsRefresh.value, false)
            assert.equal(state.selected.value, null)
        }
    }
})
