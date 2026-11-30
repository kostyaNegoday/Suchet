import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { api, branchPath } from './api'
import type { Branch, BranchCatalog, BranchFilters, BranchInput, Profile } from './api'
import { BranchSections } from './BranchSections'
import './BranchWorkspace.css'

const EMPTY_FILTERS: BranchFilters = { query: '', region: '', type: '' }
const SECTIONS = { meters: 'Приборы и тарифы', readings: 'Показания', work: 'Работы' } as const
export type BranchSection = keyof typeof SECTIONS

function route() {
  const [route, query] = window.location.hash.slice(2).split('?')
  const [page, code, section] = route.split('/')
  return page === 'branches'
    ? { code, section: Object.hasOwn(SECTIONS, section) ? section as BranchSection : undefined, query }
    : { code: undefined, section: undefined, query: undefined }
}

function branchLink(code: string, section?: BranchSection) {
  return '#/' + branchPath(code).slice(1) + (section ? '/' + section : '')
}

export function BranchWorkspace({ profile }: { profile: Profile }) {
  const [current, setCurrent] = useState(route)
  const [catalog, setCatalog] = useState<BranchCatalog | null>(null)
  const [error, setError] = useState('')

  useEffect(() => {
    const update = () => setCurrent(route())
    window.addEventListener('hashchange', update)
    return () => window.removeEventListener('hashchange', update)
  }, [])

  useEffect(() => {
    let active = true
    api.branchCatalog().then((result) => { if (active) setCatalog(result) })
      .catch(() => { if (active) setError('Не удалось загрузить справочники отделений.') })
    return () => { active = false }
  }, [])

  if (error) return <p className="message error" role="alert">{error}</p>
  if (!catalog) return <p role="status">Загружаем отделения…</p>
  if (current.code) {
    return <BranchCard key={current.code} code={current.code} section={current.section} query={current.query} catalog={catalog} profile={profile} />
  }
  const canCreate = profile.role === 'ADMIN'
  if (canCreate && new URLSearchParams(current.query).get('new') === '1') {
    return <>
      <header className="page-heading"><h1>Новое отделение</h1></header>
      <BranchEditor catalog={catalog} administrator
        onCancel={() => { window.location.hash = '#/branches' }}
        onSave={(saved) => { window.location.hash = branchLink(saved.code) }} />
    </>
  }
  return <BranchRegister catalog={catalog} canCreate={canCreate} onCreate={() => { window.location.hash = '#/branches?new=1' }} />
}

function BranchRegister({ catalog, canCreate, onCreate }: {
  catalog: BranchCatalog
  canCreate: boolean
  onCreate: () => void
}) {
  const [filters, setFilters] = useState(EMPTY_FILTERS)
  const [branches, setBranches] = useState<Branch[] | null>(null)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    let active = true
    const timer = window.setTimeout(() => {
      api.branches(filters).then((result) => {
        if (active) { setBranches(result); setError('') }
      }).catch(() => {
        if (active) { setBranches(null); setError('Не удалось загрузить отделения.') }
      }).finally(() => { if (active) setLoading(false) })
    }, 180)
    return () => { active = false; window.clearTimeout(timer) }
  }, [filters])

  function filter(changes: Partial<BranchFilters>) {
    setLoading(true)
    setFilters({ ...filters, ...changes })
  }

  return <>
    <header className="page-heading registry-heading">
      <div><h1>Реестр отделений</h1><p>Карточки отделений, приборы учёта и работы по каждому объекту.</p></div>
      {canCreate && <button type="button" className="button primary" onClick={onCreate}>Добавить отделение</button>}
    </header>
    <section className="panel" aria-label="Поиск и список отделений">
      <div className="registry-filters">
        <label>Поиск по коду и адресу
          <input type="search" placeholder="Например, 443001" value={filters.query}
            onChange={(e) => filter({ query: e.target.value })} />
        </label>
        <label>Регион
          <select value={filters.region} onChange={(e) => filter({ region: e.target.value })}>
            <option value="">Все регионы</option>
            {catalog.regions.map((item) => <option key={item.code} value={item.code}>{item.name}</option>)}
          </select>
        </label>
        <label>Тип отделения
          <select value={filters.type} onChange={(e) => filter({ type: e.target.value })}>
            <option value="">Все типы</option>
            {catalog.types.map((item) => <option key={item.code} value={item.code}>{item.name}</option>)}
          </select>
        </label>
      </div>
      {loading && <p className="muted inset" role="status">Загружаем список…</p>}
      {error && <p className="message error inset" role="alert">{error}</p>}
      {!loading && branches?.length === 0 && <p className="muted inset">Отделения не найдены. Измените поиск или фильтры.</p>}
      {!loading && !!branches?.length && <>
        <div className="panel-heading with-count"><h2>Отделения</h2><span className="count">Найдено {branches.length}</span></div>
        <ul className="branch-list">
          {branches.map((branch) => <li key={branch.code}>
            <a className="branch-row registry-row" href={branchLink(branch.code)}>
              <span className="branch-code">{branch.code}</span>
              <span><strong>{branch.name}</strong><small>{branch.address}</small></span>
              <span className="registry-meta">{branch.regionName}<small>{branch.typeName}</small></span>
            </a>
          </li>)}
        </ul>
      </>}
    </section>
  </>
}

