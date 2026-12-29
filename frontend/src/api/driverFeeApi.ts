import api from '@/api/axios'

export type FeeStatus = 'PENDING' | 'CONFIRMED' | 'DENIED'
export interface DriverFee {
    id: number
    driverId: number
    costParameterId: number
    label: string
    actionDate: string
    origin: 'ESTIMATED' | 'DRIVER'
    status: FeeStatus
    createdAt: string
    dueAt: string
    respondedAt: string | null
    overdue: boolean
}

export async function getDriverFees(driverId: number, month: string): Promise<DriverFee[]> {
    return (await api.get<DriverFee[]>('/fees', { params: { driverId, month } })).data
}
