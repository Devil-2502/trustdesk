import { useEffect, useMemo, useState } from 'react'
import { ApiError, api, type Citation, type DraftJob, type Question, type Questionnaire, type QuestionStatus, type Usage } from '../api'
import { AnswerTypeBadge, ConfidenceBadge } from '../components/AnswerBadges'
import { SourcePanel } from '../components/SourcePanel'
import { StatusBadge } from '../components/StatusBadge'

type Props = {
  questionnaire: Questionnaire
  onRemap: () => void
}

type Filter = 'all' | 'unanswered' | 'review' | 'approved'

const FILTERS: { key: Filter; label: string; match: (q: Question) => boolean }[] = [
  { key: 'all', label: 'Tất cả', match: () => true },
  { key: 'unanswered', label: 'Chưa trả lời', match: (q) => !q.answer },
  { key: 'review', label: 'Cần xem lại', match: (q) => q.status === 'NEEDS_REVIEW' },
  { key: 'approved', label: 'Đã duyệt', match: (q) => q.status === 'APPROVED' },
]

export function QuestionsView({ questionnaire, onRemap }: Props) {
  const [questions, setQuestions] = useState<Question[] | null>(null)
  const [filter, setFilter] = useState<Filter>('all')
  const [error, setError] = useState<string | null>(null)
  const [downloading, setDownloading] = useState(false)
  const [source, setSource] = useState<Citation | null>(null)
  const [job, setJob] = useState<DraftJob | null>(null)
  const [usage, setUsage] = useState<Usage | null>(null)
  const running = job?.status === 'RUNNING'
  const runningJobId = running ? job.id : null

  useEffect(() => {
    api.questions(questionnaire.id).then(setQuestions).catch((e: Error) => setError(e.message))
    api.usage(questionnaire.id).then(setUsage).catch(() => {})
    // Mở lại trang khi job vẫn đang chạy: tiếp tục hiện tiến độ
    api.latestDraftJob(questionnaire.id).then((latest) => {
      if (latest?.status === 'RUNNING') setJob(latest)
    }).catch(() => {})
  }, [questionnaire.id])

  // Theo dõi job đang chạy qua SSE; mỗi câu xong thì đọc lại danh sách để thấy câu trả lời mới
  useEffect(() => {
    if (runningJobId === null) return
    const controller = new AbortController()
    let processed = -1
    api
      .watchDraftJob(
        runningJobId,
        (progress) => {
          setJob(progress)
          const now = progress.done + progress.skipped + progress.failed + progress.cancelled
          if (now !== processed || progress.status !== 'RUNNING') {
            processed = now
            api.questions(questionnaire.id).then(setQuestions).catch(() => {})
            api.usage(questionnaire.id).then(setUsage).catch(() => {})
          }
        },
        controller.signal,
      )
      .catch((e: Error) => setError(e.message))
    return () => controller.abort()
  }, [runningJobId, questionnaire.id])

  const total = questions?.length ?? 0
  const answered = questions?.filter((q) => q.answer).length ?? 0
  const approved = questions?.filter((q) => q.status === 'APPROVED').length ?? 0
  const visible = useMemo(() => {
    const match = FILTERS.find((f) => f.key === filter)!.match
    return questions?.filter(match) ?? []
  }, [questions, filter])

  function replace(updated: Question) {
    setQuestions((prev) => prev?.map((q) => (q.id === updated.id ? updated : q)) ?? null)
  }

  /** Bản nháp trả về chưa có đủ thông tin hiển thị (vị trí ô...): đọc lại danh sách. */
  async function refresh() {
    setQuestions(await api.questions(questionnaire.id))
    api.usage(questionnaire.id).then(setUsage).catch(() => {})
  }

  /** Soạn chạy nền trên server: đóng tab hay mất mạng thì job vẫn chạy tiếp. */
  async function draftAll() {
    setError(null)
    try {
      setJob(await api.startDraftJob(questionnaire.id))
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không tạo được job.')
    }
  }

  async function cancelJob() {
    if (!job) return
    try {
      setJob(await api.cancelDraftJob(job.id))
      await refresh()
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không dừng được job.')
    }
  }

  async function download() {
    setError(null)
    setDownloading(true)
    try {
      await api.download(questionnaire.id, 'questionnaire-answered.xlsx')
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không tải được file.')
    } finally {
      setDownloading(false)
    }
  }

  function remap() {
    const message = answered
      ? `Chọn lại cột sẽ đọc lại câu hỏi từ đầu và XOÁ ${answered} câu trả lời đã có. Tiếp tục?`
      : 'Chọn lại sheet, cột câu hỏi và cột trả lời?'
    if (window.confirm(message)) onRemap()
  }

  return (
    <>
      <section className="panel summary">
        <div>
          <div className="progress-label">
            <strong>
              {answered}/{total}
            </strong>{' '}
            câu đã có câu trả lời · <strong>{approved}</strong> đã duyệt
          </div>
          <div className="progress stacked">
            <div className="approved" style={{ width: total ? `${(approved / total) * 100}%` : 0 }} />
            <div style={{ width: total ? `${((answered - approved) / total) * 100}%` : 0 }} />
          </div>
          {usage && usage.llmCalls + usage.libraryHits > 0 && (
            <p className="muted small usage">
              AI đã soạn {usage.llmCalls} câu ({(usage.promptTokens + usage.outputTokens).toLocaleString('vi-VN')}{' '}
              token) · {usage.libraryHits} câu lấy từ kho đã duyệt
              {usage.libraryHits > 0 && <strong> · tiết kiệm {Math.round(usage.librarySavings * 100)}% lượt gọi AI</strong>}
            </p>
          )}
          <p className="muted small">
            Sheet <strong>{questionnaire.sheetName}</strong> · câu hỏi ở cột {questionnaire.questionColumn} · trả lời
            ghi vào cột {questionnaire.answerColumn}
          </p>
        </div>
        <div className="summary-actions">
          <button type="button" onClick={remap} disabled={running}>
            Chọn lại cột
          </button>
          {running ? (
            <button type="button" onClick={cancelJob}>
              Dừng ({job.done + job.skipped + job.failed}/{job.total})
            </button>
          ) : (
            <button type="button" onClick={draftAll} disabled={!questions || answered === total}>
              ✨ AI soạn các câu chưa trả lời
            </button>
          )}
          <button type="button" className="primary" onClick={download} disabled={downloading || !questions}>
            {downloading ? 'Đang tạo file…' : 'Tải file Excel'}
          </button>
        </div>
      </section>

      {job && <JobStatus job={job} onClose={() => setJob(null)} />}
      {error && <p className="error">{error}</p>}

      <section className="panel">
        <div className="toolbar">
          <div className="segmented">
            {FILTERS.map((f) => (
              <button
                key={f.key}
                type="button"
                className={filter === f.key ? 'active' : ''}
                onClick={() => setFilter(f.key)}
              >
                {f.label} ({questions?.filter(f.match).length ?? 0})
              </button>
            ))}
          </div>
          <span className="muted small">Câu trả lời tự lưu khi bạn rời khỏi ô.</span>
        </div>

        {!questions && !error && <p className="muted pad">Đang tải…</p>}
        {questions && visible.length === 0 && <p className="muted pad">Không có câu hỏi nào trong mục này.</p>}

        <ol className="questions">
          {visible.map((q) => (
            <QuestionRow
              key={`${q.id}-${q.answeredBy}-${q.status}-${q.answer ?? ''}`}
              questionnaireId={questionnaire.id}
              question={q}
              busy={running}
              onSaved={replace}
              onConflict={refresh}
              onDrafted={refresh}
              onOpenSource={setSource}
            />
          ))}
        </ol>
      </section>

      {source && <SourcePanel citation={source} onClose={() => setSource(null)} />}
    </>
  )
}

