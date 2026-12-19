import { useEffect, useMemo, useState } from 'react'
import { api, type Question, type Questionnaire } from '../api'
import { StatusBadge } from '../components/StatusBadge'

type Props = {
  questionnaire: Questionnaire
  onRemap: () => void
}

type Filter = 'all' | 'unanswered'

export function QuestionsView({ questionnaire, onRemap }: Props) {
  const [questions, setQuestions] = useState<Question[] | null>(null)
  const [filter, setFilter] = useState<Filter>('all')
  const [error, setError] = useState<string | null>(null)
  const [downloading, setDownloading] = useState(false)

  useEffect(() => {
    api.questions(questionnaire.id).then(setQuestions).catch((e: Error) => setError(e.message))
  }, [questionnaire.id])

  const answered = questions?.filter((q) => q.answer).length ?? 0
  const total = questions?.length ?? 0
  const visible = useMemo(
    () => (filter === 'all' ? questions : questions?.filter((q) => !q.answer)) ?? [],
    [questions, filter],
  )

  function replace(updated: Question) {
    setQuestions((prev) => prev?.map((q) => (q.id === updated.id ? updated : q)) ?? null)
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
      ? `Chọn lại cột sẽ đọc lại câu hỏi từ đầu và XOÁ ${answered} câu trả lời đã nhập. Tiếp tục?`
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
            câu đã trả lời
          </div>
          <div className="progress">
            <div style={{ width: total ? `${(answered / total) * 100}%` : 0 }} />
          </div>
          <p className="muted small">
            Sheet <strong>{questionnaire.sheetName}</strong> · câu hỏi ở cột {questionnaire.questionColumn} · trả lời
            ghi vào cột {questionnaire.answerColumn}
          </p>
        </div>
        <div className="summary-actions">
          <button type="button" onClick={remap}>
            Chọn lại cột
          </button>
          <button type="button" className="primary" onClick={download} disabled={downloading || !questions}>
            {downloading ? 'Đang tạo file…' : 'Tải file Excel đã điền'}
          </button>
        </div>
      </section>

      {error && <p className="error">{error}</p>}

      <section className="panel">
        <div className="toolbar">
          <div className="segmented">
            <button type="button" className={filter === 'all' ? 'active' : ''} onClick={() => setFilter('all')}>
              Tất cả ({total})
            </button>
            <button
              type="button"
              className={filter === 'unanswered' ? 'active' : ''}
              onClick={() => setFilter('unanswered')}
            >
              Chưa trả lời ({total - answered})
            </button>
          </div>
          <span className="muted small">Câu trả lời tự lưu khi bạn rời khỏi ô.</span>
        </div>

        {!questions && !error && <p className="muted pad">Đang tải…</p>}
        {questions && visible.length === 0 && (
          <p className="muted pad">{filter === 'unanswered' ? 'Đã trả lời hết.' : 'Không tìm thấy câu hỏi nào.'}</p>
        )}

        <ol className="questions">
          {visible.map((q) => (
            <QuestionRow key={q.id} questionnaireId={questionnaire.id} question={q} onSaved={replace} />
          ))}
        </ol>
      </section>
    </>
  )
}

type RowProps = {
  questionnaireId: number
  question: Question
  onSaved: (q: Question) => void
}

function QuestionRow({ questionnaireId, question, onSaved }: RowProps) {
  const [value, setValue] = useState(question.answer ?? '')
  const [state, setState] = useState<'idle' | 'saving' | 'saved' | 'error'>('idle')
  const [error, setError] = useState<string | null>(null)

  async function save() {
    if (value.trim() === (question.answer ?? '')) return
    setState('saving')
    setError(null)
    try {
      const updated = await api.answer(questionnaireId, question.id, value)
      setValue(updated.answer ?? '')
      onSaved(updated)
      setState('saved')
    } catch (e) {
      setState('error')
      setError(e instanceof Error ? e.message : 'Không lưu được.')
    }
  }

  return (
    <li className="question">
      <div className="question-head">
        <span className="location" title="Ô sẽ được ghi câu trả lời">
          {question.location}
        </span>
        <StatusBadge status={question.status} />
        <span className={`save-state ${state}`}>
          {state === 'saving' && 'Đang lưu…'}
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
        placeholder="Nhập câu trả lời…"
        rows={2}
        maxLength={10_000}
        aria-label={`Câu trả lời cho ${question.location}`}
      />
    </li>
  )
}
