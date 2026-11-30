import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { dateLabel, feedback, numberLabel, today } from './resourceFormat'
import { branchPath } from './api'
import { locationQuery } from './monitoringApi'
import { resourceApi, resources, units } from './resourceApi'
import type { Meter, Quote, Reading } from './resourceApi'

export function ReadingWorkspace({ code, meters, canReport, canCorrect }: {
  code: string
  meters: Meter[]
  canReport: boolean
  canCorrect: boolean
}) {
  const [selected, setSelected] = useState(() => Number(locationQuery().get('meter')) || null)
  const meter = meters.find((item) => item.id === selected) ?? meters.find((item) => !item.retiredOn) ?? meters[0]

  if (!meter) return <section className="panel inset">
    <h2>Показания</h2><p className="muted">{canCorrect
      ? 'Сначала зарегистрируйте прибор в разделе «Приборы и тарифы».'
      : 'В отделении пока нет зарегистрированных счётчиков. Обратитесь в службу эксплуатации.'}</p>
  </section>
  return <div className="resource-stack">
    <section className="panel inset">
      {meters.length > 1 ? <label>Счётчик<select value={meter.id} onChange={(e) => setSelected(Number(e.target.value))}>
        {meters.map((item) => <option key={item.id} value={item.id}>
          {resources[item.resource]} · {item.serialNumber}{item.retiredOn ? ' (снят)' : ''}
        </option>)}
      </select></label> : <strong>{resources[meter.resource]}</strong>}
      <p className="muted meter-number">Номер счётчика: {meter.serialNumber}</p>
    </section>
    <MeterLedger key={meter.id} code={code} meter={meter} canReport={canReport} canCorrect={canCorrect} />
  </div>
}

function MeterLedger({ code, meter, canReport, canCorrect }: {
  code: string
  meter: Meter
  canReport: boolean
  canCorrect: boolean
}) {
  const [rows, setRows] = useState<Reading[] | null>(null)
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const [editing, setEditing] = useState<number | null>(null)
  const [saved, setSaved] = useState(false)
  const refresh = () => { setRevision((value) => value + 1); setEditing(null); setSaved(true) }

  useEffect(() => {
    let active = true
    resourceApi.readings(code, meter.id).then((result) => {
      if (active) { setRows(result); setError('') }
    }).catch((reason) => {
      if (active) setError(feedback(reason, 'Не удалось открыть журнал показаний.'))
    })
    return () => { active = false }
  }, [code, meter.id, revision])

  const query = locationQuery()
  const sourceReading = query.get('reading')
  const journalOnly = query.get('view') === 'journal'
  useEffect(() => {
    if (sourceReading && rows?.some((row) => String(row.id) === sourceReading)) {
      const target = document.getElementById('reading-' + sourceReading)
      target?.focus({ preventScroll: true })
      target?.scrollIntoView({ block: 'center' })
    }
  }, [rows, sourceReading])

  if (error) return <p className="message error" role="alert">{error}</p>
  if (!rows) return <p role="status">Загружаем журнал…</p>
  return <>
    {canReport && journalOnly && <a className="back-link" href={'#' + branchPath(code) + '/readings?' + new URLSearchParams({ meter: String(meter.id) })}>
      Внести новое показание
    </a>}
    {canReport && !journalOnly && <ReadingEditor key={revision} code={code} meter={meter} rows={rows} onSave={refresh} />}
    {saved && <p className="message success" role="status">Показание сохранено.</p>}
    <section className="panel">
      <div className="panel-heading"><h2>Журнал показаний</h2></div>
      {rows.length === 0 && <p className="muted inset">Показаний пока нет.</p>}
      <ul className="resource-list">
        {rows.map((row) => <li key={row.id} id={'reading-' + row.id} tabIndex={sourceReading === String(row.id) ? -1 : undefined}
          className={'reading-row' + (sourceReading === String(row.id) ? ' source-highlight' : '')}>
          <div className="reading-heading resource-row">
            <div><strong>{dateLabel(row.readingOn)} · {numberLabel(row.value)} {units[meter.unit]}</strong><small>Внёс: {row.author}</small></div>
            {canCorrect && editing !== row.id && <button className="button quiet" type="button"
              onClick={() => setEditing(row.id)}>Исправить</button>}
          </div>
          <Calculation result={row.calculation} unit={meter.unit} />
          {row.hasPhoto && <a className="back-link reading-photo" target="_blank" rel="noreferrer"
            href={resourceApi.photo(code, meter.id, row.id)}>Открыть фото показания</a>}
          {row.corrections.length > 0 && <details className="correction-log">
            <summary>История исправлений ({row.corrections.length})</summary>
            <ul>{row.corrections.map((item, index) => <li key={index}>
              <strong>{numberLabel(item.previousValue)} → {numberLabel(item.correctedValue)} {units[meter.unit]}</strong>
              <small>{dateLabel(item.correctedAt)} · {item.author}</small>
              <p>{item.reason}</p>
            </li>)}</ul>
          </details>}
          {editing === row.id && <CorrectionForm code={code} meter={meter} row={row} onSave={refresh}
            onCancel={() => setEditing(null)} />}
        </li>)}
      </ul>
    </section>
  </>
}