type RowProps = {
  questionnaireId: number
  question: Question
  busy: boolean
  onSaved: (q: Question) => void
  onConflict: () => Promise<void>
  onDrafted: () => Promise<void>
  onOpenSource: (c: Citation) => void
}

/** Tiến độ job chạy nền; xong thì tóm tắt kết quả. */
function JobStatus({ job, onClose }: { job: DraftJob; onClose: () => void }) {
  const processed = job.done + job.skipped + job.failed + job.cancelled
  const percent = job.total ? Math.round((processed / job.total) * 100) : 100
  const waitingRetry = job.status === 'RUNNING' && job.lastError && job.pending > 0
  return (
    <section className="panel job-status" aria-live="polite">
      {job.status === 'RUNNING' ? (
        <>
          <div className="progress-label">
            AI đang soạn <strong>{processed}/{job.total}</strong> câu ({percent}%) · chạy trên server, có thể đóng
            trang
          </div>
          <div className="progress">
            <div style={{ width: `${percent}%` }} />
          </div>
          {waitingRetry && <p className="muted small">Đang chờ thử lại sau lỗi tạm thời: {job.lastError}</p>}
        </>
      ) : (
        <div className="job-summary">
          <span>
            {job.status === 'CANCELLED' ? 'Đã dừng' : 'Xong'}: <strong>{job.llmCalls}</strong> câu AI soạn ·{' '}
            <strong>{job.libraryHits}</strong> câu lấy từ kho đã duyệt
            {job.skipped > 0 && <> · {job.skipped} câu bỏ qua (đã có người trả lời)</>}
            {job.failed > 0 && <strong className="error-text"> · {job.failed} câu lỗi</strong>}
            {job.cancelled > 0 && <> · {job.cancelled} câu chưa soạn</>}
          </span>
          <button type="button" className="link" onClick={onClose}>
            Ẩn
          </button>
          {job.failed > 0 && job.lastError && <p className="muted small">Lỗi gần nhất: {job.lastError}</p>}
        </div>
      )}
    </section>
  )
}

