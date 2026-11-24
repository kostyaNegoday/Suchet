import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { AccessPanel } from './AccessPanel'
import { api, ApiError, permissionLabels } from './api'
import type { Branch, Profile } from './api'
import './App.css'

const demoUsers = [
  ['staff', 'Сотрудник отделения'],
  ['manager', 'Руководитель отделения'],
  ['maintenance', 'Служба эксплуатации'],
  ['regional', 'Региональный менеджер'],
  ['admin', 'Администратор'],
] as const

type Workspace = { profile: Profile; branches: Branch[] }

async function loadWorkspace(): Promise<Workspace> {
  const profile = await api.profile()
  return { profile, branches: await api.branches() }
}

function Brand() {
  return (
    <div className="brand">
      <span className="brand-mark" aria-hidden="true">Э</span>
      <span><strong>Энергоучёт</strong><small>Эксплуатация отделений</small></span>
    </div>
  )
}

function Login({ onLogin, demoEnabled }: { onLogin: (workspace: Workspace) => void; demoEnabled: boolean }) {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)

  async function submit(event: FormEvent) {
    event.preventDefault()
    setPending(true)
    setError('')
    try {
      await api.login(username.trim(), password)
      onLogin(await loadWorkspace())
    } catch (error) {
      setError(error instanceof ApiError && error.status === 401
        ? 'Проверьте логин и пароль.'
        : 'Не удалось войти. Попробуйте ещё раз.')
    } finally {
      setPending(false)
    }
  }

  return (
    <main className="signin-page">
      <section className="signin-intro" aria-labelledby="welcome-title">
        <Brand />
        <div className="signin-copy">
          <h1 id="welcome-title">Сеть почтовых отделений</h1>
          <p>Учёт ресурсов и управление эксплуатацией.</p>
        </div>
        <div className="postal-route" aria-hidden="true">
          <span className="postal-route-start" />
          <span className="postal-route-stop" />
          <span className="postal-route-end" />
        </div>
      </section>
      <div className="signin-content">
        <section className="signin-panel" aria-labelledby="login-title">
          <h2 id="login-title">Вход в Энергоучёт</h2>
          <form onSubmit={submit}>
            <fieldset disabled={pending}>
              <label>
                Логин
                <input value={username} onChange={(event) => setUsername(event.target.value)}
                  autoComplete="username" maxLength={80} required id="username" />
              </label>
              <label>
                Пароль
                <input type="password" value={password} onChange={(event) => setPassword(event.target.value)}
                  autoComplete="current-password" required id="password" />
              </label>
              {error && <p className="message error" role="alert">{error}</p>}
              <button className="button primary">{pending ? 'Входим…' : 'Войти'}</button>
            </fieldset>
          </form>
          {demoEnabled && (
            <div className="demo-accounts">
              <h3>Демо-аккаунты</h3>
              <ul>
                {demoUsers.map(([login, title]) => (
                  <li key={login}>
                    <button type="button" disabled={pending} onClick={() => {
                      setUsername(login)
                      setError('')
                      document.getElementById('password')?.focus()
                    }}>
                      <span>{title}</span><code>{login}</code>
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </section>
      </div>
    </main>
  )
}

const roleHeadings: Record<Profile['role'], string> = {
  STAFF: 'Моё отделение',
  BRANCH_MANAGER: 'Моё отделение',
  MAINTENANCE: 'Отделения в обслуживании',
  REGIONAL_MANAGER: 'Отделения региона',
  ADMIN: 'Сеть отделений',
}

function BranchList({ workspace }: { workspace: Workspace }) {
  const [detail, setDetail] = useState<Branch | null>(null)
  const [loading, setLoading] = useState<string | null>(null)
  const [error, setError] = useState('')
  const { profile, branches } = workspace

  async function openBranch(code: string) {
    setLoading(code)
    setError('')
    setDetail(null)
    try {
      setDetail(await api.branch(code))
    } catch (error) {
      setError(error instanceof Error ? error.message : 'Проверьте подключение к сервису.')
    } finally {
      setLoading(null)
    }
  }

  return (
    <>
      <header className="page-heading">
        <h1>{roleHeadings[profile.role]}</h1>
      </header>
      <div className="overview-grid">
        <section className="panel" aria-labelledby="branch-title">
          <div className="panel-heading with-count">
            <h2 id="branch-title">Доступные отделения</h2>
            <span className="count">{branches.length}</span>
          </div>
          {branches.length === 0 && <p className="muted inset">За вами пока не закреплены отделения.</p>}
          <ul className="branch-list">
            {branches.map((branch) => (
              <li key={branch.code}>
                <button type="button" className="branch-row" onClick={() => void openBranch(branch.code)}
                  disabled={loading !== null} aria-pressed={detail?.code === branch.code}>
                  <span className="branch-code">{branch.code}</span>
                  <span>
                    <strong>{branch.name}</strong>
                    <small>{loading === branch.code ? 'Загружаем…' : branch.regionName}</small>
                  </span>
                </button>
              </li>
            ))}
          </ul>
          {error && <p className="message error inset" role="alert">{error}</p>}
        </section>
        <section className="panel permissions-panel" aria-labelledby="permissions-title">
          <div className="panel-heading"><h2 id="permissions-title">Права вашей роли</h2></div>
          <ul className="permissions-list">
            {profile.permissions.map((permission) => <li key={permission}>{permissionLabels[permission]}</li>)}
          </ul>
        </section>
      </div>
      {detail && (
        <section className="panel branch-detail" aria-labelledby="detail-title">
          <div className="panel-heading with-count">
            <div><h2 id="detail-title">{detail.name}</h2><p>Отделение {detail.code}</p></div>
            <button type="button" className="button quiet" onClick={() => setDetail(null)}>Скрыть</button>
          </div>
          <dl className="detail-fields">
            <div><dt>Регион</dt><dd>{detail.regionName}</dd></div>
            <div><dt>Адрес</dt><dd>{detail.address}</dd></div>
          </dl>
        </section>
      )}
    </>
  )
}

function Desk({ workspace, onLogout }: { workspace: Workspace; onLogout: () => void }) {
  const [page, setPage] = useState<'branches' | 'access'>('branches')
  const [error, setError] = useState('')
  const [leaving, setLeaving] = useState(false)
  const { profile, branches } = workspace

  async function logout() {
    setLeaving(true)
    setError('')
    try {
      await api.logout()
      onLogout()
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        onLogout()
        return
      }
      setError('Не удалось выйти. Попробуйте ещё раз.')
    } finally {
      setLeaving(false)
    }
  }

  return (
    <div className="desk">
      <aside className="sidebar">
        <Brand />
        <nav aria-label="Рабочий кабинет">
          <button type="button" aria-current={page === 'branches' ? 'page' : undefined}
            onClick={() => setPage('branches')}>Отделения</button>
          {profile.permissions.includes('MANAGE_ACCESS') && (
            <button type="button" aria-current={page === 'access' ? 'page' : undefined}
              onClick={() => setPage('access')}>Управление доступом</button>
          )}
        </nav>
        <div className="identity">
          <span className="avatar">{profile.displayName[0]}</span>
          <span><strong>{profile.displayName}</strong><small>{profile.roleLabel}</small></span>
        </div>
        <button type="button" className="button quiet logout" disabled={leaving} onClick={() => void logout()}>
          {leaving ? 'Выходим…' : 'Выйти'}
        </button>
        {error && <p className="message error" role="alert">{error}</p>}
      </aside>
      <main className="workspace">
        {page === 'branches' ? <BranchList workspace={workspace} /> : <AccessPanel branches={branches} />}
      </main>
    </div>
  )
}

export default function App() {
  const [state, setState] = useState<'loading' | 'ready' | 'error'>('loading')
  const [workspace, setWorkspace] = useState<Workspace | null>(null)
  const [demoEnabled, setDemoEnabled] = useState(false)

  useEffect(() => {
    let active = true
    Promise.all([
      api.options(),
      loadWorkspace().catch((error: unknown) => {
        if (error instanceof ApiError && error.status === 401) return null
        throw error
      }),
    ]).then(([options, session]) => {
      if (!active) return
      setDemoEnabled(options.demoEnabled)
      setWorkspace(session)
      setState('ready')
    }).catch(() => {
      if (active) setState('error')
    })
    return () => { active = false }
  }, [])

  if (state === 'loading') return <main className="boot" role="status">Подключаемся к Энергоучёту…</main>
  if (state === 'error') return (
    <main className="boot">
      <h1>Не удалось подключиться к Энергоучёту</h1>
      <button type="button" className="button primary" onClick={() => window.location.reload()}>Повторить</button>
    </main>
  )
  return workspace
    ? <Desk workspace={workspace} onLogout={() => setWorkspace(null)} />
    : <Login onLogin={setWorkspace} demoEnabled={demoEnabled} />
}
