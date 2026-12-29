<script setup lang="ts">
import { CalendarDays, Info, WalletCards } from "lucide-vue-next";
import AppDetailDrawer from "@/components/ui/AppDetailDrawer.vue";
import DetailSection from "@/components/ui/DetailSection.vue";
import DetailRow from "@/components/ui/DetailRow.vue";
import { formatDate, formatDateTime } from "@/utils/formatters";
import type { PlanningAbsence } from "@/models/planning/planning";

defineProps<{ absence: PlanningAbsence | null }>();
const emit = defineEmits<{ close: [] }>();
const part = (value: "MORNING" | "AFTERNOON") => value === "MORNING" ? "matin" : "après-midi";
</script>

<template>
    <AppDetailDrawer :open="absence !== null" title="Détail du congé" @close="emit('close')">
        <template #header>
            <div class="min-w-0">
                <p class="text-xs font-medium uppercase tracking-wide text-blue-600">
                    Détails du congé
                </p>
                <h2 class="mt-1 truncate text-xl font-bold text-slate-900">
                    {{ absence?.typeName }}
                </h2>
                <p class="mt-1 truncate text-sm text-slate-500">
                    {{ absence?.driverName }}
                </p>
            </div>
        </template>

        <div v-if="absence" class="space-y-6 p-6">
            <DetailSection title="Identification" :icon="Info">
                <DetailRow label="Conducteur" :value="absence.driverName" />
                <DetailRow label="Type de congé" :value="absence.typeName" />
                <DetailRow label="Statut" value="Congé validé" />
                <DetailRow label="Demandé le" :value="formatDateTime(absence.createdAt)" />
            </DetailSection>

            <DetailSection title="Période" :icon="CalendarDays">
                <DetailRow label="Du" :value="`${formatDate(absence.startDate)} ${part(absence.startPart)}`" />
                <DetailRow label="Au" :value="`${formatDate(absence.endDate)} ${part(absence.endPart)}`" />
            </DetailSection>

            <DetailSection title="Rémunération" :icon="WalletCards">
                <DetailRow label="Congé rémunéré" :value="absence.paid ? 'Oui' : 'Non'" />
                <p class="py-3.5 text-sm text-slate-500">
                    {{ absence.paid ? 'Ce congé ne réduit pas le salaire.'
                        : 'Le salaire est nul pour une journée complète de congé et réduit de moitié pour une demi-journée.' }}
                </p>
            </DetailSection>
        </div>
    </AppDetailDrawer>
</template>
