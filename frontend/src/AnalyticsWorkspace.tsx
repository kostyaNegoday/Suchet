import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import type { Branch } from './api'
import { activityHeader, analyticsApi } from './analyticsApi'
import type { EnergyFilters, EnergyMonth, EnergyReport } from './analyticsApi'
import { energyNumber, monthName, shortMonth } from './analyticsFormat'
import { locationQuery } from './monitoringApi'
import { feedback } from './resourceFormat'
import { EfficiencyMatrix } from './EfficiencyMatrix'
import { PriorityBoard } from './PriorityBoard'
import './Analytics.css'

const monthPattern = /^[0-9]{4}-(0[1-9]|1[0-2])$/

function startMonth() {
  const requested = locationQuery().get('month')
  if (requested && monthPattern.test(requested)) return requested
  const date = new Date()
  date.setDate(1)
  date.setMonth(date.getMonth() - 1)
  return date.toLocaleDateString('sv-SE').slice(0, 7)
}

export function AnalyticsWorkspace({ branches }: { branches: Branch[] }) {
  const [filters, setFilters] = useState<EnergyFilters>(() => {
    const query = locationQuery()
    return { month: startMonth(), region: query.get('region') ?? '', type: query.get('type') ?? '', branch: query.get('branch') ?? '' }
  })
  const [monthDraft, setMonthDraft] = useState(filters.month)
  const [loaded, setLoaded] = useState<{ key: EnergyFilters; revision: number; data?: EnergyReport; error?: string }>()
  const [revision, setRevision] = useState(0)
  const [prioritiesOpen, setPrioritiesOpen] = useState(() => locationQuery().get('view') === 'priorities')

  useEffect(() => {
    const values = Object.entries(filters).filter(([, value]) => value)
    if (prioritiesOpen) values.push(['view', 'priorities'])
    window.history.replaceState(null, '', '#/analytics?' + new URLSearchParams(values))
  }, [filters, prioritiesOpen])

  useEffect(() => {
    const controller = new AbortController()
    analyticsApi.report(filters, controller.signal).then(data => {
      setLoaded({ key: filters, revision, data })
    }).catch(reason => {
      if (!controller.signal.aborted) setLoaded({ key: filters, revision, error: feedback(reason, 'Аналитика недоступна.') })
    })
    return () => controller.abort()
  }, [filters, revision])

  const active = loaded?.key === filters && loaded.revision === revision ? loaded : undefined
  const report = active?.data
  const focusPriorities = useRef(prioritiesOpen)
  useEffect(() => {
    if (!report || !focusPriorities.current) return
    const panel = document.getElementById('analytics-priorities')
    panel?.focus({ preventScroll: true })
    panel?.scrollIntoView({ block: 'start' })
    focusPriorities.current = false
  }, [report])
  const current = report?.trend.at(-1)
  const regions = Array.from(new Map(branches.map(branch => [branch.regionCode, branch.regionName])))
  const types = Array.from(new Map(branches.map(branch => [branch.typeCode, branch.typeName])))
  const matchingBranches = branches.filter(branch => (!filters.region || branch.regionCode === filters.region)
    && (!filters.type || branch.typeCode === filters.type))

  function month(value: string) {
    setMonthDraft(value)
    if (monthPattern.test(value) && filters.month !== value) setFilters({ ...filters, month: value })
  }

  function jump(target: string) {
    if (target === 'analytics-priorities') setPrioritiesOpen(true)
    const section = document.getElementById(target)
    section?.focus({ preventScroll: true })
    section?.scrollIntoView({ block: 'start' })
  }

  return <div className="analytics">
    <header className="page-heading"><h1>Энергоэффективность сети</h1>
      <p>Потребление энергии и загрузка отделений за выбранный период.</p>
    </header>
    <section className="panel inset analytics-filters" aria-label="Параметры аналитики">
      <label>Месяц отчёта<input type="month" value={monthDraft} placeholder="ГГГГ-ММ"
        onChange={event => month(event.target.value)} onBlur={() => setMonthDraft(filters.month)} /></label>
      <label>Регион<select value={filters.region} onChange={event => setFilters({ ...filters, region: event.target.value, branch: '' })}>
        <option value="">Все доступные</option>{regions.map(([code, name]) => <option key={code} value={code}>{name}</option>)}
      </select></label>
      <label>Тип объекта<select value={filters.type} onChange={event => setFilters({ ...filters, type: event.target.value, branch: '' })}>
        <option value="">Все типы</option>{types.map(([code, name]) => <option key={code} value={code}>{name}</option>)}
      </select></label>
      <label>Отделение<select value={filters.branch} onChange={event => setFilters({ ...filters, branch: event.target.value })}>
        <option value="">Все отделения</option>{matchingBranches.map(branch =>
          <option key={branch.code} value={branch.code}>{branch.code} · {branch.name}</option>)}
      </select></label>
    </section>
    {!active && <p className="panel inset" role="status">Загружаем аналитику…</p>}
    {active?.error && <div className="panel inset analytics-error"><p role="alert">{active.error}</p>
      <button className="button quiet" type="button" onClick={() => setRevision(value => value + 1)}>Повторить</button></div>}
    {current && report && <>
      <div className="analytics-export" aria-label="Выгрузка отчёта" role="group">
        <span>Скачать отчёт</span>
        <a className="button quiet" download href={analyticsApi.exportHref(filters, 'xlsx')}>Excel (.xlsx)</a>
        <a className="button quiet" download href={analyticsApi.exportHref(filters, 'csv')}>CSV</a>
        <a className="back-link" href="/integration-openapi.yaml" download>Описание API</a>
      </div>
      <nav className="analytics-shortcuts" aria-label="Разделы аналитики">
        <button className="button quiet" type="button" onClick={() => jump('analytics-trend')}>Динамика</button>
        <button className="button quiet" type="button" onClick={() => jump('analytics-matrix')}>Матрица</button>
        <button className="button quiet" type="button" onClick={() => jump('analytics-priorities')}>Приоритет работ</button>
      </nav>
      <MonthlyEnergy current={current} trend={report.trend} type={filters.type} />
      <EfficiencyMatrix branches={report.branches} typeNames={new Map(types)} single={!!filters.branch}
        onResetBranch={() => setFilters({ ...filters, branch: '' })} />
      <PriorityBoard filters={filters} open={prioritiesOpen} onToggle={() => setPrioritiesOpen(value => !value)} />
    </>}
    <ActivityUpload onSaved={() => setRevision(value => value + 1)} />
  </div>
}

