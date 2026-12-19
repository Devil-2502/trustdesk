import { useEffect, useState } from 'react'

// Router tối giản dựa trên hash (#/...), đủ cho vài trang và không cần cấu hình thêm cho nginx.

export type Route =
  | { page: 'list' }
  | { page: 'questionnaire'; id: number }
  | { page: 'status' }
  | { page: 'documents' }
  | { page: 'claims' }
  | { page: 'review' }
  | { page: 'team' }

export function parseRoute(hash: string): Route {
  const path = hash.replace(/^#/, '') || '/'
  const match = /^\/questionnaires\/(\d+)$/.exec(path)
  if (match) return { page: 'questionnaire', id: Number(match[1]) }
  if (path === '/status') return { page: 'status' }
  if (path === '/documents') return { page: 'documents' }
  if (path === '/claims') return { page: 'claims' }
  if (path === '/review') return { page: 'review' }
  if (path === '/team') return { page: 'team' }
  return { page: 'list' }
}

export function navigate(path: string) {
  window.location.hash = path
}

export function useRoute(): Route {
  const [route, setRoute] = useState(() => parseRoute(window.location.hash))
  useEffect(() => {
    const update = () => setRoute(parseRoute(window.location.hash))
    window.addEventListener('hashchange', update)
    return () => window.removeEventListener('hashchange', update)
  }, [])
  return route
}
