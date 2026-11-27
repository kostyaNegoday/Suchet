import { branchPath, change, request } from './api'
import type { Resource, Unit } from './resourceApi'

export type Mark = { id: number; meterId: number; readingOn: string; readingValue: number; demo: boolean }
export type Period = {
  start: string
  end: string
  consumption: number | null
  sources: { meterId: number; serialNumber: string; start: string; end: string; first: Mark | null; last: Mark | null }[]
}
type RateSource = 'MANUAL' | 'DEMO' | 'OFFICIAL'
export type Signal = {
  site: { code: string; name: string; address: string; regionCode: string; regionName: string }
  resource: Resource | null
  unit: Unit | null
  status: 'EXCESS' | 'INSUFFICIENT'
  reason: string | null
  current: Period | null
  history: Period[]
  baseline: number | null
  rate: { rate: number; effectiveOn: string; sourceKind: RateSource } | null
  excess: number | null
  excessRubles: number | null
  possibleCause: string | null
  proposedCheck: string | null
  demo: boolean
}
type Report = { month: string; sites: number; normal: number; signals: Signal[] }
export type WorkSummary = {
  id: number; resource: Resource; unit: Unit; periodStart: string
  recommendation: string; demo: boolean; createdBy: string; assignedTo: string; executorName: string; dueOn: string
  completedOn: string | null; completedBy: string | null; completionComment: string | null; hasPhoto: boolean
}
export type WorkDetail = {
  work: WorkSummary; before: Period; after: Period | null; baseline: number
  rate: number | null; rateSource: RateSource | null
  expectedReduction: number; expectedRubles: number | null; observedReduction: number | null
  observedRubles: number | null; status: 'OPEN' | 'WAITING' | 'OBSERVED'
}

const path = (code: string) => branchPath(code) + '/energy-works'

export const monitoringApi = {
  report: (month: string, region: string) =>
    request<Report>('/monitoring?' + new URLSearchParams({ month, ...(region ? { region } : {}) })),
  works: (code: string) => request<WorkSummary[]>(path(code)),
  work: (code: string, id: string, signal?: AbortSignal) =>
    request<WorkDetail>(path(code) + '/' + encodeURIComponent(id), { signal }),
  executors: (code: string) => request<{ username: string; displayName: string }[]>(path(code) + '/executors'),
  assign: (code: string, data: { month: string; resource: Resource; unit: Unit; assignedTo: string; dueOn: string }) =>
    change<WorkSummary>(path(code), 'POST', data),
  complete: (code: string, id: number, completedOn: string, comment: string, file: File) => {
    const form = new FormData()
    form.set('completion', new Blob([JSON.stringify({ completedOn, comment })], { type: 'application/json' }))
    form.set('file', file)
    return change<WorkSummary>(path(code) + '/' + id + '/complete', 'POST', form)
  },
  photo: (code: string, id: number) => '/api/v1' + path(code) + '/' + id + '/photo',
}

export const worksLink = (code: string, id?: number) =>
  '#/' + branchPath(code).slice(1) + '/work' + (id === undefined ? '' : '?work=' + id)
export const readingLink = (code: string, mark: Mark) =>
  '#/' + branchPath(code).slice(1) + '/readings?' + new URLSearchParams({ meter: String(mark.meterId), reading: String(mark.id) })
export const locationQuery = () => new URLSearchParams(window.location.hash.split('?')[1])
