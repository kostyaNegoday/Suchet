import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AccessPanel } from './AccessPanel'
import { AnalyticsWorkspace } from './AnalyticsWorkspace'
import { api, ApiError, branchPath, sessionExpiredEvent } from './api'
import { BranchWorkspace } from './BranchWorkspace'
import { RoleDashboard } from './RoleDashboard'
import { PersonalProfile } from './PersonalProfile'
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
  const logo = <img className="brand-logo" src={intro ? '/russian-post-logo-white.svg' : '/russian-post-logo.svg'}
    width="269" height="39" alt="Почта России" />
  return <div className="brand">
    {intro ? logo : <>
      <a className="brand-link" href="https://share.google/Ols6c7kqnD0M7m0JK" rel="noreferrer">{logo}</a>
      <strong>Энергоучёт</strong>
    </>}
  </div>
}

function Login({ onLogin, demoEnabled, sessionExpired }: {
  onLogin: (workspace: Workspace) => void; demoEnabled: boolean; sessionExpired: boolean
}) {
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
          {sessionExpired && <p className="message session-notice" role="status">Сеанс завершился. Войдите ещё раз, чтобы продолжить работу.</p>}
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
  const [path] = hash.split('?')
  if (path === '#/monitoring') return 'monitoring'
  if (path === '#/analytics') return 'analytics'
  if (path === '#/access') return 'access'
  if (path === '#/profile') return 'profile'
  if (path === '#/branches' || path.startsWith('#/branches/')) return 'branches'
  return 'home'
}

function Desk({ workspace, onLogout, demoEnabled }: { workspace: Workspace; onLogout: () => void; demoEnabled: boolean }) {
  const [route, setRoute] = useState(window.location.hash)
  const page = hashPage(route)
  const content = useRef<HTMLElement>(null)
  const [error, setError] = useState('')
  const [leaving, setLeaving] = useState(false)
  const [profile, setProfile] = useState(workspace.profile)
  const canAnalyze = profile.role === 'ADMIN' || profile.permissions.includes('COMPARE_BRANCHES')
  const canManageAccess = profile.permissions.includes('MANAGE_ACCESS')
  const [branches, setBranches] = useState(workspace.branches)
  const readingsPath = staffReadingsPath({ profile, branches })
  const onReadingsPage = readingsPath && route.split('?')[0] === readingsPath

  useEffect(() => {
    let active = true
    let revision = 0
    const navigate = (event: HashChangeEvent) => {
      const next = window.location.hash
      const target = hashPage(next)
      setRoute(next)
      if (new URL(event.oldURL).hash.split('?')[0] === next.split('?')[0]) return
      content.current?.focus({ preventScroll: true })
      window.scrollTo(0, 0)
      if (target !== 'home' && target !== 'access' && target !== 'analytics' && target !== 'profile') return
      const current = ++revision
      const account = target === 'profile' ? api.profile() : Promise.resolve(undefined)
      Promise.all([api.branches(), account]).then(([result, updatedProfile]) => {
        if (!active || current !== revision) return
        setBranches(result)
        if (updatedProfile) setProfile(updatedProfile)
      }).catch(() => {
        if (active && current === revision) setError('Не удалось обновить данные кабинета.')
      })
    }
    window.addEventListener('hashchange', navigate)
    return () => {
      active = false
      window.removeEventListener('hashchange', navigate)
    }
  }, [])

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
          <a href="#/" aria-current={page === 'home' ? 'page' : undefined}>Главная</a>
          {readingsPath && <a href={readingsPath} aria-current={onReadingsPage ? 'page' : undefined}>Внести показание</a>}
          <a href="#/branches" aria-current={page === 'branches' && !onReadingsPage ? 'page' : undefined}>Отделения</a>
          <a href="#/monitoring" aria-current={page === 'monitoring' ? 'page' : undefined}>Перерасход</a>
          {canAnalyze && <a href="#/analytics" aria-current={page === 'analytics' ? 'page' : undefined}>Аналитика сети</a>}
          {canManageAccess && <a href="#/access" aria-current={page === 'access' ? 'page' : undefined}>Управление доступом</a>}
        </nav>
        <div className="sidebar-account">
          <a href="#/profile" className="identity identity-link" aria-current={page === 'profile' ? 'page' : undefined}>
            <span className="avatar" aria-hidden="true">{profile.displayName[0]}</span>
            <span><strong>{profile.displayName}</strong><small>{profile.roleLabel}</small></span>
          </a>
          <button type="button" className="button quiet logout" disabled={leaving} onClick={() => void logout()}>
            {leaving ? 'Выходим…' : 'Выйти'}
          </button>
          {error && <p className="message error" role="alert">{error}</p>}
        </div>
      </aside>
      <main className="workspace" ref={content} tabIndex={-1}>
        {page === 'profile' && <PersonalProfile profile={profile} branches={branches} />}
        {page === 'home' && <RoleDashboard profile={profile} branches={branches} />}
        {page === 'branches' && <BranchWorkspace profile={profile} />}
        {page === 'monitoring' && <MonitoringWorkspace key={route} profile={profile} demoEnabled={demoEnabled}
          canOpenDemo={branches.some(branch => branch.code === 'DEMO-SAM-01')} />}
        {page === 'analytics' && (canAnalyze ? <AnalyticsWorkspace key={route} branches={branches} /> :
          <p className="message error" role="alert">Аналитика доступна региональному менеджеру и администратору.</p>)}
        {page === 'access' && (canManageAccess ? <AccessPanel branches={branches} /> :
          <p className="message error" role="alert">Управление доступом доступно администратору.</p>)}
      </main>
    </div>
  )
}

export default function App() {
  const [state, setState] = useState<'loading' | 'ready' | 'error'>('loading')
  const [workspace, setWorkspace] = useState<Workspace | null>(null)
  const [demoEnabled, setDemoEnabled] = useState(false)
  const [sessionExpired, setSessionExpired] = useState(false)

  useEffect(() => {
    const expire = () => { setWorkspace(null); setSessionExpired(true) }
    window.addEventListener(sessionExpiredEvent, expire)
    return () => window.removeEventListener(sessionExpiredEvent, expire)
  }, [])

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
    : <Login demoEnabled={demoEnabled} sessionExpired={sessionExpired} onLogin={session => {
      setSessionExpired(false)
      setWorkspace(session)
    }} />
}
