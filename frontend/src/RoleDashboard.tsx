import { useState } from 'react'
import { branchPath } from './api'
import type { Branch, Profile, Role } from './api'
import './RoleDashboard.css'

type Action = { label: string; detail: string; href: string }
type Dashboard = { title: string; primary: Action; actions: Action[] }

const registry = '#/branches'
const signals = '#/monitoring'
const analytics = '#/analytics'
const priorities = '#/analytics?view=priorities'

function actionsFor(role: Role, branch?: Branch): Dashboard {
  const site = branch ? '#' + branchPath(branch.code) : registry
  const readings = branch ? site + '/readings' : registry
  const work = branch ? site + '/work' : registry
  const meters = branch ? site + '/meters' : registry

  switch (role) {
    case 'STAFF':
      return {
        title: 'Моё отделение',
        primary: { label: 'Внести показание', href: readings, detail: 'Выберите счётчик, введите число с дисплея и сохраните.' },
        actions: [
          { label: 'Посмотреть журнал показаний', href: readings + (branch ? '?view=journal' : ''), detail: 'Найдите прошлый замер, расход или фото.' },
          { label: 'Открыть карточку отделения', href: site, detail: 'Посмотрите адрес, график работы и ответственных.' },
        ],
      }
    case 'BRANCH_MANAGER':
      return {
        title: 'Управление отделением',
        primary: { label: 'Проверить работы', href: work, detail: 'Посмотрите, что назначено, кто отвечает и что уже сделано.' },
        actions: [
          { label: 'Обновить данные отделения', href: branch ? site + '?edit=1' : registry, detail: 'Измените график работы, контакты и другие сведения.' },
          { label: 'Посмотреть показания', href: readings, detail: 'Откройте журнал замеров своего отделения.' },
          { label: 'Проверить перерасход', href: signals, detail: 'Посмотрите, какой ресурс расходуется больше обычного.' },
        ],
      }
    case 'MAINTENANCE':
      return {
        title: 'Эксплуатация',
        primary: { label: 'Открыть работы отделения', href: work, detail: 'Найдите задачу, отметьте выполнение и приложите фото.' },
        actions: [
          { label: 'Приборы и тарифы', href: meters, detail: 'Добавьте или замените счётчик, внесите тариф.' },
          { label: 'Проверить показания', href: readings, detail: 'Откройте журнал. Ошибку можно исправить с указанием причины.' },
          { label: 'Проверить перерасход', href: signals, detail: 'Посмотрите сигналы по закреплённым отделениям.' },
        ],
      }
    case 'REGIONAL_MANAGER':
      return {
        title: 'Управление регионом',
        primary: { label: 'Проверить перерасход', href: signals, detail: 'Откройте сигнал, проверьте причину и назначьте работу.' },
        actions: [
          { label: 'Выбрать работы по приоритету', href: priorities, detail: 'Посмотрите, где перерасход в рублях выше и какой эффект уже измерен.' },
          { label: 'Сравнить отделения', href: analytics, detail: 'Откройте месячный график и сравните похожие объекты на матрице.' },
          { label: 'Найти отделение', href: registry, detail: 'Откройте карточку, приборы, показания или работы объекта.' },
        ],
      }
    case 'ADMIN':
      return {
        title: 'Управление системой',
        primary: { label: 'Настроить доступ', href: '#/access', detail: 'Выберите сотрудника и назначьте роль, регион или отделение.' },
        actions: [
          { label: 'Добавить отделение', href: '#/branches?new=1', detail: 'Заполните карточку нового объекта.' },
          { label: 'Найти отделение', href: registry, detail: 'Ищите по индексу и адресу, чтобы проверить данные объекта.' },
          { label: 'Посмотреть аналитику сети', href: analytics, detail: 'Сравните отделения и откройте приоритеты работ.' },
        ],
      }
  }
}

export function RoleDashboard({ profile, branches }: { profile: Profile; branches: Branch[] }) {
  const [selected, setSelected] = useState('')
  const branch = branches.find(item => item.code === selected) ?? branches[0]
  const isRegional = profile.role === 'REGIONAL_MANAGER'
  const isAdmin = profile.role === 'ADMIN'
  const forBranch = !isRegional && !isAdmin
  const dashboard = actionsFor(profile.role, branch)
  const scopeEmpty = !branch && !isAdmin

  return <div className="role-home">
    <section className="role-intro" aria-labelledby="role-title">
      <div className="role-intro-copy">
        <h1 id="role-title">{dashboard.title}</h1>
        {scopeEmpty ? <p>В вашем кабинете пока нет отделений. Уточните доступ у администратора.</p> :
          <><p>{dashboard.primary.detail}</p>
            {profile.role === 'MAINTENANCE' && branches.length > 1 &&
              <label className="role-picker" htmlFor="dashboard-branch">Отделение для работы
                <select id="dashboard-branch" value={branch?.code ?? ''} onChange={event => setSelected(event.target.value)}>
                  {branches.map(item => <option key={item.code} value={item.code}>{item.code} · {item.name}</option>)}
                </select>
              </label>}
            <a className="button role-primary" href={dashboard.primary.href}>{dashboard.primary.label}</a></>}
      </div>
      <div className="role-scope">
        {forBranch && branch && <div className="role-scope-address">
          <strong>{branch.name}</strong>
          <span>{branch.address}</span>
        </div>}
        {!forBranch && <div className="role-scope-address">
          <strong>{isAdmin ? 'Вся сеть' : branch?.regionName ?? 'Ваш регион'}</strong>
          <span>Доступно отделений: {branches.length.toLocaleString('ru-RU')}</span>
        </div>}
      </div>
    </section>
    {!scopeEmpty && <section className="panel role-actions" aria-labelledby="role-actions-title">
      <header className="panel-heading"><h2 id="role-actions-title">Что ещё можно сделать</h2></header>
      <ul>
        {dashboard.actions.map(action => <li key={action.label}>
          <a className="role-action" href={action.href}>
            <span><strong>{action.label}</strong><small>{action.detail}</small></span>
            <span className="role-action-arrow" aria-hidden="true" />
          </a>
        </li>)}
      </ul>
    </section>}
  </div>
}
