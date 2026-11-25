import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import type { Profile } from './api'
import type { BranchSection } from './BranchWorkspace'
import { allowedUnits, resourceApi, resources, units } from './resourceApi'
import type { Inventory, Meter, Resource, Unit } from './resourceApi'
import { ReadingWorkspace } from './ReadingWorkspace'
import { dateLabel, feedback, numberLabel, today } from './resourceFormat'
import './Resources.css'

export function BranchSections({ code, section, profile }: { code: string; section: BranchSection; profile: Profile }) {
  if (section === 'work') return <section className="panel">
    <div className="panel-heading"><h2>Работы</h2></div>
    <p className="muted inset">Журнал работ будет доступен после подключения календаря эксплуатации.</p>
  </section>
  return <ResourceSection code={code} section={section} profile={profile} />
}

function ResourceSection({ code, section, profile }: {
  code: string
  section: 'meters' | 'readings'
  profile: Profile
}) {
  const [inventory, setInventory] = useState<Inventory | null>(null)
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const canManage = profile.role === 'ADMIN' || profile.permissions.includes('MANAGE_METERS')
  const canReport = profile.role === 'ADMIN' || profile.permissions.includes('REPORT_READINGS')

  useEffect(() => {
    let active = true
    resourceApi.inventory(code).then((result) => {
      if (active) { setInventory(result); setError('') }
    }).catch((reason) => {
      if (active) setError(feedback(reason, 'Не удалось загрузить данные учёта.'))
    })
    return () => { active = false }
  }, [code, revision])

  if (error) return <p className="message error inset" role="alert">{error}</p>
  if (!inventory) return <p className="inset" role="status">Загружаем данные учёта…</p>
  if (section === 'readings') return <ReadingWorkspace code={code} meters={inventory.meters}
    canReport={canReport} canCorrect={canManage} />
  return <InventoryPanel code={code} inventory={inventory} canManage={canManage}
    onChange={() => setRevision((value) => value + 1)} />
}

type Operation = { kind: 'meter' | 'tariff' } | { kind: 'replacement'; meter: Meter }
const operationLabels = { meter: 'Новый прибор', tariff: 'Новый тариф', replacement: 'Замена прибора' }

function InventoryPanel({ code, inventory, canManage, onChange }: {
  code: string
  inventory: Inventory
  canManage: boolean
  onChange: () => void
}) {
  const [operation, setOperation] = useState<Operation | null>(null)
  const { meters, tariffs } = inventory

  return <div className="resource-stack">
    {operation && <InventoryEditor key={operation.kind === 'replacement' ? operation.meter.id : operation.kind}
      code={code} operation={operation} onCancel={() => setOperation(null)}
      onSave={() => { setOperation(null); onChange() }} />}
    <section className="panel">
      <div className="panel-heading registry-heading">
        <h2>Приборы учёта</h2>
        {canManage && <button className="button primary" type="button" onClick={() => setOperation({ kind: 'meter' })}>Добавить прибор</button>}
      </div>
      {meters.length === 0 && <p className="muted inset">Приборы не зарегистрированы.</p>}
      <ul className="resource-list">
        {meters.map((meter) => <li key={meter.id}>
          <div className="resource-row">
            <div>
              <strong>{resources[meter.resource]} · {meter.serialNumber}</strong>
              <small>{units[meter.unit]} · установлен {dateLabel(meter.installedOn)}</small>
              {meter.retiredOn && <small>Снят {dateLabel(meter.retiredOn)}</small>}
              {meter.replacesId && <small>Взамен прибора {meters.find((item) => item.id === meter.replacesId)?.serialNumber ?? meter.replacesId}</small>}
            </div>
            {canManage && !meter.retiredOn && <button type="button" className="button quiet"
              onClick={() => setOperation({ kind: 'replacement', meter })}>Заменить</button>}
          </div>
        </li>)}
      </ul>
    </section>
    <section className="panel">
      <div className="panel-heading registry-heading">
        <h2>Тарифы по датам</h2>
        {canManage && <button className="button quiet" type="button" onClick={() => setOperation({ kind: 'tariff' })}>Добавить тариф</button>}
      </div>
      {tariffs.length === 0 && <p className="muted inset">Тарифы не заданы.</p>}
      <ul className="resource-list">
        {tariffs.map((item) => <li className="resource-row" key={item.id}>
          <div><strong>{resources[item.resource]}</strong><small>Действует с {dateLabel(item.effectiveOn)}</small></div>
          <span>{numberLabel(item.rate)} ₽ / {units[item.unit]}</span>
        </li>)}
      </ul>
    </section>
  </div>
}

function InventoryEditor({ code, operation, onSave, onCancel }: {
  code: string
  operation: Operation
  onSave: () => void
  onCancel: () => void
}) {
  const [resource, setResource] = useState<Resource>('ELECTRICITY')
  const [unit, setUnit] = useState<Unit>('KWH')
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const value = (name: string) => String(form.get(name) ?? '')
    setError('')
    setPending(true)
    try {
      if (operation.kind === 'tariff') {
        await resourceApi.addTariff(code, { resource, unit, rate: value('rate'), effectiveOn: value('date') })
      } else {
        const data = { serialNumber: value('serial'), installedOn: value('date'), openingValue: value('opening') || null }
        if (operation.kind === 'replacement') await resourceApi.replace(code, operation.meter.id, data)
        else await resourceApi.addMeter(code, { ...data, resource, unit })
      }
      onSave()
    } catch (reason) {
      setError(feedback(reason, 'Запись не сохранена.'))
    } finally {
      setPending(false)
    }
  }

  return <form className="panel inset registry-form" onSubmit={(event) => void submit(event)}>
    <h2 className="form-title">{operationLabels[operation.kind]}</h2>
    {operation.kind === 'replacement' && <p className="muted form-title">
      {resources[operation.meter.resource]} · {operation.meter.serialNumber}. Новый прибор начнёт отдельный ряд показаний.
    </p>}
    <fieldset className="field-grid" disabled={pending}>
      {operation.kind !== 'replacement' && <>
        <label>Ресурс<select value={resource} onChange={(event) => {
          const next = event.target.value as Resource
          setResource(next)
          setUnit(allowedUnits[next][0])
        }}>
          {Object.entries(resources).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
        </select></label>
        <label>Единица измерения<select value={unit} onChange={(event) => setUnit(event.target.value as Unit)}>
          {allowedUnits[resource].map((key) => <option key={key} value={key}>{units[key]}</option>)}
        </select></label>
      </>}
      {operation.kind === 'tariff' ? <label>Тариф, ₽ за единицу<input name="rate" required type="number" min="0"
        step="0.000001" inputMode="decimal" /></label> :
        <label>Номер прибора<input name="serial" required maxLength={100} /></label>}
      <label>{operation.kind === 'tariff' ? 'Действует с' : operation.kind === 'replacement' ? 'Дата замены' : 'Дата установки'}
        <input type="date" name="date" required defaultValue={today()} />
      </label>
      {operation.kind !== 'tariff' && <label>Начальное показание (по желанию)
        <input name="opening" type="number" min="0" step="0.000001" inputMode="decimal" />
      </label>}
      <div className="form-actions">
        <button className="button primary">{pending ? 'Сохраняем…' : 'Сохранить'}</button>
        <button type="button" className="button quiet" onClick={onCancel}>Отмена</button>
      </div>
    </fieldset>
    {error && <p className="message error" role="alert">{error}</p>}
  </form>
}
