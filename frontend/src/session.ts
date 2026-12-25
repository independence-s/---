import { shallowRef } from 'vue'
import { api, ApiError } from './api'

export type AccountRole = 'DINER' | 'STAFF' | 'ADMIN'

export const accountRoleLabel: Record<AccountRole, string> = {
  DINER: '师生',
  STAFF: '食堂工作人员',
  ADMIN: '校级管理员',
}

export interface Profile {
  id: number
  username: string
  role: AccountRole
  stallId: number | null
}

export const user = shallowRef<Profile | null>(null)
let pending: Promise<Profile | null> | undefined

export function refreshSession() {
  pending ??= fetchProfile().finally(() => { pending = undefined })
  return pending
}

async function fetchProfile() {
  try {
    user.value = await api<Profile>('/auth/me')
  } catch (error) {
    if (!(error instanceof ApiError && error.status === 401)) throw error
    user.value = null
  }
  return user.value
}

export async function signIn(username: string, password: string) {
  await api<void>('/auth/login', {
    method: 'POST',
    body: new URLSearchParams({ username, password }),
  })
  return refreshSession()
}

export async function signOut() {
  await api<void>('/auth/logout', { method: 'POST' })
  user.value = null
}
