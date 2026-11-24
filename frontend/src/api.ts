export const roleLabels = {
  STAFF: 'Сотрудник отделения',
  BRANCH_MANAGER: 'Руководитель отделения',
  MAINTENANCE: 'Служба эксплуатации',
  REGIONAL_MANAGER: 'Региональный менеджер',
  ADMIN: 'Администратор',
} as const

export type Role = keyof typeof roleLabels

export const permissionLabels = {
  REPORT_READINGS: 'Вносить показания',
  EDIT_BRANCH: 'Вести карточку отделения',
  REVIEW_WORK: 'Контролировать работы отделения',
  MANAGE_METERS: 'Вести приборы учёта',
  MANAGE_WORK: 'Управлять эксплуатационными работами',
  COMPARE_BRANCHES: 'Сравнивать отделения региона',
  ASSIGN_WORK: 'Назначать работы',
  MANAGE_ACCESS: 'Управлять ролями и доступом',
  MANAGE_CATALOGS: 'Управлять справочниками',
} as const

export type Profile = {
  username: string
  displayName: string
  role: Role
  roleLabel: string
  permissions: (keyof typeof permissionLabels)[]
}

export type Branch = {
  code: string
  name: string
  address: string
  regionCode: string
  regionName: string
}

export type Assignment = {
  role: Role
  regionCode: string | null
  branchCodes: string[]
}

export type Account = Assignment & {
  username: string
  displayName: string
  editable: boolean
}

export type AccessSettings = {
  accounts: Account[]
  regions: { code: string; name: string }[]
}

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

async function request<T>(path: string, options?: RequestInit): Promise<T> {
  const response = await fetch('/api/v1' + path, {
    ...options,
    cache: 'no-store',
  })
  if (!response.ok) {
    const problem = response.headers.get('Content-Type')?.includes('json')
      ? await response.json() as { detail?: string }
      : null
    const statusMessages: Record<number, string> = {
      400: 'Проверьте введённые данные.',
      401: 'Войдите, чтобы продолжить.',
      403: 'У вас нет доступа к этому действию.',
      404: 'Запись недоступна.',
    }
    throw new ApiError(response.status, problem?.detail ?? statusMessages[response.status] ?? 'Сервис временно недоступен.')
  }
  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

async function change<T>(path: string, method: string, body?: URLSearchParams | Assignment) {
  const { headerName, token } = await request<{ headerName: string; token: string }>('/auth/csrf')
  const headers = new Headers({ [headerName]: token })
  if (body && !(body instanceof URLSearchParams)) {
    headers.set('Content-Type', 'application/json')
  }
  return request<T>(path, {
    method,
    headers,
    body: body instanceof URLSearchParams ? body : body && JSON.stringify(body),
  })
}

export const api = {
  options: () => request<{ demoEnabled: boolean }>('/auth/options'),
  login: (username: string, password: string) =>
    change<void>('/auth/login', 'POST', new URLSearchParams({ username, password })),
  logout: () => change<void>('/auth/logout', 'POST'),
  profile: () => request<Profile>('/auth/me'),
  branches: () => request<Branch[]>('/branches'),
  branch: (code: string) => request<Branch>('/branches/' + encodeURIComponent(code)),
  accessSettings: () => request<AccessSettings>('/admin/access'),
  assign: (username: string, assignment: Assignment) =>
    change<Account>('/admin/access/' + encodeURIComponent(username), 'PUT', assignment),
}