function BranchCard({ code, section, query, catalog, profile }: {
  code: string
  section?: BranchSection
  query?: string
  catalog: BranchCatalog
  profile: Profile
}) {
  const [branch, setBranch] = useState<Branch | null>(null)
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const [photoError, setPhotoError] = useState('')
  const [uploading, setUploading] = useState(false)
  const isAdmin = profile.role === 'ADMIN'
  const canEdit = isAdmin || profile.permissions.includes('EDIT_BRANCH')
  const editing = !section && canEdit && new URLSearchParams(query).get('edit') === '1'

  useEffect(() => {
    let active = true
    api.branch(code).then((result) => { if (active) setBranch(result) })
      .catch((reason: Error) => { if (active) setError(reason.message) })
    return () => { active = false }
  }, [code])

  async function upload(file: File) {
    setPhotoError('')
    setUploading(true)
    try {
      await api.uploadPhoto(code, file)
      setBranch((value) => value && { ...value, hasPhoto: true })
      setRevision((value) => value + 1)
    } catch (reason) {
      setPhotoError(reason instanceof Error ? reason.message : 'Фото не загрузилось.')
    } finally {
      setUploading(false)
    }
  }

  return <>
    <a className="back-link" href="#/branches">Все отделения</a>
    {error && <p className="message error inset" role="alert">{error}</p>}
    {!branch && !error && <p className="inset" role="status">Загружаем карточку…</p>}
    {branch && <>
      <header className="page-heading registry-heading">
        <div><span className="branch-code">{branch.code}</span><h1>{branch.name}</h1><p>{branch.address}</p></div>
        {!section && canEdit && !editing && <button type="button" className="button quiet"
          onClick={() => { window.location.hash = branchLink(code) + '?edit=1' }}>Редактировать</button>}
      </header>
      <nav className="branch-tabs" aria-label="Разделы отделения">
        <a href={branchLink(code)} aria-current={!section ? 'page' : undefined}>Карточка</a>
        {Object.entries(SECTIONS).map(([key, label]) =>
          <a key={key} href={branchLink(code, key as BranchSection)} aria-current={section === key ? 'page' : undefined}>{label}</a>)}
      </nav>
      {section ? <BranchSections key={section + (query ?? '')} code={code} section={section} profile={profile} /> :
        editing ? <BranchEditor branch={branch} catalog={catalog} administrator={isAdmin}
          onCancel={() => { window.location.hash = branchLink(code) }} onSave={(saved) => {
            if (saved.code === code) setBranch(saved)
            window.location.hash = branchLink(saved.code)
          }} /> :
          <div className="branch-card-grid">
            <section className="panel">
              <div className="panel-heading"><h2>Паспорт отделения</h2></div>
              <dl className="detail-fields">
                <Field label="Регион" value={branch.regionName} />
                <Field label="Тип" value={branch.typeName} />
                <Field label="Площадь" value={branch.area === null ? null : branch.area.toLocaleString('ru-RU') + ' м²'} />
                <Field label="Этажность" value={branch.floors} />
                <Field label="Режим работы" value={branch.openingHours} />
                <Field label="Ответственные" value={branch.responsiblePeople} />
                {branch.directorySource && <div><dt>Справочник</dt><dd>
                  <a href={branch.directorySource} target="_blank" rel="noreferrer">Карточка Почты России</a>
                  {branch.directoryAsOf && <span> · сверено {branch.directoryAsOf.split('-').reverse().join('.')}</span>}
                </dd></div>}
              </dl>
            </section>
            <section className="panel">
              <div className="panel-heading"><h2>Фото отделения</h2></div>
              <div className="inset photo-panel">
                {branch.hasPhoto ? <img src={'/api/v1' + branchPath(code) + '/photo?v=' + revision}
                  alt={'Фото отделения «' + branch.name + '»'} /> : <p className="muted">Фото ещё не загружено.</p>}
                {canEdit && <label>{uploading ? 'Загружаем фото…' : 'Загрузить фото (JPEG или PNG)'}
                  <input type="file" accept="image/jpeg,image/png" disabled={uploading} onChange={(event) => {
                    const file = event.currentTarget.files?.[0]
                    if (file) void upload(file)
                    event.currentTarget.value = ''
                  }} />
                </label>}
                {photoError && <p className="message error" role="alert">{photoError}</p>}
              </div>
            </section>
          </div>}
    </>}
  </>
}

