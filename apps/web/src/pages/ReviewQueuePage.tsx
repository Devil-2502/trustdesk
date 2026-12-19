import { useCallback, useEffect, useState } from 'react'
import { api, type Member, type QuestionStatus, type ReviewPage, type Role } from '../api'
import { ConfidenceBadge } from '../components/AnswerBadges'
import { StatusBadge } from '../components/StatusBadge'

const VIEWS: { key: string; label: string; statuses: QuestionStatus[] }[] = [
  { key: 'review', label: 'Cần xem lại', statuses: ['NEEDS_REVIEW'] },
  { key: 'draft', label: 'Bản nháp', statuses: ['DRAFT'] },
  { key: 'empty', label: 'Chưa trả lời', statuses: ['EMPTY'] },
  { key: 'open', label: 'Mọi câu chưa duyệt', statuses: ['EMPTY', 'DRAFT', 'NEEDS_REVIEW'] },
  { key: 'approved', label: 'Đã duyệt', statuses: ['APPROVED'] },
]

/** Hàng đợi review: câu hỏi của mọi bảng hỏi, lọc theo trạng thái và người được giao. */
export function ReviewQueuePage({ role }: { role: Role | null }) {
  const [view, setView] = useState('review')
  const [assignee, setAssignee] = useState('all')
  const [page, setPage] = useState(0)
  const [data, setData] = useState<ReviewPage | null>(null)
  const [members, setMembers] = useState<Member[]>([])
  const [error, setError] = useState<string | null>(null)
  const canAssign = role === 'OWNER' || role === 'REVIEWER'

  const load = useCallback(() => {
    const statuses = VIEWS.find((v) => v.key === view)!.statuses
    api
      .review({ statuses, assignee, page })
      .then((d) => {
        setData(d)
        setError(null)
      })
      .catch((e: Error) => setError(e.message))
  }, [view, assignee, page])

  useEffect(() => {
    load()
  }, [load])

  useEffect(() => {
    api.members().then(setMembers).catch(() => {})
  }, [])

  async function assign(questionId: number, version: number, value: string) {
    try {
      await api.assign(questionId, value ? Number(value) : null, version)
      load()
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không giao được.')
    }
  }

  const emailOf = (id: number | null) => members.find((m) => m.userId === id)?.email ?? '—'
  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Review</h1>
          <p className="muted">Câu hỏi của mọi bảng hỏi ở một chỗ: lọc, giao cho người trả lời, mở ra để duyệt.</p>
        </div>
      </div>

      <section className="panel">
        <div className="toolbar">
          <div className="segmented">
            {VIEWS.map((v) => (
              <button
                key={v.key}
                type="button"
                className={view === v.key ? 'active' : ''}
                onClick={() => {
                  setView(v.key)
                  setPage(0)
                }}
              >
                {v.label}
              </button>
            ))}
          </div>
          <label className="inline">
            Người được giao
            <select
              value={assignee}
              onChange={(e) => {
                setAssignee(e.target.value)
                setPage(0)
              }}
            >
              <option value="all">Tất cả</option>
              <option value="me">Của tôi</option>
              <option value="unassigned">Chưa giao</option>
              {members
                .filter((m) => !m.you && m.role !== 'VIEWER')
                .map((m) => (
                  <option key={m.userId} value={m.userId}>
                    {m.email}
                  </option>
                ))}
            </select>
          </label>
        </div>

        {error && <p className="error pad-x">{error}</p>}
        {!data && !error && <p className="muted pad">Đang tải…</p>}
        {data && data.items.length === 0 && <p className="muted pad">Không có câu hỏi nào khớp bộ lọc. 🎉</p>}

        {data && data.items.length > 0 && (
          <table className="table review">
            <thead>
              <tr>
                <th>Câu hỏi</th>
                <th>Trạng thái</th>
                <th>Người được giao</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((item) => (
                <tr key={item.questionId}>
                  <td>
                    <a href={`#/questionnaires/${item.questionnaireId}`} className="muted small">
                      {item.questionnaireName} · {item.location}
                    </a>
                    <div className="review-question">{item.text}</div>
                    {item.answer && <div className="review-answer">{item.answer}</div>}
                  </td>
                  <td>
                    <div className="badges">
                      <StatusBadge status={item.status} />
                      <ConfidenceBadge confidence={item.confidence} />
                      {item.warningCount > 0 && (
                        <span className="badge amber" title="Số cảnh báo cần xem">
                          ⚠ {item.warningCount}
                        </span>
                      )}
                    </div>
                  </td>
                  <td>
                    {canAssign ? (
                      <select
                        value={item.assigneeId ?? ''}
                        onChange={(e) => assign(item.questionId, item.version, e.target.value)}
                        aria-label={`Giao câu ${item.location}`}
                      >
                        <option value="">Chưa giao</option>
                        {members
                          .filter((m) => m.role !== 'VIEWER')
                          .map((m) => (
                            <option key={m.userId} value={m.userId}>
                              {m.you ? `${m.email} (tôi)` : m.email}
                            </option>
                          ))}
                      </select>
                    ) : (
                      <span className="muted small">{emailOf(item.assigneeId)}</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}

        {data && data.total > data.size && (
          <div className="pager">
            <button type="button" onClick={() => setPage(page - 1)} disabled={page === 0}>
              ← Trước
            </button>
            <span className="muted small">
              Trang {page + 1}/{pages} · {data.total} câu
            </span>
            <button type="button" onClick={() => setPage(page + 1)} disabled={page + 1 >= pages}>
              Sau →
            </button>
          </div>
        )}
      </section>
    </>
  )
}
