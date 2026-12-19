import { useEffect, useRef, useState, type DragEvent } from 'react'
import { api, type KnowledgeDocument } from '../api'

const ACCEPT = '.pdf,.docx,.md,.markdown,.txt'
const MAX_BYTES = 10 * 1024 * 1024

/** Kho kiến thức: các policy mà AI được phép dùng để trả lời. */
export function DocumentsPage() {
  const [documents, setDocuments] = useState<KnowledgeDocument[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [uploading, setUploading] = useState<string | null>(null)
  const [dragging, setDragging] = useState(false)
  const input = useRef<HTMLInputElement>(null)

  useEffect(() => {
    api.documents().then(setDocuments).catch((e: Error) => setError(e.message))
  }, [])

  async function upload(files: FileList | null) {
    if (!files || files.length === 0) return
    setError(null)
    for (const file of Array.from(files)) {
      if (file.size > MAX_BYTES) {
        setError(`${file.name}: file quá lớn (tối đa 10 MB).`)
        continue
      }
      setUploading(file.name)
      try {
        const created = await api.uploadDocument(file)
        setDocuments((prev) => [created, ...(prev ?? [])])
      } catch (e) {
        setError(`${file.name}: ${e instanceof Error ? e.message : 'upload thất bại.'}`)
      }
    }
    setUploading(null)
  }

  async function remove(doc: KnowledgeDocument) {
    if (!window.confirm(`Xoá "${doc.title}"? Các câu trả lời đã trích dẫn tài liệu này vẫn giữ câu trích.`)) return
    try {
      await api.deleteDocument(doc.id)
      setDocuments((prev) => prev?.filter((d) => d.id !== doc.id) ?? null)
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không xoá được.')
    }
  }

  function onDrop(e: DragEvent) {
    e.preventDefault()
    setDragging(false)
    upload(e.dataTransfer.files)
  }

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Tài liệu</h1>
          <p className="muted">Policy và tài liệu mà AI được dùng làm nguồn. AI chỉ trả lời từ những gì có ở đây.</p>
        </div>
      </div>

      <div
        className={`dropzone${dragging ? ' dragging' : ''}`}
        onDragOver={(e) => {
          e.preventDefault()
          setDragging(true)
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={onDrop}
        onClick={() => input.current?.click()}
        role="button"
        tabIndex={0}
        onKeyDown={(e) => (e.key === 'Enter' || e.key === ' ') && input.current?.click()}
      >
        <input ref={input} type="file" accept={ACCEPT} multiple hidden onChange={(e) => upload(e.target.files)} />
        <strong>{uploading ? `Đang xử lý ${uploading}…` : 'Kéo thả policy vào đây'}</strong>
        <span className="muted">PDF, DOCX, Markdown hoặc TXT · nhiều file cùng lúc · tối đa 10 MB mỗi file</span>
      </div>

      {error && <p className="error">{error}</p>}

      <section className="panel">
        {documents === null && !error && <p className="muted pad">Đang tải…</p>}
        {documents?.length === 0 && (
          <p className="muted pad">Chưa có tài liệu nào. Thử upload các policy mẫu trong samples/policies.</p>
        )}
        {documents && documents.length > 0 && (
          <table className="table">
            <thead>
              <tr>
                <th>Tài liệu</th>
                <th>Đoạn</th>
                <th>Tìm kiếm</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {documents.map((d) => (
                <tr key={d.id}>
                  <td>
                    <strong>{d.title}</strong>
                    <div className="muted small">{d.originalFilename}</div>
                  </td>
                  <td>{d.chunkCount}</td>
                  <td>
                    {d.embedded ? (
                      <span className="badge green">Full-text + vector</span>
                    ) : (
                      <span className="badge amber" title={d.embeddingError ?? ''}>
                        Chỉ full-text
                      </span>
                    )}
                  </td>
                  <td className="right">
                    <button type="button" className="ghost" onClick={() => remove(d)}>
                      Xoá
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </>
  )
}
