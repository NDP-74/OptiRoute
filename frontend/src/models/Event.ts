export interface EventCreateRequest {
    serviceId: number
    routeId?: number
    costParameterId: number
    pointOfInterestId: number | null
    tractorId: number | null
    semiTrailerId: number | null
    durationMinutes: number
}

export interface PendingEventRequest extends Omit<EventCreateRequest, 'serviceId' | 'routeId'> {
    clientId: number
}

export interface EventResponse {
    id: number
    routeId: number
    costParameterId: number
    costParameterLabel: string
    pointOfInterestId: number | null
    pointOfInterestLabel: string | null
    tractorId: number | null
    semiTrailerId: number | null
    pointOfInterestLatitude: number | null
    pointOfInterestLongitude: number | null
    eventDate: string
    durationMinutes: number
}
