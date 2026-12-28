import type { PlanningDay, PlanningDriver, PlanningDriverSummary, PlanningTransport, PlanningUnassignedVehicles } from "@/models/planning/planning";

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

export interface SummarySelection {
    driverId: number | null;
    dayKey: string | null;
}

export interface SummaryDetail {
    title: string;
    period: string;
    amounts: SummaryAmounts;
    driverCost: number;
    salaryWithoutTransport: number;
    vehicleCost: number;
    unusedVehicleCost: number;
    structureCost: number;
    transports: PlanningTransport[];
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

export function buildSummaryDetail(
    selection: SummarySelection,
    drivers: PlanningDriver[],
    days: PlanningDay[],
    driverSummaries: PlanningDriverSummary[],
    unassignedVehicles: PlanningUnassignedVehicles,
): SummaryDetail | null {
    const summary = buildPlanningSummary(drivers, days, driverSummaries, unassignedVehicles);
    if (!summary || days.length === 0) return null;
    const selectedDrivers = selection.driverId === null ? drivers : drivers.filter(driver => driver.id === selection.driverId);
    const selectedDays = selection.dayKey === null ? days : days.filter(day => day.key === selection.dayKey);
    if (selectedDrivers.length === 0 || selectedDays.length === 0) return null;
    const selectedRows = selection.driverId === null ? summary.rows : summary.rows.filter(row => row.id === selection.driverId);
    const selectedIndexes = selectedDays.map(day => days.findIndex(item => item.key === day.key));
    const amounts = selectedRows.reduce((total, row) =>
        selectedIndexes.reduce((dailyTotal, index) => add(dailyTotal, row.days[index] ?? zero()), total), zero());

    const summaries = new Map(driverSummaries.map(driver => [driver.id, driver]));
    let salaryWithoutTransport = 0;
    let unusedVehicleCost = 0;
    const transports: PlanningTransport[] = [];
    for (const driver of selectedDrivers) {
        for (const day of selectedDays) {
            if (driver.id === -1) {
                unusedVehicleCost += cents(unassignedVehicles.depreciationByDay[day.key] ?? 0);
            } else {
                salaryWithoutTransport += cents(summaries.get(driver.id)?.salaryByDay[day.key] ?? 0);
                transports.push(...(driver.days[day.key] ?? []));
            }
        }
    }
    transports.sort((first, second) =>
        new Date(first.departureStart ?? first.arrivalStart ?? 0).getTime()
        - new Date(second.departureStart ?? second.arrivalStart ?? 0).getTime()
        || first.routeId - second.routeId);
    const firstDay = selectedDays[0];
    const lastDay = selectedDays[selectedDays.length - 1];
    if (!firstDay || !lastDay) return null;
    const formatDay = (day: PlanningDay) => new Intl.DateTimeFormat("fr-FR", { dateStyle: "long" }).format(day.date);
    return {
        title: selection.driverId === null ? "Total général" : selectedDrivers[0]?.name ?? "",
        period: firstDay.key === lastDay.key ? formatDay(firstDay) : `Du ${formatDay(firstDay)} au ${formatDay(lastDay)}`,
        amounts,
        driverCost: salaryWithoutTransport + transports.reduce((total, transport) => total + cents(transport.driverCost), 0),
        salaryWithoutTransport,
        vehicleCost: unusedVehicleCost + transports.reduce((total, transport) => total + cents(transport.vehicleCost), 0),
        unusedVehicleCost,
        structureCost: transports.reduce((total, transport) => total + cents(transport.structureCost), 0),
        transports,
    };
}
