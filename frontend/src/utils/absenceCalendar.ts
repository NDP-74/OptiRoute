import type { EventInput } from '@fullcalendar/core'
import type { AbsenceRequest } from '@/api/absenceApi'

export function absenceCalendarEvents(requests: AbsenceRequest[]): EventInput[] {
    return requests.filter(item => item.status === 'PENDING' || item.status === 'APPROVED').map(item => {
        const [year, month, day] = item.endDate.split('-').map(Number)
        const end = new Date(Date.UTC(year!, month! - 1, day! + 1)).toISOString().slice(0, 10)
        const pending = item.status === 'PENDING'
        return {
            id: String(item.id),
            title: `${item.driverLastName} ${item.driverFirstName} · ${item.absenceTypeName} (${pending ? 'En attente' : 'Validée'})`,
            start: item.startDate,
            end,
            allDay: true,
            backgroundColor: pending ? '#b45309' : '#15803d',
            borderColor: pending ? '#b45309' : '#15803d',
        }
    })
}
