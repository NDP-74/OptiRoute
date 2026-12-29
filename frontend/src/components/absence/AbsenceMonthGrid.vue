<script setup lang="ts">
import { computed, ref } from 'vue'
import { ChevronLeft, ChevronRight } from 'lucide-vue-next'
import type { AbsenceRequest } from '@/api/absenceApi'
import type { DriverSummary } from '@/models/driver/Driver'
import { buildAbsenceMonth } from '@/utils/absenceCalendar'
import { formatDate } from '@/utils/formatters'

const props = defineProps<{ requests: AbsenceRequest[]; drivers: DriverSummary[] }>()
const emit = defineEmits<{ select: [request: AbsenceRequest] }>()
const now = new Date()
const month = ref(new Date(now.getFullYear(), now.getMonth(), 1))
const grid = computed(() => buildAbsenceMonth(props.requests, props.drivers, month.value.getFullYear(), month.value.getMonth()))
const monthLabel = computed(() => new Intl.DateTimeFormat('fr-FR', { month: 'long', year: 'numeric' }).format(month.value))

function moveMonth(offset: number) {
    month.value = new Date(month.value.getFullYear(), month.value.getMonth() + offset, 1)
}

function currentMonth() {
    const today = new Date()
    month.value = new Date(today.getFullYear(), today.getMonth(), 1)
}

function cardLabel(request: AbsenceRequest) {
    return `${request.driverLastName} ${request.driverFirstName} · ${request.absenceTypeName} · ${request.status === 'PENDING' ? 'En attente' : 'Validée'
        } · Du ${formatDate(request.startDate)} ${request.startPart === 'MORNING' ? 'matin' : 'après-midi'} au ${formatDate(request.endDate)} ${request.endPart === 'MORNING' ? 'matin' : 'après-midi'}`
}
</script>

<template>
    <section class="space-y-4" aria-labelledby="absence-month-title">
        <div class="flex flex-wrap items-center justify-between gap-3">
            <div>
                <h2 id="absence-month-title" class="text-lg font-semibold text-slate-900">Planning des congés</h2>
                <p class="mt-1 text-sm text-slate-500">Une ligne par conducteur, hors week-ends. Cliquez sur un congé
                    pour consulter la demande.</p>
            </div>
            <div class="flex items-center gap-2">
                <button class="month-button" type="button" aria-label="Mois précédent" @click="moveMonth(-1)">
                    <ChevronLeft :size="18" />
                </button>
                <span class="min-w-36 text-center text-sm font-semibold capitalize text-slate-800" aria-live="polite">{{
                    monthLabel }}</span>
                <button class="month-button" type="button" aria-label="Mois suivant" @click="moveMonth(1)">
                    <ChevronRight :size="18" />
                </button>
                <button class="month-button text-sm" type="button" @click="currentMonth">Ce mois-ci</button>
            </div>
        </div>
        <div class="calendar-scroll">
            <table class="month-table" :style="{ minWidth: `${200 + grid.days.length * 40}px` }">
                <caption class="sr-only">Congés des conducteurs — {{ monthLabel }}</caption>
                <colgroup>
                    <col style="width: 200px" />
                    <col v-for="day in grid.days" :key="day.key" />
                </colgroup>
                <thead>
                    <tr>
                        <th scope="col" class="driver-cell">Conducteur</th>
                        <th v-for="day in grid.days" :key="day.key" scope="col" class="day-heading">
                            <span>{{ day.weekday }}</span><strong>{{ day.number }}</strong>
                        </th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-for="row in grid.rows" :key="row.id">
                        <th scope="row" class="driver-cell">{{ row.name }}</th>
                        <td :colspan="grid.days.length" class="timeline-cell">
                            <div class="timeline"
                                :style="{ gridTemplateColumns: `repeat(${grid.days.length * 2}, minmax(20px, 1fr))`, gridTemplateRows: `repeat(${row.lanes}, 38px)` }">
                                <div v-for="(day, index) in grid.days" :key="day.key" class="day-background"
                                    :style="{ gridColumn: `${index * 2 + 1} / span 2`, gridRow: `1 / span ${row.lanes}` }" />
                                <button v-for="card in row.cards" :key="card.request.id" type="button"
                                    class="leave-card"
                                    :class="card.request.status === 'PENDING' ? 'pending' : 'approved'"
                                    :style="{ gridColumn: `${card.start + 1} / span ${card.span}`, gridRow: card.lane + 1 }"
                                    :title="cardLabel(card.request)" :aria-label="cardLabel(card.request)"
                                    @click="emit('select', card.request)">
                                    {{ card.request.absenceTypeName }}
                                </button>
                            </div>
                        </td>
                    </tr>
                </tbody>
            </table>
            <p v-if="!grid.rows.length" class="p-5 text-sm text-slate-500">Aucun conducteur à afficher.</p>
        </div>
        <div class="flex flex-wrap items-center gap-4 text-xs font-medium text-slate-700">
            <span class="flex items-center gap-2"><span class="legend pending" />En attente</span>
            <span class="flex items-center gap-2"><span class="legend approved" />Validée</span>
        </div>
    </section>
</template>

<style scoped>
.month-button {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-height: 36px;
    padding: 6px 10px;
    border: 1px solid #cbd5e1;
    border-radius: 8px;
    background: white;
    color: #334155;
}

.month-button:hover {
    background: #f1f5f9;
}

.legend {
    width: 14px;
    height: 14px;
    border: 1px solid;
    border-radius: 3px;
}

.calendar-scroll {
    overflow-x: auto;
    border: 1px solid #e2e8f0;
    border-radius: 12px;
    background: white;
}

.month-table {
    width: 100%;
    table-layout: fixed;
    border-collapse: separate;
    border-spacing: 0;
    font-size: 12px;
}

.driver-cell {
    position: sticky;
    left: 0;
    z-index: 2;
    padding: 12px;
    background: white;
    border-right: 1px solid #cbd5e1;
    border-bottom: 1px solid #e2e8f0;
    text-align: left;
    color: #334155;
    overflow-wrap: anywhere;
}

thead .driver-cell {
    background: #f8fafc;
}

.day-heading {
    padding: 8px 0;
    border-right: 1px solid #e2e8f0;
    border-bottom: 1px solid #cbd5e1;
    background: #f8fafc;
    text-align: center;
}

.day-heading span {
    display: block;
    font-size: 9px;
    font-weight: 400;
    color: #64748b;
}

.day-heading strong {
    display: block;
    margin-top: 3px;
    color: #334155;
}

.timeline-cell {
    padding: 0;
    border-bottom: 1px solid #e2e8f0;
}

.timeline {
    display: grid;
    position: relative;
}

.day-background {
    border-right: 1px solid #e2e8f0;
}

.leave-card {
    z-index: 1;
    min-width: 0;
    margin: 5px 1px;
    padding: 3px 5px;
    border: 1px solid;
    border-radius: 5px;
    font-size: 11px;
    font-weight: 600;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    text-align: left;
    cursor: pointer;
}

.pending {
    background: #fde68a;
    color: #92400e;
    border-color: #f59e0b;
}

.approved {
    background: #bbf7d0;
    color: #166534;
    border-color: #22c55e;
}

.leave-card:hover {
    filter: brightness(.95);
}

button:focus-visible {
    outline: 2px solid #2563eb;
    outline-offset: 2px;
}
</style>
