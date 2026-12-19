import { useEffect, useState } from 'react'
import './App.css'

type Status = 'checking' | 'up' | 'down'

type Service = {
  name: string
  url: string
}

const SERVICES: Service[] = [
  { name: 'API (Spring Boot)', url: '/api/health' },
  { name: 'Doc service (FastAPI)', url: '/ai/health' },
]

async function check(url: string): Promise<Status> {
  try {
    const res = await fetch(url)
    return res.ok ? 'up' : 'down'
  } catch {
    return 'down'
  }
}

function App() {
  const [statuses, setStatuses] = useState<Record<string, Status>>(
    Object.fromEntries(SERVICES.map((s) => [s.name, 'checking'])),
  )

  useEffect(() => {
    SERVICES.forEach(async (s) => {
      const status = await check(s.url)
      setStatuses((prev) => ({ ...prev, [s.name]: status }))
    })
  }, [])

  return (
    <main className="container">
      <h1>TrustDesk</h1>
      <p className="subtitle">
        Soạn câu trả lời cho bảng câu hỏi bảo mật, có trích dẫn nguồn.
      </p>

      <section className="card">
        <h2>Trạng thái hệ thống</h2>
        <ul>
          {SERVICES.map((s) => (
            <li key={s.name}>
              <span>{s.name}</span>
              <span className={`badge ${statuses[s.name]}`}>
                {statuses[s.name] === 'checking'
                  ? 'Đang kiểm tra'
                  : statuses[s.name] === 'up'
                    ? 'Hoạt động'
                    : 'Không kết nối'}
              </span>
            </li>
          ))}
        </ul>
      </section>
    </main>
  )
}

export default App
