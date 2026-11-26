import type { Period } from './monitoringApi'
import { dateLabel } from './resourceFormat'

const numberFormat = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 6 })
const moneyFormat = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 2 })

export function number(value: number | null) {
  return value === null ? '—' : numberFormat.format(value)
}
export function rubles(value: number | null) {
  return value === null ? 'Стоимость недоступна' : moneyFormat.format(value) + ' ₽'
}
export function periodLabel({ start, end }: Period) {
  return dateLabel(start) + ' — ' + dateLabel(end)
}
export const sourceLabels = { MANUAL: 'Внесённый тариф', DEMO: 'Учебный тариф', OFFICIAL: 'Опубликованный тариф' } as const
