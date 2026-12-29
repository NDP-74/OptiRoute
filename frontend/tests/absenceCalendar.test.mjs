import assert from 'node:assert/strict'
import { after, test } from 'node:test'
import { createSSRApp, h } from 'vue'
import { renderToString } from '@vue/server-renderer'
import { createServer } from 'vite'

const server = await createServer({
    server: { middlewareMode: true },
    appType: 'custom',
    optimizeDeps: { noDiscovery: true, include: [] },
})
after(() => server.close())
const { buildAbsenceMonth } = await server.ssrLoadModule('/src/utils/absenceCalendar.ts')
const { default: AbsenceMonthGrid } = await server.ssrLoadModule('/src/components/absence/AbsenceMonthGrid.vue')
const driver = { id: 1, firstName: 'Ada', lastName: 'Martin' }
const request = (id, status, startDate, endDate, startPart = 'MORNING', endPart = 'AFTERNOON') => ({
    id, status, startDate, endDate, startPart, endPart,
    driverId: 1, driverFirstName: 'Ada', driverLastName: 'Martin', absenceTypeName: 'Congés',
})

test('one continuous card covers inclusive days and clips across month boundaries', () => {
    const grid = buildAbsenceMonth([
        request(1, 'APPROVED', '2027-12-29', '2028-01-03'),
        request(2, 'PENDING', '2028-01-30', '2028-02-02'),
        request(3, 'REJECTED', '2028-01-10', '2028-01-12'),
        request(4, 'CANCELLED', '2028-01-15', '2028-01-18'),
        request(5, 'APPROVED', '2028-02-03', '2028-02-05'),
    ], [driver], 2028, 0)
    assert.equal(grid.days.length, 21)
    assert.equal(grid.rows.length, 1)
    assert.equal(grid.rows[0].cards.length, 2)
    assert.deepEqual(grid.rows[0].cards.map(card => [card.start, card.span]), [[0, 2], [40, 2]])
})

test('half-days retain their width and adjacent requests remain separate on one row', () => {
    const grid = buildAbsenceMonth([
        request(1, 'PENDING', '2028-02-29', '2028-02-29', 'MORNING', 'MORNING'),
        request(2, 'APPROVED', '2028-02-29', '2028-02-29', 'AFTERNOON', 'AFTERNOON'),
    ], [driver], 2028, 1)
    assert.equal(grid.days.length, 21)
    assert.equal(grid.days[20].key, '2028-02-29')
    assert.deepEqual(grid.rows[0].cards.map(card => [card.start, card.span, card.lane]), [[40, 1, 0], [41, 1, 0]])
    assert.equal(grid.rows[0].lanes, 1)
})

test('overlapping cards do not cover each other and drivers without leave stay visible', () => {
    const grid = buildAbsenceMonth([
        request(1, 'PENDING', '2028-01-01', '2028-01-03'),
        request(2, 'APPROVED', '2028-01-02', '2028-01-04'),
    ], [driver, { id: 2, firstName: 'Bob', lastName: 'Durand' }], 2028, 0)
    const row = grid.rows.find(row => row.id === 1)
    assert.equal(row.lanes, 2)
    assert.deepEqual(row.cards.map(card => card.lane), [0, 1])
    assert.equal(grid.rows.find(row => row.id === 2).cards.length, 0)
    assert.ok(grid.days.every(day => !day.weekend))
    assert.equal(grid.days[0].key, '2028-01-03')
})

test('hides weekend-only requests and keeps one card across a weekend', () => {
    const grid = buildAbsenceMonth([
        request(1, 'APPROVED', '2028-01-07', '2028-01-10', 'AFTERNOON', 'MORNING'),
        request(2, 'PENDING', '2028-01-08', '2028-01-09'),
    ], [driver], 2028, 0)
    assert.equal(grid.rows[0].cards.length, 1)
    assert.equal(grid.rows[0].cards[0].request.id, 1)
    assert.equal(grid.rows[0].cards[0].start, 9)
    assert.equal(grid.rows[0].cards[0].span, 2)
})

test('renders wider flexible weekday columns and a single accessible card', async () => {
    const now = new Date()
    const prefix = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
    const lastDay = new Date(now.getFullYear(), now.getMonth() + 1, 0).getDate()
    let weekdays = 0
    for (let day = 1; day <= lastDay; day++) {
        const weekday = new Date(now.getFullYear(), now.getMonth(), day).getDay()
        if (weekday !== 0 && weekday !== 6) weekdays++
    }
    const html = await renderToString(createSSRApp({
        render: () => h(AbsenceMonthGrid, {
            drivers: [driver],
            requests: [request(1, 'APPROVED', `${prefix}-01`, `${prefix}-${lastDay}`)],
        }),
    }))
    assert.equal((html.match(/class="[^"]*\bleave-card\b/g) ?? []).length, 1)
    assert.ok(html.includes(`grid-column:1 / span ${weekdays * 2}`))
    assert.match(html, /aria-label="Martin Ada · Congés · Validée/)
    assert.ok(html.includes(`min-width:${200 + weekdays * 40}px`))
    assert.match(html, /minmax\(20px, 1fr\)/)
    assert.doesNotMatch(html, /<span>sam\.<\/span>|<span>dim\.<\/span>/)
    assert.match(html, /Mois précédent/)
    assert.match(html, /Mois suivant/)
})
