import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { api, roleLabels } from './api'
import type { AccessSettings, Account, Assignment, Branch, Role } from './api'

function AccountEditor({ account, settings, branches, onSave }: {
  account: Account
  settings: AccessSettings
  branches: Branch[]
  onSave: (account: Account) => void
}) {
  const [assignment, setAssignment] = useState<Assignment>(account)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const [saved, setSaved] = useState(false)
  const { role, regionCode, branchCodes } = assignment

  function update(value: Assignment) {
    setAssignment(value)
    setSaved(false)
    setError('')
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    setPending(true)
    setSaved(false)
    setError('')
    try {
      const updated = await api.assign(account.username, { role, regionCode, branchCodes })
      setAssignment(updated)
      onSave(updated)
      setSaved(true)
    } catch (error) {
      setError(error instanceof Error ? error.message : 'Не удалось сохранить доступ.')
    } finally {
      setPending(false)
    }
  }

  return (
    <form className="account-editor" onSubmit={submit}>
      <fieldset disabled={pending}>
        <label>
          Роль
          <select value={role} onChange={(event) =>
            update({ role: event.target.value as Role, regionCode: null, branchCodes: [] })}>
            {Object.entries(roleLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        {role === 'REGIONAL_MANAGER' && (
          <label>
            Регион
            <select value={regionCode ?? ''} required onChange={(event) =>
              update({ ...assignment, regionCode: event.target.value || null })}>
              <option value="">Выберите регион</option>
              {settings.regions.map(({ code, name }) => <option key={code} value={code}>{name}</option>)}
            </select>
          </label>
        )}
        {(role === 'STAFF' || role === 'BRANCH_MANAGER') && (
          <label>
            Отделение
            <select value={branchCodes[0] ?? ''} required onChange={(event) =>
              update({ ...assignment, branchCodes: event.target.value ? [event.target.value] : [] })}>
              <option value="">Выберите отделение</option>
              {branches.map(({ code, name }) => <option key={code} value={code}>{code} · {name}</option>)}
            </select>
          </label>
        )}
        {role === 'MAINTENANCE' && (
          <fieldset className="branch-choices">
            <legend>Закреплённые отделения</legend>
            {branches.map(({ code, name }) => (
              <label className="checkbox-label" key={code}>
                <input type="checkbox" checked={branchCodes.includes(code)} onChange={(event) =>
                  update({ ...assignment, branchCodes: event.target.checked
                    ? [...branchCodes, code]
                    : branchCodes.filter((item) => item !== code) })} />
                <span>{code} · {name}</span>
              </label>
            ))}
          </fieldset>
        )}
        <button className="button primary" disabled={role === 'MAINTENANCE' && branchCodes.length === 0}>
          {pending ? 'Сохраняем…' : 'Сохранить доступ'}
        </button>
      </fieldset>
      {error && <p className="message error" role="alert">{error}</p>}
      {saved && <p className="message success" role="status">Доступ обновлён.</p>}
    </form>
  )
}

export function AccessPanel({ branches }: { branches: Branch[] }) {
  const [settings, setSettings] = useState<AccessSettings | null>(null)
  const [selected, setSelected] = useState<string | null>(null)
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    api.accessSettings()
      .then((result) => { if (active) setSettings(result) })
      .catch(() => { if (active) setError('Не удалось загрузить учётные записи.') })
    return () => { active = false }
  }, [])

  const account = settings?.accounts.find((account) => account.username === selected)

  return (
    <>
      <header className="page-heading">
        <h1>Управление доступом</h1>
        <p>Назначайте роли и закрепляйте отделения или регион за учётной записью.</p>
      </header>
      <div className="access-grid">
        <section className="panel" aria-labelledby="accounts-title">
          <div className="panel-heading"><h2 id="accounts-title">Учётные записи</h2></div>
          {error && <p className="message error inset" role="alert">{error}</p>}
          {!settings && !error && <p className="muted inset" role="status">Загружаем учётные записи…</p>}
          <div className="account-list">
            {settings?.accounts.map((item) => (
              <button key={item.username} className="account-row" type="button"
                aria-pressed={selected === item.username} onClick={() => setSelected(item.username)}>
                <span className="avatar">{item.displayName[0]}</span>
                <span><strong>{item.displayName}</strong><small>{roleLabels[item.role]}</small></span>
              </button>
            ))}
          </div>
        </section>
        <section className="panel" aria-label="Настройка учётной записи">
          <div className="panel-heading">
            <h2>{account?.displayName ?? 'Настройки роли'}</h2>
            {account && <p>{account.username}</p>}
          </div>
          {settings && account?.editable && (
            <AccountEditor key={account.username} account={account} settings={settings} branches={branches}
              onSave={(updated) => setSettings({
                ...settings,
                accounts: settings.accounts.map((item) => item.username === updated.username ? updated : item),
              })} />
          )}
          {account && !account.editable && <p className="muted inset">Роль этой учётной записи защищена от изменения.</p>}
          {!account && <p className="muted inset">Выберите учётную запись.</p>}
        </section>
      </div>
    </>
  )
}
