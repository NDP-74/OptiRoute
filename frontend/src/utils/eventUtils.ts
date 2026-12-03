import type { EventResponse, PendingEventRequest } from '@/models/Event'

export function toPendingEvents(events: EventResponse[], tractorId: number | null,
    semiTrailerId: number | null): PendingEventRequest[] {
    return events.map(event => {
        const assignedTractor = event.tractorId != null
        const assignedVehicle = assignedTractor ? tractorId : semiTrailerId
        if (assignedVehicle == null) {
            throw new Error('Un événement est associé à un véhicule qui n’est plus sélectionné.')
        }
        return {
            clientId: event.id,
            costParameterId: event.costParameterId,
            pointOfInterestId: event.pointOfInterestId,
            tractorId: assignedTractor ? assignedVehicle : null,
            semiTrailerId: assignedTractor ? null : assignedVehicle,
            durationMinutes: event.durationMinutes,
        }
    })
}