function MonthlyEnergy({ current, trend, type }: { current: EnergyMonth; trend: EnergyMonth[]; type: string }) {
  const max = Math.max(1, ...trend.map(row => row.energyKwh ?? 0))
  const hasTrend = trend.some(row => row.energyKwh !== null)
  return <section className="panel analytics-month" id="analytics-trend" tabIndex={-1} aria-labelledby="trend-title">
    <div className="panel-heading analytics-period">
      <div><h2 id="trend-title">Потребление по месяцам</h2>
        <p>{monthName(current.month)} · данные по {current.complete} из {current.total} объектов</p></div>
      {current.demo && <span className="demo-label">Учебные данные</span>}
    </div>
    <div className="inset analytics-trend">
      <div className="analytics-total"><span>Учтённая энергия</span>
        <strong>{energyNumber(current.energyKwh)} <small>кВт·ч</small></strong></div>
      {hasTrend ? <ol className="energy-bars" aria-label="График за 12 месяцев">
        {trend.map(row => <li key={row.month} className={row.month === current.month ? 'report-month' : undefined}>
          <div className="energy-bar-track" aria-hidden="true">
            {row.energyKwh !== null && row.energyKwh > 0 && <span style={{ height: Math.max(2, row.energyKwh / max * 100) + '%' }} />}
          </div>
          <span aria-hidden="true">{shortMonth.format(new Date(row.month + '-01T00:00:00Z')).replace('.', '')}</span>
          <span className="analytics-screenreader">{monthName(row.month)}, {row.energyKwh === null ? 'нет данных' :
            energyNumber(row.energyKwh) + ' кВт·ч, ' + row.complete + ' из ' + row.total + ' объектов'}</span>
        </li>)}
      </ol> : <p className="muted">За эти 12 месяцев нет полных замеров. Выберите другой период или отделение.</p>}
      <details className="energy-table">
        <summary>Данные графика</summary>
        <table><thead><tr><th scope="col">Месяц</th><th scope="col">кВт·ч</th><th scope="col">Объекты</th></tr></thead>
          <tbody>{trend.map(row => <tr key={row.month}><th scope="row">{monthName(row.month)}</th>
            <td>{energyNumber(row.energyKwh)}</td><td>{row.complete} / {row.total}</td></tr>)}</tbody>
        </table>
      </details>
      <dl className="energy-indicators">
        <div><dt>На м²</dt><dd>{energyNumber(current.perArea)} кВт·ч</dd></div>
        {type !== 'SORTING' && <div><dt>На посетителя</dt><dd>{energyNumber(current.perVisitor)} кВт·ч</dd></div>}
        <div><dt>На отправление</dt><dd>{energyNumber(current.perShipment)} кВт·ч</dd></div>
        {type !== 'OFFICE' && <div><dt>На кг груза</dt><dd>{energyNumber(current.perKg)} кВт·ч</dd></div>}
      </dl>
      <dl className="energy-structure">
        <div><dt>Электричество</dt><dd>{energyNumber(current.electricityKwh)} кВт·ч</dd></div>
        <div><dt>Тепло</dt><dd>{energyNumber(current.heatKwh)} кВт·ч</dd></div>
        <div><dt>Газ</dt><dd>{energyNumber(current.gasM3)} м³{current.gasKwh !== null && ' · ' + energyNumber(current.gasKwh) + ' кВт·ч'}</dd></div>
      </dl>
      {current.gasExcluded > 0 && <p className="muted">Газ показан отдельно для {current.gasExcluded} объектов без коэффициента пересчёта или с учтённым теплом.</p>}
      <p className="muted">Прочерк означает, что для расчёта не хватает данных. Удельная энергия рассчитана по объектам с известной площадью или объёмом работы.</p>
    </div>
  </section>
}