function QuestionRow({ questionnaireId, question, busy, onSaved, onConflict, onDrafted, onOpenSource }: RowProps) {
  const [value, setValue] = useState(question.answer ?? '')
  const [state, setState] = useState<'idle' | 'saving' | 'saved' | 'drafting' | 'error'>('idle')
  const [error, setError] = useState<string | null>(null)
  const approved = question.status === 'APPROVED'

  async function run(action: () => Promise<void>, pending: 'saving' | 'drafting') {
    setState(pending)
    setError(null)
    try {
      await action()
      setState('saved')
    } catch (e) {
      setState('error')
      if (e instanceof ApiError && e.status === 409 && e.message.includes('someone else')) {
        setError('Người khác vừa sửa câu này. Đã tải lại bản mới nhất.')
        await onConflict()
        return
      }
      setError(e instanceof Error ? e.message : 'Có lỗi xảy ra.')
    }
  }

  function save() {
    if (value.trim() === (question.answer ?? '')) return
    run(async () => onSaved(await api.answer(questionnaireId, question.id, value, question.version)), 'saving')
  }

  function draft() {
    if (question.answer && !window.confirm('Thay câu trả lời hiện tại bằng bản AI soạn mới?')) return
    run(async () => {
      await api.draft(questionnaireId, question.id)
      await onDrafted()
    }, 'drafting')
  }

  function setStatus(status: QuestionStatus) {
    run(async () => onSaved(await api.setStatus(questionnaireId, question.id, status, question.version)), 'saving')
  }

  return (
    <li className={`question${approved ? ' approved' : ''}`}>
      <div className="question-head">
        <span className="location" title="Ô sẽ được ghi câu trả lời">
          {question.location}
        </span>
        <StatusBadge status={question.status} />
        <AnswerTypeBadge type={question.answerType} />
        <ConfidenceBadge confidence={question.confidence} />
        {question.answeredBy === 'HUMAN' && <span className="badge outline grey">Sửa tay</span>}
        {question.answeredBy === 'LIBRARY' && (
          <span className="badge outline blue" title="Lấy từ câu trả lời đã duyệt trước đây, không gọi AI">
            Từ kho đã duyệt
          </span>
        )}
        <span className={`save-state ${state}`}>
          {state === 'saving' && 'Đang lưu…'}
          {state === 'drafting' && 'AI đang soạn…'}
          {state === 'saved' && 'Đã lưu'}
          {state === 'error' && error}
        </span>
      </div>

      <p className="question-text">{question.text}</p>

      <textarea
        value={value}
        onChange={(e) => {
          setValue(e.target.value)
          if (state !== 'saving') setState('idle')
        }}
        onBlur={save}
        placeholder="Nhập câu trả lời, hoặc để AI soạn…"
        rows={2}
        maxLength={10_000}
        disabled={approved || state === 'drafting'}
        aria-label={`Câu trả lời cho ${question.location}`}
      />

      {question.warnings.length > 0 && (
        <ul className="warnings">
          {question.warnings.map((w) => (
            <li key={w}>{w}</li>
          ))}
        </ul>
      )}

      {question.citations.length > 0 && (
        <div className="citations">
          {question.citations.map((c, i) => (
            <button key={i} type="button" className="citation" onClick={() => onOpenSource(c)}>
              <span className="citation-source">
                [{i + 1}] {c.documentTitle}
                {c.heading && c.heading !== c.documentTitle ? ` › ${c.heading.split(' > ').slice(1).join(' › ')}` : ''}
              </span>
              <span className="citation-quote">“{c.quote}”</span>
            </button>
          ))}
        </div>
      )}

      <div className="question-actions">
        {approved ? (
          <button type="button" onClick={() => setStatus('DRAFT')} disabled={busy}>
            Mở lại để sửa
          </button>
        ) : (
          <>
            <button type="button" onClick={draft} disabled={busy || state === 'drafting'}>
              ✨ {question.answer ? 'AI soạn lại' : 'AI soạn'}
            </button>
            {question.answer && (
              <button type="button" className="approve" onClick={() => setStatus('APPROVED')} disabled={busy}>
                ✓ Duyệt
              </button>
            )}
          </>
        )}
      </div>
    </li>
  )
}
