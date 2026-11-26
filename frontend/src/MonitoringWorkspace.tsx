import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { api } from './api'
import type { Profile } from './api'
import { locationQuery, monitoringApi, worksLink } from './monitoringApi'
import type { Signal, WorkSummary } from './monitoringApi'
import { number, rubles, sourceLabels } from './monitoringFormat'
import { PeriodEvidence } from './PeriodEvidence'
import { dateLabel, feedback, today } from './resourceFormat'
import { resources, units } from './resourceApi'
import './Monitoring.css'

function lastMonth() {
  const date = new Date()
  date.setDate(1)
  date.setMonth(date.getMonth() - 1)
  return date.toLocaleDateString('sv-SE').slice(0, 7)
}
const keyOf = (signal: Signal) => [signal.site.code, signal.resource, signal.unit].join(':')
const labelFor = (signal: Signal) => signal.resource ? resources[signal.resource] : 'Учёт ресурсов'
const MONTH_PATTERN = /^[0-9]{4}-(0[1-9]|1[0-2])$/

export function MonitoringWorkspace({ profile, demoEnabled, canOpenDemo }: {
  profile: Profile; demoEnabled: boolean; canOpenDemo: boolean
}) {
  const [month, setMonth] = useState(() => locationQuery().get('month') || lastMonth())
  const [monthDraft, setMonthDraft] = useState(month)
  const [region, setRegion] = useState('')
  const [selected, setSelected] = useState(() => locationQuery().get('signal') ?? '')
  const [tab, setTab] = useState<'EXCESS' | 'INSUFFICIENT'>('EXCESS')
  const [report, setReport] = useState<Awaited<ReturnType<typeof monitoringApi.report>> | null>(null)
  const [regions, setRegions] = useState<{ code: string; name: string }[]>([])
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const list = useRef<HTMLUListElement>(null)

  useEffect(() => {
    let active = true
    api.branchCatalog().then((catalog) => { if (active) setRegions(catalog.regions) }).catch(() => {})
    return () => { active = false }
  }, [])
  useEffect(() => {
    if (!month) return
    let active = true
    monitoringApi.report(month, region).then((result) => {
      if (active) { setReport(result); setError('') }
    }).catch((reason) => {
      if (active) { setReport(null); setError(feedback(reason, 'Не удалось загрузить сводку.')) }
    }).finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [month, region])

  const signal = !loading ? report?.signals.find((item) => keyOf(item) === selected) : undefined
  const excess = report?.signals.filter((item) => item.status === 'EXCESS') ?? []
  const missing = report?.signals.filter((item) => item.status === 'INSUFFICIENT') ?? []
  const activeTab = signal?.status ?? tab
  const visible = activeTab === 'EXCESS' ? excess : missing
  const canAssign = profile.role === 'ADMIN' || profile.permissions.includes('ASSIGN_WORK')

  function period(value: string) {
    setMonthDraft(value)
    if (!MONTH_PATTERN.test(value) || value === month) return
    setLoading(true)
    setSelected('')
    setMonth(value)
  }

  function openDemo() {
    if (month !== '2026-09' || region) setLoading(true)
    setMonth('2026-09')
    setMonthDraft('2026-09')
    setRegion('')
    setTab('EXCESS')
    setSelected('DEMO-SAM-01:WATER:M3')
  }

  function closeSignal() {
    setTab(activeTab)
    setSelected('')
    list.current?.querySelector<HTMLButtonElement>('button[aria-pressed="true"]')?.focus()
  }

  return <div className="monitoring">
    <header className="page-heading"><h1>Контроль перерасхода</h1><p>Сравнивайте расход отделений и проверяйте отклонения по исходным показаниям.</p></header>
    {demoEnabled && <aside className="monitor-notice">
      <span>Демо-режим. Адреса из справочника, учебные показания помечены отдельно.</span>
      {canOpenDemo && <button className="button quiet" type="button" onClick={openDemo}>Открыть учебный пример</button>}
    </aside>}
    <section className="panel" aria-label="Параметры сводки">
      <div className="monitor-filters">
        <label>Отчётный месяц<input type="month" value={monthDraft} placeholder="ГГГГ-ММ"
          onChange={(event) => period(event.target.value)} onBlur={() => setMonthDraft(month)} /></label>
        <label>Регион<select value={region} onChange={(event) => {
          setLoading(true); setSelected(''); setRegion(event.target.value)
        }}>
          <option value="">Все доступные регионы</option>
          {regions.map((item) => <option key={item.code} value={item.code}>{item.name}</option>)}
        </select></label>
        {report && !loading && <dl className="monitor-summary">
          <div><dt>Объекты</dt><dd>{number(report.sites)}</dd></div>
          <div><dt>Ресурсы без превышения</dt><dd>{number(report.normal)}</dd></div>
        </dl>}
      </div>
    </section>
    {loading && <p className="panel inset" role="status">Рассчитываем сводку…</p>}
    {error && <p className="panel message error inset" role="alert">{error}</p>}
    {!loading && report && <div className={signal ? 'signal-workbench has-signal' : 'signal-workbench'}>
      <section className="panel signal-list" aria-label="Сигналы по отделениям">
        <div className="signal-views" role="group" aria-label="Состояние данных">
          <button type="button" aria-pressed={activeTab === 'EXCESS'} onClick={() => { setTab('EXCESS'); setSelected('') }}>
            Перерасход <span>{excess.length}</span>
          </button>
          <button type="button" aria-pressed={activeTab === 'INSUFFICIENT'} onClick={() => { setTab('INSUFFICIENT'); setSelected('') }}>
            Недостаточно данных <span>{missing.length}</span>
          </button>
        </div>
        {visible.length === 0 && <p className="muted inset">За выбранный период таких записей нет.</p>}
        <ul className="branch-list" ref={list}>{visible.map((item) => <li key={keyOf(item)}>
          <button type="button" className="branch-row signal-row" aria-pressed={selected === keyOf(item)}
            onClick={() => setSelected(keyOf(item))}>
            <span className="branch-code">{item.site.code}</span>
            <span><strong>{item.site.name}</strong><small>{labelFor(item)} · {item.site.regionName}</small></span>
            <span className={item.excessRubles !== null ? 'signal-amount' : 'muted'}>{activeTab === 'EXCESS' ? rubles(item.excessRubles) : item.reason}</span>
          </button>
        </li>)}</ul>
      </section>
      {signal && <SignalCard key={keyOf(signal) + month} signal={signal} month={month} canAssign={canAssign} onClose={closeSignal} />}
    </div>}
    <details className="period-evidence source-references">
      <summary>Источники справочника и опубликованных тарифов</summary>
      <p><a href="https://info.pochta.ru/support/database/ops">Почта России · эталонный справочник</a> и официальные карточки объектов, сверка 26.11.2026.</p>
      <p><a href="https://samcomsys.ru/tarify">Самарские коммунальные системы</a> · питьевая вода, октябрь–декабрь 2026 года: 48 ₽/м³ без НДС, 58,56 ₽/м³ с НДС. Применимость нужно сверять по договору объекта.</p>
      <p>Расход считается по показаниям конкретного прибора. При отсутствии данных за период сводка отмечает пропуск.</p>
    </details>
  </div>
}

function SignalCard({ signal, month, canAssign, onClose }: {
  signal: Signal; month: string; canAssign: boolean; onClose: () => void
}) {
  const unit = signal.unit ? units[signal.unit] : ''
  const consumption = signal.current?.consumption ?? null
  const consumptionMax = Math.max(consumption ?? 0, signal.baseline ?? 0)
  const showComparison = consumption !== null && signal.baseline !== null && consumptionMax > 0
  const card = useRef<HTMLElement>(null)
  useEffect(() => {
    card.current?.focus({ preventScroll: true })
    card.current?.scrollIntoView({ block: 'start' })
  }, [])
  return <section className="panel signal-card" ref={card} tabIndex={-1} aria-label="Карточка сигнала">
    <div className="panel-heading signal-heading">
      <div><h2>{signal.site.name} · {labelFor(signal)}</h2><p>{signal.site.address}</p></div>
      <button type="button" className="button quiet" onClick={onClose}>К списку сигналов</button>
    </div>
    <div className="inset signal-content">
      {signal.demo && <p className="demo-label">Учебные данные</p>}
      {signal.reason && <p className="muted">{signal.reason}</p>}
      {signal.current && <div className="signal-measurements">
        <dl className="signal-compare">
          {([['Текущий расход', consumption], ['База сравнения', signal.baseline]] as const).map(([label, value]) => <div key={label}>
            <dt>{label}</dt>
            <dd>
              <span>{value === null ? '—' : `${number(value)} ${unit}`}</span>
              {showComparison && <span className="signal-track" aria-hidden="true">
                <span style={{ width: `${(value ?? 0) / consumptionMax * 100}%` }} />
              </span>}
            </dd>
          </div>)}
        </dl>
        <dl className="signal-rate"><dt>Тариф оценки</dt><dd>{signal.rate ? number(signal.rate.rate) + ' ₽/' + unit : '—'}</dd></dl>
      </div>}
      {signal.rate && <p className="muted">{sourceLabels[signal.rate.sourceKind]} от {dateLabel(signal.rate.effectiveOn)}. Ставка на конец периода.</p>}
      {signal.status === 'EXCESS' && <>
        <p className="signal-formula">{signal.rate
          ? <>({number(signal.current?.consumption ?? null)} − {number(signal.baseline)}) × {number(signal.rate.rate)} = <strong>{rubles(signal.excessRubles)}</strong></>
          : <>Отклонение {number(signal.excess)} {unit}. Стоимость недоступна.</>}</p>
        <div><h3>Возможная причина</h3><p>{signal.possibleCause}</p></div>
        <div><h3>Что проверить</h3><p>{signal.proposedCheck}</p></div>
      </>}
      {signal.current && <PeriodEvidence title="Исходные показания" period={signal.current} code={signal.site.code} unit={unit} />}
      {signal.history.map((item) => <PeriodEvidence key={item.start} title="Период базы" period={item} code={signal.site.code} unit={unit} />)}
      {signal.status === 'EXCESS' && <AssignWork signal={signal} month={month} enabled={canAssign} />}
    </div>
  </section>
}

function AssignWork({ signal, month, enabled }: { signal: Signal; month: string; enabled: boolean }) {
  const code = signal.site.code
  const [existing, setExisting] = useState<WorkSummary | null>(null)
  const [assigning, setAssigning] = useState(false)
  const [executors, setExecutors] = useState<{ username: string; displayName: string }[] | null>(null)
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)
  const assignmentTitle = useRef<HTMLHeadingElement>(null)
  const assignButton = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!assigning) return
    assignmentTitle.current?.focus()
    let active = true
    monitoringApi.executors(code).then((result) => {
      if (active) setExecutors(result)
    }).catch((reason) => {
      if (active) setError(feedback(reason, 'Не удалось загрузить исполнителей.'))
    })
    return () => { active = false }
  }, [assigning, code])

  useEffect(() => {
    let active = true
    monitoringApi.works(code).then((works) => {
      if (active) setExisting(works.find((work) => work.resource === signal.resource
        && work.unit === signal.unit && work.periodStart.slice(0, 7) === month) ?? null)
    }).catch((reason) => { if (active) setError(feedback(reason, 'Не удалось проверить связанные задачи.')) })
    return () => { active = false }
  }, [code, month, signal.resource, signal.unit])

  function openForm() {
    setError('')
    setExecutors(null)
    setAssigning(true)
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!signal.resource || !signal.unit) return
    const form = new FormData(event.currentTarget)
    setError('')
    setPending(true)
    try {
      setExisting(await monitoringApi.assign(code, { month, resource: signal.resource, unit: signal.unit,
        assignedTo: String(form.get('executor')), dueOn: String(form.get('due')) }))
      setAssigning(false)
    } catch (reason) { setError(feedback(reason, 'Не удалось назначить работу.')) }
    finally { setPending(false) }
  }

  const earliest = signal.current?.end ?? today()
  return <div>
    {existing ? <a className="back-link" href={worksLink(code, existing.id)}>Открыть связанную задачу</a> :
      enabled && <button type="button" className="button primary" ref={assignButton}
        hidden={assigning} onClick={openForm}>Создать задачу</button>}
    {assigning && !existing && <form className="monitor-action" onSubmit={(event) => void submit(event)}>
      <h3 ref={assignmentTitle} tabIndex={-1}>Назначить проверку</h3>
      {!executors && !error && <p role="status">Загружаем исполнителей…</p>}
      {executors?.length === 0 && <p>Закрепите сотрудника эксплуатации за отделением в управлении доступом.</p>}
      {!!executors?.length && <fieldset className="field-grid" disabled={pending}>
        <label>Исполнитель<select name="executor" required defaultValue="">
          <option value="">Выберите сотрудника</option>
          {executors.map((user) => <option key={user.username} value={user.username}>{user.displayName}</option>)}
        </select></label>
        <label>Срок выполнения<input name="due" type="date" min={earliest} defaultValue={today() < earliest ? earliest : today()} required /></label>
      </fieldset>}
      <div className="form-actions monitor-assignment-actions">
        {!!executors?.length && <button className="button primary" disabled={pending}>Назначить задачу</button>}
        <button type="button" className="button quiet" disabled={pending} onClick={() => {
          setAssigning(false)
          setError('')
          requestAnimationFrame(() => assignButton.current?.focus())
        }}>Отмена</button>
      </div>
    </form>}
    {error && <p className="message error" role="alert">{error}</p>}
  </div>
}
