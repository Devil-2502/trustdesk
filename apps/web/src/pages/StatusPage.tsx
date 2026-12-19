import { useEffect, useState } from 'react'

type Status = 'checking' | 'up' | 'down'

const SERVICES = [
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

const LABEL: Record<Status, [string, string]> = {
  checking: ['Đang kiểm tra', 'grey'],
  up: ['Hoạt động', 'green'],
  down: ['Không kết nối', 'red'],
}

/** Trang kiểm tra nhanh các service, không cần đăng nhập: #/status */
export function StatusPage() {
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
    <>
      <div className="page-head">
        <h1>Trạng thái hệ thống</h1>
      </div>
      <section className="panel">
        <table className="table">
          <tbody>
            {SERVICES.map((s) => {
              const [label, tone] = LABEL[statuses[s.name]]
              return (
                <tr key={s.name}>
                  <td>{s.name}</td>
                  <td className="right">
                    <span className={`badge ${tone}`}>{label}</span>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </section>
    </>
  )
}
