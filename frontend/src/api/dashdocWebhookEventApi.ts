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

export const getDashdocWebhookEvents = async (page: number): Promise<DashdocWebhookEventPage> => {
    const response = await api.get<DashdocWebhookEventPage>('/dashdoc/webhook-events', { params: { page } })
    return response.data
}
