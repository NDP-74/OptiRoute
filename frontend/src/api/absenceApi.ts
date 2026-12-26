import api from '@/api/axios'

export type BalanceKind = 'CP' | 'RC'
export type AbsenceStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'

export interface AbsenceType {
    id: number
    name: string
    active: boolean
    balanceKind: BalanceKind | null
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
    debitedAccountId: number | null
    debitedDays: number | null
}

export interface LeaveAccount {
    id: number
    driverId: number
    driverFirstName: string
    driverLastName: string
    kind: BalanceKind
    periodStart: string | null
    periodEnd: string | null
    balance: number
    version: number
}

export interface NewLeaveAccount {
    driverId: number
    kind: BalanceKind
    periodStart: string | null
    periodEnd: string | null
    balance: number
}

export interface DecisionPreview {
    days: number
    balanceKind: BalanceKind | null
    accounts: LeaveAccount[]
}

export const getAbsenceTypes = async () => (await api.get<AbsenceType[]>('/absences/types')).data
export const createAbsenceType = async (name: string, balanceKind: BalanceKind | null) =>
    (await api.post<AbsenceType>('/absences/types', { name, balanceKind })).data
export const setAbsenceTypeActive = async (id: number, active: boolean) =>
    (await api.patch<AbsenceType>(`/absences/types/${id}/active`, { active })).data
export const associateAbsenceTypeBalance = async (id: number, balanceKind: BalanceKind) =>
    (await api.patch<AbsenceType>(`/absences/types/${id}/balance-kind`, { balanceKind })).data
export const getAbsenceRequests = async () => (await api.get<AbsenceRequest[]>('/absences/requests')).data
export const getDecisionPreview = async (id: number) =>
    (await api.get<DecisionPreview>(`/absences/requests/${id}/preview`)).data
export const decideAbsenceRequest = async (id: number, decision: 'APPROVED' | 'REJECTED', reason: string | null,
    accountId: number | null, accountVersion: number | null) =>
    (await api.post<AbsenceRequest>(`/absences/requests/${id}/decision`, { decision, reason, accountId, accountVersion })).data
export const getLeaveAccounts = async () => (await api.get<LeaveAccount[]>('/absences/accounts')).data
export const createLeaveAccount = async (input: NewLeaveAccount) =>
    (await api.post<LeaveAccount>('/absences/accounts', input)).data
export const updateLeaveBalance = async (id: number, balance: number, version: number) =>
    (await api.put<LeaveAccount>(`/absences/accounts/${id}/balance`, { balance, version })).data