function Field({ label, value }: { label: string; value: string | number | null }) {
  return <div><dt>{label}</dt><dd>{value ?? 'Не указано'}</dd></div>
}

function BranchEditor({ branch, catalog, administrator, onSave, onCancel }: {
  branch?: Branch
  catalog: BranchCatalog
  administrator: boolean
  onSave: (branch: Branch) => void
  onCancel: () => void
}) {
  const [data, setData] = useState<BranchInput>({
    code: branch?.code ?? '', name: branch?.name ?? '', address: branch?.address ?? '',
    regionCode: branch?.regionCode ?? '', typeCode: branch?.typeCode ?? '',
    area: branch?.area?.toString() ?? '', floors: branch?.floors ?? 1,
    openingHours: branch?.openingHours ?? '', responsiblePeople: branch?.responsiblePeople ?? '',
  })
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    setError('')
    try {
      onSave(await api.saveBranch(data, branch?.code))
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Карточка не сохранена.')
    } finally {
      setSaving(false)
    }
  }

  return <form className="panel inset registry-form" onSubmit={(event) => void submit(event)}>
    <fieldset className="field-grid" disabled={saving}>
      <label>Код отделения<input required maxLength={30} value={data.code} onChange={(e) => setData({ ...data, code: e.target.value })} /></label>
      <label>Название<input required maxLength={160} value={data.name} onChange={(e) => setData({ ...data, name: e.target.value })} /></label>
      <label className="wide-field">Адрес<input required maxLength={240} value={data.address} onChange={(e) => setData({ ...data, address: e.target.value })} /></label>
      <label>Регион<select required disabled={!administrator} value={data.regionCode} onChange={(e) => setData({ ...data, regionCode: e.target.value })}>
        <option value="">Выберите регион</option>{catalog.regions.map((x) => <option key={x.code} value={x.code}>{x.name}</option>)}
      </select></label>
      <label>Тип отделения<select required value={data.typeCode} onChange={(e) => setData({ ...data, typeCode: e.target.value })}>
        <option value="">Выберите тип</option>{catalog.types.map((x) => <option key={x.code} value={x.code}>{x.name}</option>)}
      </select></label>
      <label>Площадь, м²<input type="number" min="0.01" step="0.01" required value={data.area} onChange={(e) => setData({ ...data, area: e.target.value })} /></label>
      <label>Этажность<input type="number" min="1" max="200" required value={data.floors || ''} onChange={(e) => setData({ ...data, floors: Number(e.target.value) })} /></label>
      <label>Режим работы<input required maxLength={300} value={data.openingHours} onChange={(e) => setData({ ...data, openingHours: e.target.value })} /></label>
      <label>Ответственные<input required maxLength={500} value={data.responsiblePeople} onChange={(e) => setData({ ...data, responsiblePeople: e.target.value })} /></label>
      <div className="form-actions"><button className="button primary">{saving ? 'Сохраняем…' : 'Сохранить карточку'}</button>
        <button className="button quiet" type="button" onClick={onCancel}>Отмена</button></div>
    </fieldset>
    {error && <p className="message error" role="alert">{error}</p>}
  </form>
}
