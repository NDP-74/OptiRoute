import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import test from 'node:test'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'
import * as vueRouter from 'vue-router'

const require = createRequire(import.meta.url)

function createTestRouter(auth) {
    const source = readFileSync(new URL('../src/router/index.ts', import.meta.url), 'utf8')
    const compiled = ts.transpileModule(source, {
        compilerOptions: { module: ts.ModuleKind.CommonJS },
    }).outputText
    const exports = {}

    runInNewContext(compiled, {
        exports,
        require(id) {
            if (id === 'vue-router') {
                return { ...vueRouter, createWebHistory: vueRouter.createMemoryHistory }
            }
            if (id === '@/stores/authStore') {
                return { useAuthStore: () => auth }
            }
            if (id.startsWith('@/')) {
                return { default: { name: id } }
            }
            return require(id)
        },
        console,
    })

    return exports.default
}

test('new sections and legacy URLs lead to the intended authenticated views', async () => {
    const router = createTestRouter({ isAuthenticated: true })
    const cases = [
        ['/fleet-management', '/fleet-management/tractors', 'tractors'],
        ['/fleet-management/semiTrailers', '/fleet-management/semiTrailers', 'semiTrailers'],
        ['/rh', '/rh/drivers', 'drivers'],
        ['/rh/absences', '/rh/absences', 'absenceManagement'],
        ['/tools', '/tools/settings', 'planningSettings'],
        ['/tools/operationCosts', '/tools/operationCosts', 'operationCosts'],
        ['/gestion', '/tools/operationCosts', 'operationCosts'],
        ['/gestion/operationCosts', '/tools/operationCosts', 'operationCosts'],
        ['/gestion/drivers', '/rh/drivers', 'drivers'],
        ['/gestion/tractors', '/fleet-management/tractors', 'tractors'],
        ['/gestion/semiTrailers', '/fleet-management/semiTrailers', 'semiTrailers'],
        ['/gestion/absences', '/rh/absences', 'absenceManagement'],
        ['/admin/absences', '/rh/absences', 'absenceManagement'],
        ['/homepage/planning/settings', '/tools/settings', 'planningSettings'],
    ]

    for (const [input, path, name] of cases) {
        await router.push(input)
        assert.equal(router.currentRoute.value.path, path, input)
        assert.equal(router.currentRoute.value.name, name, input)
        assert.ok(router.currentRoute.value.matched.some(record => record.meta.requiresAuth), input)
    }
})

test('new sections require authentication', async () => {
    const router = createTestRouter({ isAuthenticated: false })

    for (const path of ['/fleet-management/tractors', '/rh/absences', '/tools/settings', '/tools/operationCosts']) {
        await router.push(path)
        assert.equal(router.currentRoute.value.path, '/login', path)
    }
})

test('driver fees page requires authentication', async () => {
    const authenticated = createTestRouter({ isAuthenticated: true })
    await authenticated.push('/rh/fees')
    assert.equal(authenticated.currentRoute.value.name, 'driverFees')
    const anonymous = createTestRouter({ isAuthenticated: false })
    await anonymous.push('/rh/fees')
    assert.equal(anonymous.currentRoute.value.path, '/login')
})
