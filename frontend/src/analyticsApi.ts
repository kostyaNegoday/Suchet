import { change, request } from './api'
import type { Resource, Unit } from './resourceApi'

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

export type WorkPriority = {
  site: EnergyBranch['site']; resource: Resource; unit: Unit
  deviationRubles: number | null; expectedRubles: number | null; expectedReduction: number
  demo: boolean; workId: number | null; completed: boolean
}

const query = (filters: EnergyFilters) => new URLSearchParams(Object.entries(filters).filter(([, value]) => value))

export const activityHeader = 'branch_code;month;visitors;shipments;cargo_kg;heated_area;gas_kwh_per_m3;gas_source'

export const analyticsApi = {
  report: (filters: EnergyFilters, signal: AbortSignal) => request<EnergyReport>('/analytics?' + query(filters), { signal }),
  priorities: (filters: EnergyFilters, signal: AbortSignal) =>
    request<WorkPriority[]>('/analytics/priorities?' + query(filters), { signal }),
  exportHref: (filters: EnergyFilters, format: 'csv' | 'xlsx') => '/api/v1/analytics/export?' +
    new URLSearchParams([...query(filters), ['format', format]]),
  importActivity: (csv: string) => change<{ imported: number }>('/analytics/activity', 'POST', { csv }),
}
