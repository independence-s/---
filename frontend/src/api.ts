export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message)
  }
}

export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers)
  headers.set('Accept', 'application/json')

  const method = options.method ?? 'GET'
  if (method !== 'GET') {
    const csrf = await api<{ headerName: string; token: string }>('/auth/csrf')
    headers.set(csrf.headerName, csrf.token)
  }

  const response = await fetch('/api' + path, { ...options, headers, credentials: 'same-origin' })
  if (!response.ok) {
    const problem: { detail?: string } = await response.json().catch(() => ({}))
    throw new ApiError(response.status, problem.detail ?? '')
  }

  const body = await response.text()
  return body ? JSON.parse(body) as T : undefined as T
}

export function json(method: 'POST' | 'PUT' | 'PATCH', body: object): RequestInit {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
}

export function errorMessage(error: unknown, fallback: string) {
  if (error instanceof ApiError) {
    if (error.status === 401) return '请重新登录后再试。'
    if (error.status === 403) return '当前账号无法完成此操作。'
    if ((error.status === 404 || error.status === 409) && error.message) return error.message
  }
  return fallback
}
