import api from './axios'

export interface DashdocWebhookEvent {
    id: string
    transportUid: string
    eventCreated: string
    payload: string
    status: string
    attempts: number
    nextAttempt: string
    lastError: string | null
}

export interface DashdocWebhookEventPage {
    events: DashdocWebhookEvent[]
    hasNext: boolean
}

export type DashdocWebhookEventSort = 'EVENT_DESC' | 'EVENT_ASC' | 'TRANSPORT' | 'STATUS'

export interface DashdocWebhookEventFilters {
    transport?: string
    status?: string
    from?: string
    to?: string
    sort: DashdocWebhookEventSort
}

export const getDashdocWebhookEvents = async (
    page: number,
    filters: DashdocWebhookEventFilters,
): Promise<DashdocWebhookEventPage> => {
    const response = await api.get<DashdocWebhookEventPage>('/dashdoc/webhook-events', {
        params: {
            page,
            sort: filters.sort,
            transport: filters.transport || undefined,
            status: filters.status || undefined,
            from: filters.from || undefined,
            to: filters.to || undefined,
        },
    })
    return response.data
}

export const getDashdocWebhookQueue = async (): Promise<{ paused: boolean }> => {
    const response = await api.get<{ paused: boolean }>('/dashdoc/webhook-queue')
    return response.data
}

export interface EmptyTripLink {
    id: string
    previousRouteId: number
    nextRouteId: number
    generatedServiceId: number | null
    status: string
    attempts: number
    nextAttempt: string
    warning: string | null
    lastError: string | null
}

export interface EmptyTripLinkPage {
    links: EmptyTripLink[]
    hasNext: boolean
    refreshError: string | null
}

export type EmptyTripSort = 'ID_DESC' | 'ID_ASC' | 'ROUTES' | 'STATUS'
export type EmptyTripStatus = '' | 'PENDING' | 'DONE' | 'FAILED'

export const requestEmptyTripReconciliation = async (): Promise<void> => {
    await api.post('/dashdoc/empty-trips/reconcile')
}

export const getEmptyTripLinks = async (page: number, status: EmptyTripStatus, sort: EmptyTripSort): Promise<EmptyTripLinkPage> => {
    const response = await api.get<EmptyTripLinkPage>('/dashdoc/empty-trips', {
        params: { page, status: status || undefined, sort },
    })
    return response.data
}
