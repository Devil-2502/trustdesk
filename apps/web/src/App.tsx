import { useCallback, useEffect, useState, type ReactNode } from 'react'
import './App.css'
import { api, getToken, setToken, setUnauthorizedHandler, type Me } from './api'
import { LoginPage } from './pages/LoginPage'
import { ListPage } from './pages/ListPage'
import { QuestionnairePage } from './pages/QuestionnairePage'
import { StatusPage } from './pages/StatusPage'
import { navigate, useRoute } from './router'

function App() {
  const route = useRoute()
  const [token, setTokenState] = useState(getToken)
  const [me, setMe] = useState<Me | null>(null)

  const logout = useCallback(() => {
    setToken(null)
    setTokenState(null)
    setMe(null)
  }, [])

  // Token hết hạn (API trả 401) thì quay về trang đăng nhập
  useEffect(() => setUnauthorizedHandler(logout), [logout])

  useEffect(() => {
    if (token) api.me().then(setMe).catch(() => {})
  }, [token])

  function signedIn(newToken: string) {
    setToken(newToken)
    setTokenState(newToken)
    navigate('/')
  }

  if (route.page === 'status') {
    return (
      <Shell>
        <StatusPage />
      </Shell>
    )
  }

  if (!token) return <LoginPage onToken={signedIn} />

  return (
    <Shell
      right={
        <>
          {me && (
            <span className="who">
              <strong>{me.tenantName}</strong>
              <span>{me.email}</span>
            </span>
          )}
          <button type="button" className="ghost" onClick={logout}>
            Đăng xuất
          </button>
        </>
      }
    >
      {route.page === 'questionnaire' ? <QuestionnairePage key={route.id} id={route.id} /> : <ListPage />}
    </Shell>
  )
}

function Shell({ children, right }: { children: ReactNode; right?: ReactNode }) {
  return (
    <div className="shell">
      <header className="topbar">
        <a className="brand" href="#/">
          <span className="logo">TD</span> TrustDesk
        </a>
        <div className="topbar-right">{right}</div>
      </header>
      <main className="content">{children}</main>
    </div>
  )
}

export default App
