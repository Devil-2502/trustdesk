import { useEffect, useState, type FormEvent } from 'react'
import { api, type DemoStatus } from '../api'

type Props = { onToken: (token: string) => void }

export function LoginPage({ onToken }: Props) {
  const [mode, setMode] = useState<'login' | 'register'>('login')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [tenantName, setTenantName] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [demo, setDemo] = useState<DemoStatus | null>(null)

  // Máy chủ demo công khai bật nút "Thử demo"; máy dev thì không hiện gì.
  // Dữ liệu mẫu đang nạp thì hỏi lại mỗi 10 giây, sẵn sàng là nút tự bật.
  useEffect(() => {
    let timer: number | undefined
    const check = () =>
      api
        .demoStatus()
        .then((status) => {
          setDemo(status)
          if (status.enabled && !status.ready) timer = window.setTimeout(check, 10_000)
        })
        .catch(() => {})
    check()
    return () => window.clearTimeout(timer)
  }, [])

  async function tryDemo() {
    setError(null)
    setBusy(true)
    try {
      onToken(await api.startDemo())
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không mở được bản demo.')
    } finally {
      setBusy(false)
    }
  }

  async function submit(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setBusy(true)
    try {
      const token =
        mode === 'login'
          ? await api.login(email, password)
          : await api.register(email, password, tenantName)
      onToken(token)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Có lỗi xảy ra.')
    } finally {
      setBusy(false)
    }
  }

  function switchMode(next: 'login' | 'register') {
    setMode(next)
    setError(null)
  }

  return (
    <div className="auth">
      <div className="auth-brand">
        <span className="logo">TD</span>
        <h1>TrustDesk</h1>
        <p>Trả lời bảng câu hỏi bảo mật nhanh hơn, vẫn giữ nguyên file Excel của khách hàng.</p>
        {demo?.enabled && (
          <div className="demo-cta">
            <button type="button" className="primary" onClick={tryDemo} disabled={busy || !demo.ready}>
              Thử bản demo, không cần đăng ký
            </button>
            <p className="muted small">
              {demo.ready
                ? 'Một công ty mẫu của riêng bạn, có sẵn policy và bảng hỏi, tự xoá sau 24 giờ.'
                : demo.message?.startsWith('The demo data could not')
                  ? 'Chưa chuẩn bị được dữ liệu demo, máy chủ sẽ tự thử lại sau.'
                  : 'Dữ liệu demo đang được chuẩn bị (vài phút), nút sẽ tự bật khi xong.'}
            </p>
          </div>
        )}
      </div>

      <form className="panel auth-form" onSubmit={submit}>
        <div className="tabs" role="tablist">
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'login'}
            className={mode === 'login' ? 'active' : ''}
            onClick={() => switchMode('login')}
          >
            Đăng nhập
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'register'}
            className={mode === 'register' ? 'active' : ''}
            onClick={() => switchMode('register')}
          >
            Tạo tài khoản
          </button>
        </div>

        {mode === 'register' && (
          <label>
            Tên công ty
            <input
              value={tenantName}
              onChange={(e) => setTenantName(e.target.value)}
              placeholder="Acme Software"
              required
              maxLength={255}
            />
          </label>
        )}
        <label>
          Email
          <input
            type="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            autoComplete="email"
            required
          />
        </label>
        <label>
          Mật khẩu
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
            minLength={mode === 'register' ? 8 : undefined}
            maxLength={72}
            required
          />
        </label>

        {error && <p className="error">{error}</p>}

        <button className="primary" type="submit" disabled={busy}>
          {busy ? 'Đang xử lý…' : mode === 'login' ? 'Đăng nhập' : 'Tạo tài khoản'}
        </button>
      </form>
    </div>
  )
}
