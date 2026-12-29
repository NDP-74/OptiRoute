import assert from 'node:assert/strict'
import { after, test } from 'node:test'
import { createServer } from 'vite'

const server = await createServer({
    server: { middlewareMode: true },
    appType: 'custom',
    optimizeDeps: { noDiscovery: true, include: [] },
})
after(() => server.close())
const { absenceCalendarEvents } = await server.ssrLoadModule('/src/utils/absenceCalendar.ts')

test('calendar includes pending and approved leave through the inclusive end date', () => {
    const request = (id, status, startDate, endDate) => ({
        id, status, startDate, endDate, driverFirstName: 'Ada', driverLastName: 'Martin', absenceTypeName: 'Congés',
    })
    const events = absenceCalendarEvents([
        request(1, 'PENDING', '2027-12-31', '2028-01-01'),
        request(2, 'APPROVED', '2028-02-29', '2028-02-29'),
        request(3, 'REJECTED', '2028-02-01', '2028-02-02'),
        request(4, 'CANCELLED', '2028-02-01', '2028-02-02'),
    ])
    assert.equal(events.length, 2)
    assert.equal(events[0].start, '2027-12-31')
    assert.equal(events[0].end, '2028-01-02')
    assert.match(events[0].title, /Martin Ada.*En attente/)
    assert.equal(events[1].end, '2028-03-01')
    assert.match(events[1].title, /Validée/)
    assert.notEqual(events[0].backgroundColor, events[1].backgroundColor)
})
