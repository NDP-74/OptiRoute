import type { RouteDto, RouteRequest } from '@/models/route/Route'

export function routingPointsChanged(request: RouteRequest, reference: RouteRequest): boolean {
    const points = [request.origin, ...(request.waypoints ?? []), request.destination]
    const referencePoints = [reference.origin, ...(reference.waypoints ?? []), reference.destination]
    return points.length !== referencePoints.length
        || points.some((point, index) =>
            point.lat !== referencePoints[index]?.lat || point.lng !== referencePoints[index]?.lng)
}

export function missingRouteMode(routes: RouteDto[]): RouteRequest['mode'] | null {
    if (!routes.some(route => route.type === 'FASTEST')) return 'FASTEST'
    if (!routes.some(route => route.type === 'CHEAPEST')) return 'CHEAPEST'
    return null
}
