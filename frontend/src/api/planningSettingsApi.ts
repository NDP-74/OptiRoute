import api from './axios'

export interface PlanningSettings {
    dayStartTime: string
    dayEndTime: string
    shortDistanceParkingMaxDistanceKm: number
    dashdocWebhookPaused: boolean
}

export const getPlanningSettings = async (): Promise<PlanningSettings> =>
    (await api.get<PlanningSettings>('/planning-settings')).data

export const updatePlanningSettings = async (settings: PlanningSettings): Promise<PlanningSettings> =>
    (await api.put<PlanningSettings>('/planning-settings', settings)).data
