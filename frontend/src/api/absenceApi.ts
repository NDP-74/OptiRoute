import api from '@/api/axios'

export type AbsenceStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'

export interface AbsenceType {
    id: number
    name: string
    paid: boolean
}

export interface AbsenceRequest {
    id: number
    driverId: number
    driverFirstName: string
    driverLastName: string
    absenceTypeId: number
    absenceTypeName: string
    startDate: string
    startPart: 'MORNING' | 'AFTERNOON'
    endDate: string
    endPart: 'MORNING' | 'AFTERNOON'
    status: AbsenceStatus
    createdAt: string
    decidedAt: string | null
    decidedByLogin: string | null
    decisionReason: string | null
}

export const getAbsenceTypes = async () => (await api.get<AbsenceType[]>('/absences/types')).data
export const createAbsenceType = async (name: string, paid: boolean) =>
    (await api.post<AbsenceType>('/absences/types', { name, paid })).data
export const updateAbsenceType = async (id: number, name: string, paid: boolean) =>
    (await api.put<AbsenceType>(`/absences/types/${id}`, { name, paid })).data
export const deleteAbsenceType = async (id: number): Promise<void> => {
    await api.delete(`/absences/types/${id}`)
}
export const getAbsenceRequests = async () => (await api.get<AbsenceRequest[]>('/absences/requests')).data
export const decideAbsenceRequest = async (id: number, decision: 'APPROVED' | 'REJECTED', reason: string | null) =>
    (await api.post<AbsenceRequest>(`/absences/requests/${id}/decision`, { decision, reason })).data