function ActivityUpload({ onSaved }: { onSaved: () => void }) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const [saved, setSaved] = useState(0)

  async function upload(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const file = new FormData(form).get('activity')
    if (!(file instanceof File) || !file.size) return
    setError('')
    setSaved(0)
    if (file.size > 180_000) { setError('Файл должен быть размером до 180 КБ.'); return }
    setPending(true)
    try {
      setSaved((await analyticsApi.importActivity(await file.text())).imported)
      form.reset()
      onSaved()
    } catch (reason) {
      setError(feedback(reason, 'Файл не удалось загрузить.'))
    } finally { setPending(false) }
  }

  return <details className="panel inset activity-import">
    <summary>Загрузить данные о посещениях и отправлениях</summary>
    <p>Одна строка на отделение и месяц. Уже загруженные строки за этот месяц будут обновлены.</p>
    <a className="back-link" download="branch-activity.csv" href={'data:text/csv;charset=utf-8,' + encodeURIComponent('\uFEFF' + activityHeader + '\n')}>Скачать шаблон CSV</a>
    <form onSubmit={event => void upload(event)}>
      <fieldset disabled={pending}>
        <label>Файл CSV<input type="file" name="activity" accept=".csv,text/csv" required /></label>
        <div><button className="button primary">{pending ? 'Загружаем…' : 'Загрузить'}</button></div>
      </fieldset>
    </form>
    {error && <p className="message error" role="alert">{error}</p>}
    {saved > 0 && <p className="message success" role="status">Загружено строк: {saved}.</p>}
  </details>
}
