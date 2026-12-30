import type { DriverFee, FeeStatus } from '@/api/driverFeeApi'

const labels: Record<FeeStatus, string> = { PENDING: 'En attente', CONFIRMED: 'Confirmé', DENIED: 'Décliné' }

export function feeStatusLabel(fee: DriverFee): string {
    return fee.origin === 'DRIVER' ? 'Ajout conducteur' : labels[fee.status]
}

export function feeCardClass(fee: DriverFee): string {
    if (fee.origin === 'DRIVER') return 'border-violet-200 bg-violet-50 text-violet-900'
    if (fee.status === 'DENIED') return 'border-red-200 bg-red-50 text-red-900'
    if (fee.status === 'PENDING') return 'border-blue-200 bg-blue-50 text-blue-900'
    return 'border-emerald-200 bg-emerald-50 text-emerald-900'
}
