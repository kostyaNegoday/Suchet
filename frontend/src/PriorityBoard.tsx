import { useEffect, useState } from 'react'
import { analyticsApi } from './analyticsApi'
import type { EnergyFilters, WorkPriority } from './analyticsApi'
import { energyNumber } from './analyticsFormat'
import { monitoringApi, worksLink } from './monitoringApi'
import type { WorkDetail } from './monitoringApi'
import { rubles } from './monitoringFormat'
import { resources, units } from './resourceApi'
import { feedback } from './resourceFormat'

const keyOf = (row: WorkPriority) => [row.site.code, row.resource, row.unit].join(':')

export function PriorityBoard({ filters, open, onToggle }: {
  filters: EnergyFilters; open: boolean; onToggle: () => void
}) {
  return <section className="panel priorities" id="analytics-priorities" tabIndex={-1} aria-labelledby="priorities-title">
    <div className="panel-heading priority-heading">
      <div><h2 id="priorities-title">Приоритет работ</h2><p>Сигналы по всем ресурсам, начиная с наибольшего отклонения в рублях.</p></div>
      <button className="button quiet" type="button" aria-expanded={open} aria-controls="priority-body" onClick={onToggle}>
        {open ? 'Свернуть список' : 'Показать список'}
      </button>
    </div>
    <div id="priority-body" hidden={!open}>
      {open && <PriorityList key={JSON.stringify(filters)} filters={filters} />}
    </div>
  </section>
}

function PriorityList({ filters }: { filters: EnergyFilters }) {
  const [result, setResult] = useState<{ data?: WorkPriority[]; error?: string }>()
  const [attempt, setAttempt] = useState(0)
  const [selected, setSelected] = useState('')
  const [limit, setLimit] = useState(10)
  useEffect(() => {
    const controller = new AbortController()
    analyticsApi.priorities(filters, controller.signal).then(data => setResult({ data })).catch(reason => {
      if (!controller.signal.aborted) setResult({ error: feedback(reason, 'Не удалось загрузить приоритеты.') })
    })
    return () => controller.abort()
  }, [filters, attempt])

  if (!result) return <p className="inset" role="status">Загружаем приоритеты…</p>
  if (result.error) return <div className="inset analytics-error">
    <p role="alert">{result.error}</p>
    <button className="button quiet" type="button" onClick={() => { setResult(undefined); setAttempt(value => value + 1) }}>Повторить</button>
  </div>
  const rows = result.data ?? []
  if (!rows.length) return <p className="inset muted">За выбранный месяц сигналов по этим объектам нет.</p>
  return <div className="inset priority-content">
    <ul className="priority-list" aria-label="Сигналы по сумме перерасхода">
      {rows.slice(0, limit).map(row => {
        const key = keyOf(row)
        const expanded = selected === key
        return <li key={key}>
          <button type="button" className="priority-row" aria-expanded={expanded}
            onClick={() => setSelected(expanded ? '' : key)}>
            <span><strong>{row.site.name}</strong><small>{row.site.code} · {resources[row.resource]}</small></span>
            <span><strong>{row.deviationRubles === null ? 'Без тарифа' : rubles(row.deviationRubles)}</strong><small>{row.completed ? 'Работа выполнена' :
              row.workId ? 'В работе' : 'Ожидает проверки'}</small></span>
          </button>
          {expanded && <PriorityDetail row={row} month={filters.month} />}
        </li>
      })}
    </ul>
    {rows.length > limit && <div><button className="button quiet" type="button" onClick={() => setLimit(value => value + 10)}>
      Показать ещё сигналы
    </button></div>}
  </div>
}

function PriorityDetail({ row, month }: { row: WorkPriority; month: string }) {
  const [work, setWork] = useState<WorkDetail>()
  const [error, setError] = useState('')
  const code = row.site.code
  const unitsLabel = units[row.unit]
  const signalHref = '#/monitoring?' + new URLSearchParams({ month, signal: keyOf(row) })
  useEffect(() => {
    if (!row.completed || !row.workId) return
    const controller = new AbortController()
    monitoringApi.work(code, String(row.workId), controller.signal).then(setWork).catch(reason => {
      if (!controller.signal.aborted) setError(feedback(reason, 'Не удалось загрузить повторный замер.'))
    })
    return () => controller.abort()
  }, [code, row.completed, row.workId])

  const reduction = work?.observedReduction
  const observed = reduction !== null && reduction !== undefined
  return <div className="priority-detail">
    {row.demo && <p className="demo-label">Учебные данные</p>}
    <dl className="priority-results">
      <div><dt>Ожидаемый эффект</dt><dd>{rubles(row.expectedRubles)}</dd>
        <dd>{energyNumber(row.expectedReduction)} {unitsLabel}</dd></div>
      <div><dt>После повторного замера</dt>
        {observed ? <><dd>{reduction < 0 ? 'Рост' : 'Снижение'} на {energyNumber(Math.abs(reduction))} {unitsLabel}</dd>
          <dd>{rubles(work?.observedRubles == null ? null : Math.abs(work.observedRubles))}</dd></> :
          <dd className="muted">{error || (work ? 'Ожидает повторного замера.' :
            row.completed ? 'Проверяем повторный замер…' : row.workId ? 'Работа ещё выполняется.' : 'Появится после выполнения работы.')}</dd>}
      </div>
    </dl>
    <div className="priority-links">
      <a className="back-link" href={signalHref}>Открыть сигнал и показания</a>
      {row.workId && <a className="back-link" href={worksLink(code, row.workId)}>Открыть задачу</a>}
    </div>
  </div>
}
