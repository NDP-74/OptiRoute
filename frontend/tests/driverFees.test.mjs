import assert from 'node:assert/strict'
import { after, test } from 'node:test'
import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import { createSSRApp, h } from 'vue'
import * as vue from 'vue'
import { renderToString } from '@vue/server-renderer'
import { compileScript, parse } from '@vue/compiler-sfc'
import ts from 'typescript'
import { createServer } from 'vite'

const server = await createServer({
    server: { middlewareMode: true },
    appType: 'custom',
    optimizeDeps: { noDiscovery: true, include: [] },
})
after(() => server.close())
const { default: DriverFeeDayCard } = await server.ssrLoadModule('/src/components/fee/DriverFeeDayCard.vue')

function fee(id, date = '2026-12-10') {
    return { id, label: `Frais ${id}`, actionDate: date, origin: 'ESTIMATED', status: 'PENDING', overdue: false }
}

async function renderDay(fees) {
    return renderToString(createSSRApp({
        render: () => h(DriverFeeDayCard, { day: { key: '2026-12-10', number: 10, weekday: 'jeu.', fees } }),
    }))
}

test('daily card shows at most three fees and counts the remainder', async () => {
    for (const [count, remainder] of [[0, null], [3, null], [4, 'Et 1 autre'], [5, 'Et 2 autres']]) {
        const html = await renderDay(Array.from({ length: count }, (_, index) => fee(index + 1)))
        assert.match(html, /class="h-52 /)
        assert.equal((html.match(/class="block truncate font-semibold"/g) ?? []).length, Math.min(count, 3))
        if (remainder) assert.ok(html.includes(remainder))
        else assert.doesNotMatch(html, /Et \d+ autres?/)
        if (count === 0) assert.match(html, / disabled(?:\s|>)/)
        else assert.doesNotMatch(html, / disabled(?:\s|>)/)
    }
})

test('drawer selection keeps all fees and clears when the driver or month changes', async () => {
    const source = readFileSync(new URL('../src/views/DriverFeesView.vue', import.meta.url), 'utf8')
    const { descriptor } = parse(source)
    const script = compileScript(descriptor, { id: 'driver-fees-test' })
    const compiled = ts.transpileModule(script.content, { compilerOptions: { module: ts.ModuleKind.CommonJS } }).outputText
    const exports = {}
    runInNewContext(compiled, {
        exports,
        require(id) {
            if (id === 'vue') return { ...vue, onMounted() {} }
            if (id === '@/api/driver/driverApi') return { getDrivers: async () => [] }
            if (id === '@/api/driverFeeApi') return { getDriverFees: async () => [] }
            if (id === '@/utils/driverFeeDisplay') return { feeCardClass() {}, feeStatusLabel() {} }
            if (id === '@/utils/formatters') return { formatDate() {}, formatDateTime() {} }
            if (id === 'lucide-vue-next' || id.startsWith('@/components/')) return { default: {} }
            throw new Error(`Unexpected import: ${id}`)
        },
    })
    const state = exports.default.setup({}, { expose() {} })
    const date = `${state.monthKey.value}-10`
    state.fees.value = Array.from({ length: 5 }, (_, index) => fee(index + 1, date))
    state.selectedDayKey.value = date
    assert.equal(state.selectedDay.value.fees.length, 5)
    state.driverId.value = 2
    await vue.nextTick()
    assert.equal(state.selectedDay.value, null)
    state.selectedDayKey.value = date
    state.moveMonth(1)
    await vue.nextTick()
    assert.equal(state.selectedDay.value, null)
})
