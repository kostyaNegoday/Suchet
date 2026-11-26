import { readingLink } from './monitoringApi'
import type { Mark, Period } from './monitoringApi'
import { dateLabel } from './resourceFormat'

import { number, periodLabel } from './monitoringFormat'

function Boundary({ code, date, mark }: { code: string; date: string; mark: Mark | null }) {
  return mark
    ? <a href={readingLink(code, mark)}>{dateLabel(date)} · {number(mark.readingValue)}</a>
    : <span>{dateLabel(date)} · нет показания</span>
}

export function PeriodEvidence({ title, period, code, unit }: { title: string; period: Period; code: string; unit: string }) {
  return <details className="period-evidence">
    <summary>{title} · {periodLabel(period)} · {period.consumption === null ? 'неполный период' : number(period.consumption) + ' ' + unit}</summary>
    {period.sources.length === 0 && <p>За период нет приборов с показаниями.</p>}
    {period.sources.map((interval) => <div className="period-readings" key={interval.meterId}>
      <strong>{interval.serialNumber}</strong>
      <div><small>Начало</small><Boundary code={code} date={interval.start} mark={interval.first} /></div>
      <div><small>Конец</small><Boundary code={code} date={interval.end} mark={interval.last} /></div>
    </div>)}
  </details>
}
