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
  typeCode: string
  typeName: string
  area: number | null
  floors: number | null
  openingHours: string | null
  responsiblePeople: string | null
  hasPhoto: boolean
  directorySource: string | null
  directoryAsOf: string | null
}

export type BranchInput = Pick<Branch, 'code' | 'name' | 'address' | 'regionCode' | 'typeCode'> & {
  area: string
  floors: number
  openingHours: string
  responsiblePeople: string
}

type Option = { code: string; name: string }
export type BranchCatalog = { regions: Option[]; types: Option[] }
export type BranchFilters = { query: string; region: string; type: string }

export const branchPath = (code: string) => '/branches/' + encodeURIComponent(code)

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

export const sessionExpiredEvent = 'suchet:session-expired'

export async function request<T>(path: string, options?: RequestInit): Promise<T> {
  const response = await fetch('/api/v1' + path, {
    ...options,
    cache: 'no-store',
  })
  if (!response.ok) {
    if (response.status === 401 && !path.startsWith('/auth/')) {
      window.dispatchEvent(new Event(sessionExpiredEvent))
    }
    const problem = response.headers.get('Content-Type')?.includes('json')
      ? await response.json() as { detail?: string }
      : null
    const statusMessages: Record<number, string> = {
      400: 'Проверьте введённые данные.',
      401: 'Войдите, чтобы продолжить.',
      403: 'У вас нет доступа к этому действию.',
      404: 'Запись недоступна.',
      409: 'Такая запись уже существует.',
      413: 'Размер файла превышает допустимый.',
    }
    throw new ApiError(response.status, problem?.detail ?? statusMessages[response.status] ?? 'Сервис временно недоступен.')
  }
  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

export async function change<T>(path: string, method: string, body?: URLSearchParams | FormData | object) {
  const { headerName, token } = await request<{ headerName: string; token: string }>('/auth/csrf')
  const headers = new Headers({ [headerName]: token })
  const form = body instanceof URLSearchParams || body instanceof FormData
  if (body && !form) {
    headers.set('Content-Type', 'application/json')
  }
  return request<T>(path, {
    method,
    headers,
    body: form ? body : body && JSON.stringify(body),
  })
}

export const api = {
  options: () => request<{ demoEnabled: boolean }>('/auth/options'),
  login: (username: string, password: string) =>
    change<void>('/auth/login', 'POST', new URLSearchParams({ username, password })),
  logout: () => change<void>('/auth/logout', 'POST'),
  profile: () => request<Profile>('/auth/me'),
  branches: (filters?: BranchFilters) => {
    const query = new URLSearchParams(Object.entries(filters ?? {}).filter(([, value]) => value))
    return request<Branch[]>('/branches' + (query.size ? '?' + query : ''))
  },
  branch: (code: string) => request<Branch>(branchPath(code)),
  branchCatalog: () => request<BranchCatalog>('/branches/catalog'),
  saveBranch: (data: BranchInput, code?: string) =>
    change<Branch>(code ? branchPath(code) : '/branches', code ? 'PUT' : 'POST', data),
  uploadPhoto: (code: string, file: File) => {
    const form = new FormData()
    form.set('file', file)
    return change<void>(branchPath(code) + '/photo', 'POST', form)
  },
  accessSettings: () => request<AccessSettings>('/admin/access'),
  assign: (username: string, assignment: Assignment) =>
    change<Account>('/admin/access/' + encodeURIComponent(username), 'PUT', assignment),
}
