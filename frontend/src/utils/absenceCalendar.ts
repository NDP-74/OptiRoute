import type { AbsenceRequest } from '@/api/absenceApi'
import type { DriverSummary } from '@/models/driver/Driver'

export interface AbsenceMonthCard {
    request: AbsenceRequest
    start: number
    span: number
    lane: number
}

export function buildAbsenceMonth(requests: AbsenceRequest[], drivers: DriverSummary[], year: number, month: number) {
    const count = new Date(Date.UTC(year, month + 1, 0)).getUTCDate()
    const days = Array.from({ length: count }, (_, index) => {
        const date = new Date(Date.UTC(year, month, index + 1))
        return {
            key: date.toISOString().slice(0, 10),
            number: index + 1,
            weekday: new Intl.DateTimeFormat('fr-FR', { weekday: 'short', timeZone: 'UTC' }).format(date),
            weekend: date.getUTCDay() === 0 || date.getUTCDay() === 6,
        }
    }).filter(day => !day.weekend)
    const names = new Map(drivers.map(driver => [driver.id, `${driver.lastName} ${driver.firstName}`]))
    for (const request of requests) {
        if (!names.has(request.driverId)) names.set(request.driverId, `${request.driverLastName} ${request.driverFirstName}`)
    }
    const rows = [...names].sort((a, b) => a[1].localeCompare(b[1], 'fr')).map(([id, name]) => {
        const cards = requests.filter(request => request.driverId === id
            && (request.status === 'PENDING' || request.status === 'APPROVED'))
            .map<AbsenceMonthCard | null>(request => {
                const firstDay = days.findIndex(day => day.key >= request.startDate && day.key <= request.endDate)
                if (firstDay < 0) return null
                const afterEnd = days.findIndex(day => day.key > request.endDate)
                const lastDay = afterEnd < 0 ? days.length - 1 : afterEnd - 1
                const start = firstDay * 2
                    + (days[firstDay]?.key === request.startDate && request.startPart === 'AFTERNOON' ? 1 : 0)
                const end = (lastDay + 1) * 2
                    - (days[lastDay]?.key === request.endDate && request.endPart === 'MORNING' ? 1 : 0)
                return { request, start, span: end - start, lane: 0 }
            }).filter((card): card is AbsenceMonthCard => card !== null && card.span > 0)
            .sort((a, b) => a.start - b.start || a.request.id - b.request.id)
        const laneEnds: number[] = []
        for (const card of cards) {
            const available = laneEnds.findIndex(end => end <= card.start)
            card.lane = available < 0 ? laneEnds.length : available
            laneEnds[card.lane] = card.start + card.span
        }
        return { id, name, cards, lanes: Math.max(1, laneEnds.length) }
    })
    return { days, rows }
}
