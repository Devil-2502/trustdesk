import { useEffect, useRef, useState, type DragEvent } from 'react'
import { api, type Questionnaire } from '../api'
import { navigate } from '../router'
import { StatusBadge } from '../components/StatusBadge'

const MAX_BYTES = 10 * 1024 * 1024

export function ListPage() {
  const [items, setItems] = useState<Questionnaire[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [uploading, setUploading] = useState(false)
  const [dragging, setDragging] = useState(false)
  const input = useRef<HTMLInputElement>(null)

  useEffect(() => {
    api.list().then(setItems).catch((e: Error) => setError(e.message))
  }, [])

  async function upload(file: File | undefined) {
    if (!file) return
    setError(null)
    if (!file.name.toLowerCase().endsWith('.xlsx')) {
      setError('Chỉ nhận file Excel .xlsx.')
      return
    }
    if (file.size > MAX_BYTES) {
      setError('File quá lớn (tối đa 10 MB).')
      return
    }
    setUploading(true)
    try {
      const created = await api.upload(file)
      navigate(`/questionnaires/${created.id}`)
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Upload thất bại.')
      setUploading(false)
    }
  }

  function onDrop(e: DragEvent) {
    e.preventDefault()
    setDragging(false)
    upload(e.dataTransfer.files[0])
  }

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Bảng câu hỏi</h1>
          <p className="muted">Upload file Excel khách gửi, chọn cột câu hỏi, rồi trả lời và tải file về.</p>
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
        <input
          ref={input}
          type="file"
          accept=".xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
          hidden
          onChange={(e) => upload(e.target.files?.[0])}
        />
        <strong>{uploading ? 'Đang upload…' : 'Kéo thả file .xlsx vào đây'}</strong>
        <span className="muted">hoặc bấm để chọn file · tối đa 10 MB</span>
      </div>

      {error && <p className="error">{error}</p>}

      <section className="panel">
        {items === null && !error && <p className="muted pad">Đang tải…</p>}
        {items?.length === 0 && (
          <p className="muted pad">Chưa có bảng câu hỏi nào. Thử upload file mẫu trong thư mục samples/.</p>
        )}
        {items && items.length > 0 && (
          <table className="table clickable">
            <thead>
              <tr>
                <th>Tên</th>
                <th>Trạng thái</th>
                <th>Ngày tạo</th>
              </tr>
            </thead>
            <tbody>
              {items.map((q) => (
                <tr key={q.id} onClick={() => navigate(`/questionnaires/${q.id}`)}>
                  <td>
                    <a href={`#/questionnaires/${q.id}`} onClick={(e) => e.stopPropagation()}>
                      {q.name}
                    </a>
                  </td>
                  <td>
                    <StatusBadge status={q.status} />
                  </td>
                  <td className="muted">{new Date(q.createdAt).toLocaleString('vi-VN')}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </>
  )
}
