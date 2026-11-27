import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { AccessPanel } from './AccessPanel'
import { AnalyticsWorkspace } from './AnalyticsWorkspace'
import { api, ApiError, branchPath } from './api'
import { BranchWorkspace } from './BranchWorkspace'
import { MonitoringWorkspace } from './MonitoringWorkspace'
import type { Branch, Profile } from './api'
import './App.css'

const demoUsers = [
  ['staff', 'Сотрудник отделения'],
  ['manager', 'Руководитель отделения'],
  ['maintenance', 'Служба эксплуатации'],
  ['regional', 'Региональный менеджер'],
  ['admin', 'Администратор'],
  ['staff-scenario', 'Сотрудник учебного отделения'],
  ['maintenance-scenario', 'Инженер учебного отделения'],
] as const

type Workspace = { profile: Profile; branches: Branch[] }

function staffReadingsPath({ profile, branches }: Workspace) {
  const branch = branches[0]
  return profile.role === 'STAFF' && branch ? '#' + branchPath(branch.code) + '/readings' : null
}

async function loadWorkspace(): Promise<Workspace> {
  const profile = await api.profile()
  return { profile, branches: await api.branches() }
}

function Brand({ intro = false }: { intro?: boolean }) {
  return (
    <div className="brand">
      <img className="brand-logo" src={intro ? '/russian-post-logo-white.svg' : '/russian-post-logo.svg'}
        width="269" height="39" alt="Почта России" />
      {!intro && <strong>Энергоучёт</strong>}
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
        <Brand intro />
        <div className="signin-copy">
          <h1 id="welcome-title">Энергоучёт</h1>
          <p>Учёт ресурсов и управление эксплуатацией сети почтовых отделений.</p>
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
                    <button type="button" disabled={pending} aria-pressed={username === login} onClick={() => {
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

function hashPage(hash: string) {
  if (hash.startsWith('#/monitoring')) return 'monitoring'
  if (hash.startsWith('#/analytics')) return 'analytics'
  return 'branches'
}

function Desk({ workspace, onLogout, demoEnabled }: { workspace: Workspace; onLogout: () => void; demoEnabled: boolean }) {
  const [page, setPage] = useState<'branches' | 'access' | 'monitoring' | 'analytics'>(() => hashPage(window.location.hash))
  const [monitorRoute, setMonitorRoute] = useState(window.location.hash)

  useEffect(() => {
    const navigate = () => {
      const hash = window.location.hash
      setMonitorRoute(hash)
      setPage(hashPage(hash))
    }
    window.addEventListener('hashchange', navigate)
    return () => window.removeEventListener('hashchange', navigate)
  }, [])

  const [error, setError] = useState('')
  const [leaving, setLeaving] = useState(false)
  const { profile } = workspace
  const canAnalyze = profile.role === 'ADMIN' || profile.permissions.includes('COMPARE_BRANCHES')
  const [branches, setBranches] = useState(workspace.branches)
  const readingsPath = staffReadingsPath(workspace)
  const onReadingsPage = readingsPath && monitorRoute.split('?')[0] === readingsPath

  async function openAccess() {
    try {
      setBranches(await api.branches())
      setPage('access')
    } catch {
      setError('Не удалось обновить список отделений.')
    }
  }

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
          {readingsPath && <a href={readingsPath} aria-current={onReadingsPage ? 'page' : undefined}>Внести показание</a>}
          <button type="button" aria-current={page === 'branches' && !onReadingsPage ? 'page' : undefined}
            onClick={() => { window.location.hash = '#/branches'; setPage('branches') }}>Отделения</button>
          <button type="button" aria-current={page === 'monitoring' ? 'page' : undefined}
            onClick={() => { window.location.hash = '#/monitoring'; setPage('monitoring') }}>Перерасход</button>
          {canAnalyze && <a href="#/analytics" aria-current={page === 'analytics' ? 'page' : undefined}>Аналитика сети</a>}
          {profile.permissions.includes('MANAGE_ACCESS') && (
            <button type="button" aria-current={page === 'access' ? 'page' : undefined}
              onClick={() => void openAccess()}>Управление доступом</button>
          )}
        </nav>
        <div className="sidebar-account">
          <div className="identity">
            <span className="avatar" aria-hidden="true">{profile.displayName[0]}</span>
            <span><strong>{profile.displayName}</strong><small>{profile.roleLabel}</small></span>
          </div>
          <button type="button" className="button quiet logout" disabled={leaving} onClick={() => void logout()}>
            {leaving ? 'Выходим…' : 'Выйти'}
          </button>
          {error && <p className="message error" role="alert">{error}</p>}
        </div>
      </aside>
      <main className="workspace">
        {page === 'branches' ? <BranchWorkspace profile={profile} /> :
          page === 'monitoring' ? <MonitoringWorkspace key={monitorRoute} profile={profile} demoEnabled={demoEnabled}
            canOpenDemo={branches.some((branch) => branch.code === 'DEMO-SAM-01')} /> :
          page === 'analytics' ? canAnalyze ? <AnalyticsWorkspace key={monitorRoute} branches={branches} /> :
            <p className="message error" role="alert">Аналитика доступна региональному менеджеру и администратору.</p> :
            <AccessPanel branches={branches} />}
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

  function enter(session: Workspace) {
    const readingsPath = staffReadingsPath(session)
    if (readingsPath && (!window.location.hash || window.location.hash === '#/')) {
      window.history.replaceState(null, '', readingsPath)
    }
    setWorkspace(session)
  }

  function leave() {
    window.history.replaceState(null, '', window.location.pathname + window.location.search)
    setWorkspace(null)
  }

  if (state === 'loading') return <main className="boot" role="status">Подключаемся к Энергоучёту…</main>
  if (state === 'error') return (
    <main className="boot">
      <h1>Не удалось подключиться к Энергоучёту</h1>
      <button type="button" className="button primary" onClick={() => window.location.reload()}>Повторить</button>
    </main>
  )
  return workspace
    ? <Desk workspace={workspace} demoEnabled={demoEnabled} onLogout={leave} />
    : <Login onLogin={enter} demoEnabled={demoEnabled} />
}
