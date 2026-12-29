import type { DriverType } from "@/models/driver/Driver";

export interface PlanningAbsence {
    id: number;
    driverId: number;
    driverName: string;
    typeName: string;
    paid: boolean;
    startDate: string;
    startPart: "MORNING" | "AFTERNOON";
    endDate: string;
    endPart: "MORNING" | "AFTERNOON";
    createdAt: string;
}

export interface PlanningTransport {
    id: number;
    routeId: number;
    routeNumber: number;
    routeCount: number;
    name: string;

    emptyTrip: boolean;

    driverId: number;
    driverName: string;

    tractorRegistration: string | null;
    semiTrailerRegistration: string | null;

    departureStart: string | null;
    arrivalStart: string | null;

    originName: string;
    destinationName: string;

    totalCost: number;
    driverCost: number;
    structureCost: number;
    vehicleCost: number;
    revenue: number;
    warnings: string[];
    scheduleAdjusted: boolean;
}

export interface PlanningRequest {
    startDate: string;
    endDate: string;
    viewId?: number;
    includeDailyCosts?: boolean;
}

export interface PlanningDriverSummary {
    id: number;
    name: string;
    tractorRegistration: string | null;
    semiTrailerRegistration: string | null;
    salaryForNonTransportDays: number;
    costType: "FIXED" | "HOURLY" | null;
    driverType: DriverType;
    salaryByDay: Record<string, number>;
}

export interface PlanningUnassignedVehicles {
    registrations: string[];
    depreciationCost: number;
    vehicles: PlanningUnassignedVehicle[];
    depreciationByDay: Record<string, number>;
}

export interface PlanningUnassignedVehicle {
    registration: string;
    depreciationCost: number;
}

export interface PlanningResponse {
    transports: PlanningTransport[];
    drivers: PlanningDriverSummary[];
    unassignedVehicles: PlanningUnassignedVehicles;
    absences: PlanningAbsence[];
}

export interface PlanningDriver {
    id: number;
    name: string;
    vehicleRegistrations: string[];
    totalCost: number;
    totalRevenue: number;
    driverCost: number;
    structureCost: number;
    vehicleCost: number;
    vehicleDepreciationCosts?: PlanningUnassignedVehicle[];
    days: Record<string, PlanningTransport[]>;
    absences?: PlanningAbsence[];
}

export interface PlanningDay {
    key: string;
    label: string;
    date: Date;
}