<script setup lang="ts">
import type { DriverFee } from '@/api/driverFeeApi'
import { feeCardClass, feeStatusLabel } from '@/utils/driverFeeDisplay'
import { formatDate } from '@/utils/formatters'

defineProps<{
    day: { key: string; number: number; weekday: string; fees: DriverFee[] }
}>()
const emit = defineEmits<{ select: [date: string] }>()
</script>

<template>
    <article class="h-52 rounded-xl border border-slate-200 bg-slate-50">
        <button type="button" class="flex h-full w-full flex-col rounded-xl p-2 text-left transition enabled:hover:bg-slate-100 enabled:focus-visible:outline-2 enabled:focus-visible:outline-blue-600 disabled:cursor-default"
            :disabled="day.fees.length === 0" :aria-label="`${formatDate(day.key)} : ${day.fees.length} frais${day.fees.length ? ', afficher le détail' : ''}`"
            @click="emit('select', day.key)">
            <span class="mb-2 text-xs font-semibold capitalize text-slate-600">{{ day.weekday }} {{ day.number }}</span>
            <span v-for="fee in day.fees.slice(0, 3)" :key="fee.id" class="mb-1 block w-full min-w-0 rounded-lg border px-2 py-1 text-xs leading-4"
                :class="feeCardClass(fee)">
                <span class="block truncate font-semibold">{{ fee.label }}</span>
                <span class="block truncate">{{ feeStatusLabel(fee) }}<span v-if="fee.overdue"> · En retard</span></span>
            </span>
            <span v-if="day.fees.length > 3" class="text-xs font-medium text-blue-700">
                Et {{ day.fees.length - 3 }} autre{{ day.fees.length - 3 > 1 ? 's' : '' }}
            </span>
        </button>
    </article>
</template>
