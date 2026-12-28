<template>
    <span class="font-semibold" :class="result >= 0 ? 'text-emerald-700' : 'text-red-600'">
        {{ formatCurrency(result / 100) }}
    </span>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { formatCurrency } from "@/utils/formatters";

const props = defineProps<{ amount: { cost: number; revenue: number } }>();
const result = computed(() => props.amount.revenue - props.amount.cost);
</script>
