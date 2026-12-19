import { useEffect, useState } from 'react'
import { api, type Questionnaire, type SheetPreview } from '../api'

type Props = {
  questionnaire: Questionnaire
  onMapped: (questionCount: number) => void
  onCancel?: () => void
}

/**
 * Cho người dùng nhìn vài dòng đầu của file và chỉ ra: câu hỏi ở cột nào, trả lời ghi vào cột nào,
 * câu hỏi đầu tiên ở dòng mấy. Bấm tiêu đề cột để chọn cột, bấm số dòng để chọn dòng bắt đầu.
 */
export function MappingView({ questionnaire, onMapped, onCancel }: Props) {
  const [preview, setPreview] = useState<SheetPreview | null>(null)
  const [sheet, setSheet] = useState<string | undefined>(questionnaire.sheetName ?? undefined)
  const [questionColumn, setQuestionColumn] = useState(questionnaire.questionColumn ?? '')
  const [answerColumn, setAnswerColumn] = useState(questionnaire.answerColumn ?? '')
  const [startRow, setStartRow] = useState(questionnaire.startRow ?? 2)
  const [picking, setPicking] = useState<'question' | 'answer'>('question')
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    let cancelled = false
    api
      .preview(questionnaire.id, sheet)
      .then((p) => {
        if (cancelled) return
        setPreview(p)
        setError(null)
        // Lần đầu (chưa từng map): đoán sẵn để người dùng chỉ cần kiểm tra lại
        if (!questionnaire.questionColumn) {
          const guess = guessMapping(p)
          if (guess) {
            setQuestionColumn(guess.questionColumn)
            setAnswerColumn(guess.answerColumn)
            setStartRow(guess.startRow)
          }
        }
      })
      .catch((e: Error) => !cancelled && setError(e.message))
    return () => {
      cancelled = true
    }
  }, [questionnaire.id, questionnaire.questionColumn, sheet])

  function pickColumn(column: string) {
    if (picking === 'question') {
      setQuestionColumn(column)
      setPicking('answer')
    } else {
      setAnswerColumn(column)
      setPicking('question')
    }
  }

  async function save() {
    if (!preview) return
    setError(null)
    if (!questionColumn || !answerColumn) {
      setError('Hãy chọn cả cột câu hỏi và cột trả lời.')
      return
    }
    if (questionColumn === answerColumn) {
      setError('Cột câu hỏi và cột trả lời phải khác nhau.')
      return
    }
    setSaving(true)
    try {
      const res = await api.map(questionnaire.id, {
        sheetName: preview.sheet,
        questionColumn,
        answerColumn,
        startRow,
      })
      onMapped(res.questionCount)
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không lưu được.')
    } finally {
      setSaving(false)
    }
  }

  return (
    <section className="panel">
      <div className="mapping-bar">
        <label>
          Sheet
          <select value={preview?.sheet ?? ''} onChange={(e) => setSheet(e.target.value)} disabled={!preview}>
            {preview?.sheets.map((s) => (
              <option key={s} value={s}>
                {s}
              </option>
            ))}
          </select>
        </label>
        <label>
          Cột câu hỏi
          <select
            className="pick-question"
            value={questionColumn}
            onChange={(e) => setQuestionColumn(e.target.value)}
          >
            <option value="">–</option>
            {preview?.columns.map((c) => (
              <option key={c}>{c}</option>
            ))}
          </select>
        </label>
        <label>
          Cột trả lời
          <select className="pick-answer" value={answerColumn} onChange={(e) => setAnswerColumn(e.target.value)}>
            <option value="">–</option>
            {preview?.columns.map((c) => (
              <option key={c}>{c}</option>
            ))}
          </select>
        </label>
        <label>
          Câu hỏi bắt đầu từ dòng
          <input
            type="number"
            min={1}
            value={startRow}
            onChange={(e) => setStartRow(Math.max(1, Number(e.target.value) || 1))}
          />
        </label>
        <div className="mapping-actions">
          {onCancel && (
            <button type="button" onClick={onCancel}>
              Huỷ
            </button>
          )}
          <button type="button" className="primary" onClick={save} disabled={saving || !preview}>
            {saving ? 'Đang đọc câu hỏi…' : 'Lưu và đọc câu hỏi'}
          </button>
        </div>
      </div>

      <p className="hint">
        Bấm vào chữ cái trên đầu cột để chọn{' '}
        <strong className={picking === 'question' ? 'tone-question' : 'tone-answer'}>
          {picking === 'question' ? 'cột câu hỏi' : 'cột trả lời'}
        </strong>
        , bấm vào số dòng để chọn dòng bắt đầu. Các dòng trống hoặc tiêu đề nhóm (ô gộp) sẽ tự được bỏ qua.
      </p>

      {error && <p className="error">{error}</p>}
      {!preview && !error && <p className="muted pad">Đang đọc file…</p>}

      {preview && (
        <div className="sheet-scroll">
          <table className="sheet">
            <thead>
              <tr>
                <th className="corner" />
                {preview.columns.map((c) => (
                  <th
                    key={c}
                    className={columnClass(c, questionColumn, answerColumn)}
                    onClick={() => pickColumn(c)}
                    title="Bấm để chọn cột"
                  >
                    {c}
                    {c === questionColumn && <small>Câu hỏi</small>}
                    {c === answerColumn && <small>Trả lời</small>}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {preview.rows.map((row) => (
                <tr key={row.rowNumber} className={row.rowNumber < startRow ? 'before-start' : ''}>
                  <th className="row-number" onClick={() => setStartRow(row.rowNumber)} title="Bắt đầu từ dòng này">
                    {row.rowNumber}
                  </th>
                  {row.cells.map((cell, i) => (
                    <td key={i} className={columnClass(preview.columns[i], questionColumn, answerColumn)}>
                      {cell}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}

function columnClass(column: string, questionColumn: string, answerColumn: string) {
  if (column === questionColumn) return 'col-question'
  if (column === answerColumn) return 'col-answer'
  return ''
}

/**
 * Đoán cột câu hỏi là cột có nhiều ô kết thúc bằng "?" nhất (hoà thì lấy cột chữ dài hơn),
 * cột trả lời là cột ngay bên phải, dòng bắt đầu là dòng đầu tiên có dấu "?" ở cột đó.
 */
function guessMapping(preview: SheetPreview) {
  let best = -1
  let bestScore = 0
  preview.columns.forEach((_, i) => {
    let questions = 0
    let length = 0
    for (const row of preview.rows) {
      const cell = (row.cells[i] ?? '').trim()
      if (cell.endsWith('?')) questions++
      length += cell.length
    }
    const score = questions * 10_000 + length
    if (questions > 0 && score > bestScore) {
      best = i
      bestScore = score
    }
  })
  if (best < 0) return null

  const firstQuestion = preview.rows.find((r) => (r.cells[best] ?? '').trim().endsWith('?'))
  const answer = preview.columns[best + 1]
  return {
    questionColumn: preview.columns[best],
    answerColumn: answer ?? '',
    startRow: firstQuestion?.rowNumber ?? 1,
  }
}
