import { branchPath, change, request } from './api'

export const resources = {
  ELECTRICITY: 'Электроэнергия',
  HEAT: 'Тепло',
  WATER: 'Вода',
  GAS: 'Газ',
} as const
export const units = { KWH: 'кВт·ч', GCAL: 'Гкал', M3: 'м³' } as const
export type Resource = keyof typeof resources
export type Unit = keyof typeof units
export const allowedUnits: Record<Resource, Unit[]> = {
  ELECTRICITY: ['KWH'], HEAT: ['GCAL', 'KWH'], WATER: ['M3'], GAS: ['M3'],
}

export type Meter = {
  id: number
  resource: Resource
  unit: Unit
  serialNumber: string
  installedOn: string
  retiredOn: string | null
  replacesId: number | null
}

export type Tariff = { id: number; resource: Resource; unit: Unit; effectiveOn: string; rate: string }
export type Inventory = { meters: Meter[]; tariffs: Tariff[] }

export type Quote = {
  previousOn: string | null
  previousValue: string | null
  consumption: string | null
  cost: string | null
  status: 'NO_PREVIOUS' | 'EXACT' | 'ESTIMATED' | 'UNAVAILABLE'
}

export type Reading = {
  id: number
  readingOn: string
  value: string
  author: string
  hasPhoto: boolean
  calculation: Quote
  corrections: { previousValue: string; correctedValue: string; author: string; reason: string; correctedAt: string }[]
}

type ReadingInput = { readingOn: string; value: string }
type MeterInput = Pick<Meter, 'serialNumber' | 'installedOn'> & { openingValue: string | null }

const meterPath = (branch: string, meter: number) => branchPath(branch) + '/meters/' + meter
const readingsPath = (branch: string, meter: number) => meterPath(branch, meter) + '/readings'

export const resourceApi = {
  inventory: (branch: string) => request<Inventory>(branchPath(branch) + '/resources'),
  addMeter: (branch: string, data: MeterInput & { resource: Resource; unit: Unit }) =>
    change<Meter>(branchPath(branch) + '/meters', 'POST', data),
  replace: (branch: string, meter: number, data: MeterInput) =>
    change<Meter>(meterPath(branch, meter) + '/replacement', 'POST', data),
  addTariff: (branch: string, data: Omit<Tariff, 'id'>) =>
    change<Tariff>(branchPath(branch) + '/tariffs', 'POST', data),
  readings: (branch: string, meter: number) => request<Reading[]>(readingsPath(branch, meter)),
  preview: (branch: string, meter: number, date: string, value: string) =>
    request<Quote>(readingsPath(branch, meter) + '/preview?' + new URLSearchParams({ date, value })),
  addReading: (branch: string, meter: number, data: ReadingInput, file?: File) => {
    if (!file) return change<Reading>(readingsPath(branch, meter), 'POST', data)
    const form = new FormData()
    form.set('reading', new Blob([JSON.stringify(data)], { type: 'application/json' }))
    form.set('file', file)
    return change<Reading>(readingsPath(branch, meter), 'POST', form)
  },
  correctReading: (branch: string, meter: number, reading: number, data: { value: string; reason: string }) =>
    change<Reading>(readingsPath(branch, meter) + '/' + reading, 'PUT', data),
  photo: (branch: string, meter: number, reading: number) =>
    '/api/v1' + readingsPath(branch, meter) + '/' + reading + '/photo',
}
