import { branchPath, permissionLabels } from './api'
import type { Branch, Profile } from './api'

export function PersonalProfile({ profile, branches }: { profile: Profile; branches: Branch[] }) {
  const byRegion = profile.role === 'REGIONAL_MANAGER'
  const wholeNetwork = profile.role === 'ADMIN'
  const regions = [...new Set(branches.map(branch => branch.regionName))]

  return <>
    <header className="page-heading">
      <h1>Мой профиль</h1>
      <p>Данные вашей учётной записи и доступ к отделениям.</p>
    </header>
    <div className="overview-grid">
      <section className="panel" aria-labelledby="profile-account">
        <div className="panel-heading"><h2 id="profile-account">Учётная запись</h2></div>
        <dl className="detail-fields">
          <div><dt>Имя</dt><dd>{profile.displayName}</dd></div>
          <div><dt>Логин</dt><dd>{profile.username}</dd></div>
          <div><dt>Роль</dt><dd>{profile.roleLabel}</dd></div>
        </dl>
        <div className="inset"><a className="back-link" href="#/">Открыть рабочий кабинет</a></div>
      </section>
      <section className="panel" aria-labelledby="profile-scope">
        <div className="panel-heading"><h2 id="profile-scope">Доступ к отделениям</h2></div>
        <div className="inset profile-scope">
          {wholeNetwork && <p>Вся сеть. Доступно отделений: {branches.length.toLocaleString('ru-RU')}.</p>}
          {byRegion && regions.length > 0 && <p>{regions.join(', ')}. Доступно отделений: {branches.length.toLocaleString('ru-RU')}.</p>}
          {!wholeNetwork && branches.length === 0 && <p>Отделения пока не назначены.</p>}
          {!wholeNetwork && !byRegion && branches.length > 0 && <ul>
            {branches.map(branch => <li key={branch.code}>
              <a className="back-link" href={'#' + branchPath(branch.code)}>{branch.code} · {branch.name}</a>
            </li>)}
          </ul>}
          {(wholeNetwork || byRegion) && branches.length > 0 && <a className="back-link" href="#/branches">Открыть реестр отделений</a>}
          {profile.permissions.length > 0 && <div className="profile-permissions">
            <h3>Полномочия</h3>
            <ul>{profile.permissions.map(permission => <li key={permission}>{permissionLabels[permission]}</li>)}</ul>
          </div>}
        </div>
      </section>
    </div>
  </>
}
