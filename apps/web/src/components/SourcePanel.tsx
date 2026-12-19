import { useEffect, useState } from 'react'
import { api, type Citation, type SourceChunk } from '../api'

type Props = { citation: Citation; onClose: () => void }

/** Mở đoạn nguồn mà trích dẫn trỏ tới, tô sáng câu được trích. */
export function SourcePanel({ citation, onClose }: Props) {
  const [chunk, setChunk] = useState<SourceChunk | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (citation.chunkId == null) return
    api.chunk(citation.chunkId).then(setChunk).catch((e: Error) => setError(e.message))
  }, [citation.chunkId])

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  const pages = citation.pageStart
    ? citation.pageStart === citation.pageEnd || !citation.pageEnd
      ? ` · trang ${citation.pageStart}`
      : ` · trang ${citation.pageStart}–${citation.pageEnd}`
    : ''

  return (
    <div className="overlay" onClick={onClose} role="presentation">
      <aside className="drawer" onClick={(e) => e.stopPropagation()} role="dialog" aria-label="Đoạn nguồn">
        <header>
          <div>
            <strong>{citation.documentTitle}</strong>
            <p className="muted small">
              {citation.heading || '(không có mục)'}
              {pages}
            </p>
          </div>
          <button type="button" className="ghost" onClick={onClose} aria-label="Đóng">
            ✕
          </button>
        </header>

        {citation.chunkId == null && (
          <p className="notice">Tài liệu nguồn đã bị xoá. Câu trích được giữ lại lúc trả lời:</p>
        )}
        {error && <p className="error">{error}</p>}
        {citation.chunkId != null && !chunk && !error && <p className="muted">Đang tải…</p>}

        <div className="source-text">
          {chunk ? <Highlighted text={chunk.text} quote={citation.quote} /> : <mark>{citation.quote}</mark>}
        </div>
      </aside>
    </div>
  )
}

/** Tô sáng câu trích trong đoạn văn (không phân biệt hoa/thường, bỏ qua khác biệt khoảng trắng). */
function Highlighted({ text, quote }: { text: string; quote: string }) {
  const range = findQuote(text, quote)
  if (!range) {
    return (
      <>
        <p className="source-quote">
          <mark>{quote}</mark>
        </p>
        <p>{text}</p>
      </>
    )
  }
  const [start, end] = range
  return (
    <p>
      {text.slice(0, start)}
      <mark>{text.slice(start, end)}</mark>
      {text.slice(end)}
    </p>
  )
}

function findQuote(text: string, quote: string): [number, number] | null {
  const words = quote.trim().replace(/[.;:,]+$/, '').split(/\s+/).filter(Boolean)
  if (words.length === 0) return null
  const escaped = words.map((w) => w.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'))
  const match = new RegExp(escaped.join('\\s+'), 'i').exec(text)
  return match ? [match.index, match.index + match[0].length] : null
}
