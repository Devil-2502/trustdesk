import { useEffect, useState, type FormEvent } from 'react'
import { api, type Member, type Role } from '../api'

const ROLES: { value: Role; label: string; hint: string }[] = [
  { value: 'OWNER', label: 'Chủ sở hữu', hint: 'Toàn quyền, quản lý thành viên' },
  { value: 'REVIEWER', label: 'Người duyệt', hint: 'Duyệt câu trả lời, giao việc' },
  { value: 'ANSWERER', label: 'Người trả lời', hint: 'Soạn và sửa câu trả lời' },
  { value: 'VIEWER', label: 'Chỉ xem', hint: 'Không sửa được gì' },
]

export function TeamPage({ role }: { role: Role | null }) {
  const [members, setMembers] = useState<Member[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [form, setForm] = useState({ email: '', role: 'ANSWERER' as Role, password: '' })
  const [adding, setAdding] = useState(false)
  const isOwner = role === 'OWNER'

  useEffect(() => {
    api.members().then(setMembers).catch((e: Error) => setError(e.message))
  }, [])

  async function add(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setAdding(true)
    try {
      const member = await api.addMember({
        email: form.email,
        role: form.role,
        password: form.password || undefined,
      })
      setMembers((prev) => [...(prev ?? []), member])
      setForm({ email: '', role: 'ANSWERER', password: '' })
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không thêm được.')
    } finally {
      setAdding(false)
    }
  }

  async function changeRole(member: Member, newRole: Role) {
    setError(null)
    try {
      const updated = await api.changeRole(member.userId, newRole)
      setMembers((prev) => prev?.map((m) => (m.userId === updated.userId ? updated : m)) ?? null)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không đổi được vai trò.')
    }
  }

  async function remove(member: Member) {
    if (!window.confirm(`Xoá ${member.email} khỏi công ty? Các câu đang giao cho họ sẽ trở về "chưa giao".`)) return
    setError(null)
    try {
      await api.removeMember(member.userId)
      setMembers((prev) => prev?.filter((m) => m.userId !== member.userId) ?? null)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Không xoá được.')
    }
  }

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Thành viên</h1>
          <p className="muted">Người trả lời soạn câu trả lời, người duyệt chốt trước khi xuất file cho khách.</p>
        </div>
      </div>

      {error && <p className="error">{error}</p>}

      <section className="panel">
        {!members && !error && <p className="muted pad">Đang tải…</p>}
        {members && (
          <table className="table">
            <thead>
              <tr>
                <th>Email</th>
                <th>Vai trò</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {members.map((m) => (
                <tr key={m.userId}>
                  <td>
                    {m.email} {m.you && <span className="badge grey">Bạn</span>}
                  </td>
                  <td>
                    {isOwner ? (
                      <select value={m.role} onChange={(e) => changeRole(m, e.target.value as Role)}>
                        {ROLES.map((r) => (
                          <option key={r.value} value={r.value}>
                            {r.label}
                          </option>
                        ))}
                      </select>
                    ) : (
                      ROLES.find((r) => r.value === m.role)?.label
                    )}
                  </td>
                  <td className="right">
                    {isOwner && !m.you && (
                      <button type="button" className="ghost" onClick={() => remove(m)}>
                        Xoá
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>

      {isOwner && (
        <form className="panel add-member" onSubmit={add}>
          <h2>Thêm thành viên</h2>
          <label>
            Email
            <input
              type="email"
              required
              value={form.email}
              onChange={(e) => setForm({ ...form, email: e.target.value })}
            />
          </label>
          <label>
            Vai trò
            <select value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value as Role })}>
              {ROLES.map((r) => (
                <option key={r.value} value={r.value}>
                  {r.label} – {r.hint}
                </option>
              ))}
            </select>
          </label>
          <label>
            Mật khẩu ban đầu
            <input
              type="password"
              minLength={8}
              maxLength={72}
              autoComplete="new-password"
              value={form.password}
              onChange={(e) => setForm({ ...form, password: e.target.value })}
            />
            <span className="muted small">Chỉ cần khi email chưa có tài khoản TrustDesk.</span>
          </label>
          <div className="claim-actions">
            <button type="submit" className="primary" disabled={adding}>
              {adding ? 'Đang thêm…' : 'Thêm'}
            </button>
          </div>
        </form>
      )}
    </>
  )
}
