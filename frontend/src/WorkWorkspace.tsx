import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import type { Profile } from './api'
import { locationQuery, monitoringApi, worksLink } from './monitoringApi'
import type { WorkDetail, WorkSummary } from './monitoringApi'
import { number, rubles, sourceLabels } from './monitoringFormat'
import { PeriodEvidence } from './PeriodEvidence'
import { dateLabel, feedback, today } from './resourceFormat'
import { resources, units } from './resourceApi'

export function WorkWorkspace({ code, profile }: { code: string; profile: Profile }) {
  const id = locationQuery().get('work')
  return id ? <WorkCard key={id} id={id} code={code} profile={profile} /> : <WorkList code={code} />
}

function WorkList({ code }: { code: string }) {
  const [items, setItems] = useState<WorkSummary[] | null>(null)
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    monitoringApi.works(code).then((result) => { if (active) setItems(result) })
      .catch((reason) => { if (active) setError(feedback(reason, 'Журнал работ недоступен.')) })
    return () => { active = false }
  }, [code])

  return <section className="panel">
    <div className="panel-heading"><h2>Задачи по перерасходу</h2></div>
    {error && <p className="message error inset" role="alert">{error}</p>}
    {!error && !items && <p className="inset" role="status">Загружаем задачи…</p>}
    {items?.length === 0 && <p className="muted inset">Связанных задач пока нет.</p>}
    {!!items?.length && <ul className="branch-list">{items.map((work) => <li key={work.id}>
      <a className="branch-row registry-row" href={worksLink(code, work.id)}>
        <span className="branch-code">№ {work.id}</span>
        <span><strong>{resources[work.resource]} · {work.recommendation}</strong><small>{work.executorName}</small></span>
        <span className="registry-meta">{work.completedOn ? 'Выполнено ' + dateLabel(work.completedOn) : 'Срок ' + dateLabel(work.dueOn)}</span>
      </a>
    </li>)}</ul>}
  </section>
}

function WorkCard({ code, id, profile }: { code: string; id: string; profile: Profile }) {
  const [detail, setDetail] = useState<WorkDetail | null>(null)
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const refresh = () => setRevision((value) => value + 1)

  useEffect(() => {
    let active = true
    monitoringApi.work(code, id).then((result) => { if (active) { setDetail(result); setError('') } })
      .catch((reason) => { if (active) setError(feedback(reason, 'Задача недоступна.')) })
    return () => { active = false }
  }, [code, id, revision])

  if (error) return <p className="message error inset" role="alert">{error}</p>
  if (!detail) return <p role="status">Загружаем задачу…</p>
  const { work } = detail
  const unit = units[work.unit]
  const canClose = !work.completedOn && (profile.role === 'ADMIN'
    || (profile.permissions.includes('MANAGE_WORK') && profile.username === work.assignedTo))
  const signalQuery = new URLSearchParams({
    month: work.periodStart.slice(0, 7), signal: [code, work.resource, work.unit].join(':'),
  })
  const status = {
    OPEN: 'Назначена',
    WAITING: 'Ожидает повторного замера',
    OBSERVED: 'Есть сопоставимый повторный замер',
  }[detail.status]
  const observedVerb = detail.observedReduction !== null && detail.observedReduction < 0 ? 'Рост' : 'Снижение'

  return <div className="resource-stack">
    <a className="back-link" href={worksLink(code)}>Все задачи отделения</a>
    <section className="panel signal-card">
      <div className="panel-heading"><h2>Задача № {work.id} · {resources[work.resource]}</h2><p>{work.recommendation}</p></div>
      <div className="inset signal-content">
        <p className="work-status" role="status">{status}</p>
        {work.demo && <p className="demo-label">Учебные данные</p>}
        <dl className="monitor-metrics">
          <div><dt>Исполнитель</dt><dd>{work.executorName}</dd></div>
          <div><dt>Срок</dt><dd>{dateLabel(work.dueOn)}</dd></div>
          <div><dt>Тариф сравнения</dt><dd>{detail.rate === null ? '—' : number(detail.rate) + ' ₽/' + unit}</dd></div>
        </dl>
        {detail.rateSource && <p className="muted">{sourceLabels[detail.rateSource]}. Одна ставка для обоих периодов.</p>}
        <dl className="monitor-metrics work-outcomes">
          <div><dt>Ожидаемый эффект</dt><dd>{number(detail.expectedReduction)} {unit}</dd><span>{rubles(detail.expectedRubles)}</span></div>
          <div><dt>Наблюдаемое изменение</dt><dd>{detail.observedReduction === null ? '—'
            : observedVerb + ' на ' + number(Math.abs(detail.observedReduction)) + ' ' + unit}</dd>
            {detail.observedReduction !== null && <span>{rubles(detail.observedRubles === null ? null : Math.abs(detail.observedRubles))}</span>}
          </div>
        </dl>
        {detail.after && <p className="signal-formula">{number(detail.before.consumption)} → {number(detail.after.consumption)} {unit}</p>}
        {detail.status === 'WAITING' && <p className="muted">Нужны начальное и конечное показания за период той же длины после работ.</p>}
        <PeriodEvidence title="Исходные показания до работ" code={code} period={detail.before} unit={unit} />
        {detail.after && <PeriodEvidence title="Повторный замер" code={code} period={detail.after} unit={unit} />}
        {work.completedOn && <div>
          <h3>Отчёт о выполнении</h3>
          <p>{dateLabel(work.completedOn)} · {work.completedBy}</p>
          <p>{work.completionComment}</p>
          {work.hasPhoto && <a className="back-link" href={monitoringApi.photo(code, work.id)} target="_blank" rel="noreferrer">Открыть фото работ</a>}
        </div>}
        <div className="form-actions">
          <a className="back-link" href={'#/monitoring?' + signalQuery}>Связанный сигнал</a>
          {detail.status === 'WAITING' && <button type="button" className="button quiet" onClick={refresh}>Проверить новый замер</button>}
        </div>
      </div>
    </section>
    {canClose && <WorkCompletion code={code} detail={detail} onSaved={refresh} />}
  </div>
}

function WorkCompletion({ code, detail, onSaved }: { code: string; detail: WorkDetail; onSaved: () => void }) {
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const file = form.get('photo')
    if (!(file instanceof File) || !file.size) {
      setError('Прикрепите фото выполненной работы.')
      return
    }
    setPending(true)
    setError('')
    try {
      await monitoringApi.complete(code, detail.work.id, String(form.get('completed')), String(form.get('comment')), file)
      onSaved()
    } catch (reason) { setError(feedback(reason, 'Задачу не удалось закрыть.')) }
    finally { setPending(false) }
  }
  return <form className="panel inset registry-form" onSubmit={(event) => void submit(event)}>
    <h2 className="form-title">Отметить выполнение</h2>
    <fieldset className="field-grid" disabled={pending}>
      <label>Дата выполнения<input name="completed" type="date" min={detail.before.end} max={today()} defaultValue={today()} required /></label>
      <label className="wide-field">Комментарий о выполнении<textarea name="comment" maxLength={1000} rows={3} required /></label>
      <label className="wide-field">Фото выполненной работы<input name="photo" type="file" accept="image/jpeg,image/png" required /></label>
      <div className="form-actions"><button className="button primary">{pending ? 'Сохраняем…' : 'Закрыть задачу'}</button></div>
    </fieldset>
    {error && <p className="message error" role="alert">{error}</p>}
  </form>
}
