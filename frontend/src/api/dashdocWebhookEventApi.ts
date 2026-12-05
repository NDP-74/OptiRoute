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

export const setDashdocWebhookQueuePaused = async (paused: boolean): Promise<{ paused: boolean }> => {
    const response = await api.put<{ paused: boolean }>('/dashdoc/webhook-queue', { paused })
    return response.data
}
