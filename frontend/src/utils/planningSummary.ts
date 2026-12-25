import type { PlanningDay, PlanningDriver, PlanningDriverSummary, PlanningUnassignedVehicles } from "@/models/planning/planning";

export interface SummaryAmounts {
    cost: number;
    revenue: number;
}

interface SummaryRow {
    id: number;
    name: string;
    days: SummaryAmounts[];
    total: SummaryAmounts;
}

const cents = (amount: number): number => Math.round(amount * 100);
const add = (a: SummaryAmounts, b: SummaryAmounts): SummaryAmounts => ({
    cost: a.cost + b.cost,
    revenue: a.revenue + b.revenue,
});
const zero = (): SummaryAmounts => ({ cost: 0, revenue: 0 });

export function buildPlanningSummary(
    drivers: PlanningDriver[],
    days: PlanningDay[],
    driverSummaries: PlanningDriverSummary[],
    unassignedVehicles: PlanningUnassignedVehicles,
) {
    const summaries = new Map(driverSummaries.map(driver => [driver.id, driver]));
    const rows: SummaryRow[] = [];
    for (const driver of drivers) {
        const fixedCosts = driver.id === -1
            ? unassignedVehicles.depreciationByDay
            : summaries.get(driver.id)?.salaryByDay;
        const amounts: SummaryAmounts[] = [];
        for (const day of days) {
            const fixedCost = fixedCosts?.[day.key];
            if (typeof fixedCost !== "number" || !Number.isFinite(fixedCost)) return null;
            amounts.push((driver.days[day.key] ?? []).reduce((total, transport) => add(total, {
                cost: cents(transport.totalCost),
                revenue: cents(transport.revenue),
            }), { cost: cents(fixedCost), revenue: 0 }));
        }
        rows.push({ id: driver.id, name: driver.name, days: amounts, total: amounts.reduce(add, zero()) });
    }
    const dayTotals = days.map((_, index) =>
        rows.reduce((total, row) => add(total, row.days[index] ?? zero()), zero()));
    return { rows, dayTotals, grandTotal: dayTotals.reduce(add, zero()) };
}
