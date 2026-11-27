import { change, request } from './api'

export type EnergyFilters = { month: string; region: string; type: string; branch: string }
type Indicators = {
  energyKwh: number | null; electricityKwh: number | null; heatKwh: number | null; gasKwh: number | null; gasM3: number | null
  perArea: number | null; perVisitor: number | null; perShipment: number | null; perKg: number | null; demo: boolean
}
export type EnergyMonth = Indicators & { month: string; complete: number; total: number; gasExcluded: number }
export type EnergyBranch = Indicators & {
  site: { code: string; name: string; address: string; regionCode: string; regionName: string; typeCode: string }
  area: number | null; heatedArea: boolean; visitors: number | null; shipments: number | null; cargoKg: number | null
  gasExcluded: boolean; reason: string | null
}
export type EnergyReport = { month: string; trend: EnergyMonth[]; branches: EnergyBranch[] }

export const activityHeader = 'branch_code;month;visitors;shipments;cargo_kg;heated_area;gas_kwh_per_m3;gas_source'

export const analyticsApi = {
  report: (filters: EnergyFilters, signal: AbortSignal) => request<EnergyReport>('/analytics?' +
    new URLSearchParams(Object.entries(filters).filter(([, value]) => value)), { signal }),
  importActivity: (csv: string) => change<{ imported: number }>('/analytics/activity', 'POST', { csv }),
}
