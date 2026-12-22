import { useCallback, useEffect, useState, type ReactNode } from 'react'
import './App.css'
import { api, getToken, setToken, setUnauthorizedHandler, type Me } from './api'
import { LoginPage } from './pages/LoginPage'
import { ListPage } from './pages/ListPage'
import { QuestionnairePage } from './pages/QuestionnairePage'
import { StatusPage } from './pages/StatusPage'
import { DocumentsPage } from './pages/DocumentsPage'
import { ClaimsPage } from './pages/ClaimsPage'
import { ReviewQueuePage } from './pages/ReviewQueuePage'
import { TeamPage } from './pages/TeamPage'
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
      nav={
        <nav className="nav">
          <a href="#/" className={route.page === 'list' || route.page === 'questionnaire' ? 'active' : ''}>
            Bảng câu hỏi
          </a>
          <a href="#/review" className={route.page === 'review' ? 'active' : ''}>
            Review
          </a>
          <a href="#/documents" className={route.page === 'documents' ? 'active' : ''}>
            Tài liệu
          </a>
          <a href="#/claims" className={route.page === 'claims' ? 'active' : ''}>
            Chứng nhận
          </a>
          <a href="#/team" className={route.page === 'team' ? 'active' : ''}>
            Thành viên
          </a>
        </nav>
      }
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
      {me?.demo && <DemoBanner expiresAt={me.demoExpiresAt} />}
      {route.page === 'questionnaire' ? (
        <QuestionnairePage key={route.id} id={route.id} />
      ) : route.page === 'documents' ? (
        <DocumentsPage />
      ) : route.page === 'claims' ? (
        <ClaimsPage />
      ) : route.page === 'review' ? (
        <ReviewQueuePage role={me?.role ?? null} />
      ) : route.page === 'team' ? (
        <TeamPage role={me?.role ?? null} />
      ) : (
        <ListPage />
      )}
    </Shell>
  )
}

/** Nhắc rằng đây là dữ liệu mẫu và gợi ý việc nên thử trước. */
function DemoBanner({ expiresAt }: { expiresAt: string | null }) {
  const until = expiresAt
    ? new Date(expiresAt).toLocaleString('vi-VN', { hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit' })
    : null
  return (
    <div className="demo-banner">
      <strong>Bản demo</strong> · Công ty mẫu Acme Software của riêng bạn{until && <>, tự xoá lúc {until}</>}. Thử mở
      bảng hỏi <em>Globex supplier security assessment</em> và bấm <em>AI soạn các câu chưa trả lời</em>: phần lớn câu
      được lấy từ kho câu trả lời đã duyệt, chỉ vài câu mới phải gọi AI.
    </div>
  )
}

function Shell({ children, right, nav }: { children: ReactNode; right?: ReactNode; nav?: ReactNode }) {
  return (
    <div className="shell">
      <header className="topbar">
        <a className="brand" href="#/">
          <span className="logo">TD</span> TrustDesk
        </a>
        {nav}
        <div className="topbar-right">{right}</div>
      </header>
      <main className="content">{children}</main>
    </div>
  )
}

export default App