function Calculation({ result, unit }: { result: Quote; unit: Meter['unit'] }) {
  if (result.status === 'NO_PREVIOUS') return <p className="muted charge-info">Начальное показание для расчёта расхода.</p>
  return <div className="charge-info">
    <strong>Расход {numberLabel(result.consumption ?? '0')} {units[unit]}</strong>
    {result.status === 'UNAVAILABLE' ? <span className="charge-state">Стоимость недоступна</span> :
      <span className="charge-state">{numberLabel(result.cost ?? '0')} ₽{result.status === 'ESTIMATED' ? ' · оценочное начисление' : ''}</span>}
  </div>
}

function ReadingEditor({ code, meter, rows, onSave }: {
  code: string
  meter: Meter
  rows: Reading[]
  onSave: () => void
}) {
  const [date, setDate] = useState(meter.retiredOn ?? (today() < meter.installedOn ? meter.installedOn : today()))
  const [value, setValue] = useState('')
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const [quote, setQuote] = useState<{ key: string; result?: Quote; error?: string } | null>(null)
  const key = date + '/' + value
  const current = quote?.key === key ? quote : null
  const previous = rows.find((row) => row.readingOn < date)

  useEffect(() => {
    if (!date || !value) return
    let active = true
    const timer = window.setTimeout(() => {
      resourceApi.preview(code, meter.id, date, value).then((result) => {
        if (active) setQuote({ key, result })
      }).catch((reason) => {
        if (active) setQuote({ key, error: feedback(reason, 'Предварительный расчёт недоступен.') })
      })
    }, 220)
    return () => { active = false; window.clearTimeout(timer) }
  }, [code, date, key, meter.id, value])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const photo = new FormData(event.currentTarget).get('reading-photo')
    setError('')
    setPending(true)
    try {
      await resourceApi.addReading(code, meter.id, { readingOn: date, value }, photo instanceof File && photo.size ? photo : undefined)
      onSave()
    } catch (reason) {
      setError(feedback(reason, 'Показание не сохранено.'))
    } finally {
      setPending(false)
    }
  }

  return <form className="panel inset registry-form" onSubmit={(event) => void submit(event)}>
    <h2 className="form-title">Внести показание</h2>
    <p className="muted reading-hint">Введите число с дисплея счётчика. Расход рассчитает сервис.</p>
    <fieldset className="field-grid" disabled={pending}>
      <label>Дата показания<input type="date" min={meter.installedOn} max={meter.retiredOn ?? undefined}
        required value={date} onChange={(e) => setDate(e.target.value)} /></label>
      <label>Показание, {units[meter.unit]}<input type="number" min="0" step="0.000001" inputMode="decimal"
        required value={value} onChange={(e) => setValue(e.target.value)} /></label>
      <div className="wide-field reading-preview" aria-live="polite">
        <p>{previous
          ? <>Предыдущее показание: <strong>{numberLabel(previous.value)} {units[meter.unit]}</strong> от {dateLabel(previous.readingOn)}.</>
          : 'Для этой даты предыдущих показаний нет.'}</p>
        {date && value && !current && <p className="muted">Рассчитываем расход…</p>}
        {current?.result && <Calculation result={current.result} unit={meter.unit} />}
        {current?.error && <p className="message error">{current.error}</p>}
      </div>
      <label className="wide-field">Фото показания (по желанию)
        <input name="reading-photo" type="file" accept="image/jpeg,image/png" capture="environment" />
      </label>
      <div className="form-actions"><button className="button primary" disabled={!!current?.error}>{pending ? 'Сохраняем…' : 'Сохранить показание'}</button></div>
    </fieldset>
    {error && <p className="message error" role="alert">{error}</p>}
  </form>
}

function CorrectionForm({ code, meter, row, onSave, onCancel }: {
  code: string
  meter: Meter
  row: Reading
  onSave: () => void
  onCancel: () => void
}) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setError('')
    setPending(true)
    try {
      await resourceApi.correctReading(code, meter.id, row.id,
        { value: String(form.get('value')), reason: String(form.get('reason')) })
      onSave()
    } catch (reason) {
      setError(feedback(reason, 'Исправление не сохранено.'))
    } finally {
      setPending(false)
    }
  }

  return <form className="correction-form" onSubmit={(event) => void submit(event)}>
    <fieldset className="field-grid" disabled={pending}>
      <label>Исправленное показание, {units[meter.unit]}
        <input name="value" type="number" inputMode="decimal" min="0" step="0.000001" required defaultValue={row.value} />
      </label>
      <label>Причина исправления<input name="reason" required maxLength={500} /></label>
      <div className="form-actions"><button className="button primary">{pending ? 'Сохраняем…' : 'Сохранить исправление'}</button>
        <button className="button quiet" type="button" onClick={onCancel}>Отмена</button></div>
    </fieldset>
    {error && <p className="message error" role="alert">{error}</p>}
  </form>
}
