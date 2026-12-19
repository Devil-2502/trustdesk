import { useCallback, useEffect, useState } from 'react'
import { ApiError, api, type Questionnaire } from '../api'
import { StatusBadge } from '../components/StatusBadge'
import { MappingView } from './MappingView'
import { QuestionsView } from './QuestionsView'

export function QuestionnairePage({ id }: { id: number }) {
  const [questionnaire, setQuestionnaire] = useState<Questionnaire | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [remapping, setRemapping] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)

  const load = useCallback(() => {
    return api
      .get(id)
      .then(setQuestionnaire)
      .catch((e: Error) =>
        setError(e instanceof ApiError && e.status === 404 ? 'Không tìm thấy bảng câu hỏi này.' : e.message),
      )
  }, [id])

  // Đổi sang bảng hỏi khác thì App gắn key mới, component được tạo lại nên không cần reset state ở đây
  useEffect(() => {
    load()
  }, [load])

  async function mapped(count: number) {
    setNotice(`Đã đọc ${count} câu hỏi.`)
    setRemapping(false)
    await load()
  }

  const showMapping = questionnaire && (questionnaire.status !== 'MAPPED' || remapping)

  return (
    <>
      <a className="back" href="#/">
        ← Tất cả bảng câu hỏi
      </a>

      {error && <p className="error">{error}</p>}
      {!questionnaire && !error && <p className="muted">Đang tải…</p>}

      {questionnaire && (
        <>
          <div className="page-head">
            <div>
              <h1>{questionnaire.name}</h1>
              <p className="muted">
                {showMapping
                  ? 'Bước 2/3 · Chọn nơi chứa câu hỏi và nơi ghi câu trả lời'
                  : 'Bước 3/3 · Trả lời và tải file về'}
              </p>
            </div>
            <StatusBadge status={questionnaire.status} />
          </div>

          {notice && !showMapping && <p className="notice">{notice}</p>}

          {showMapping ? (
            <MappingView
              key={questionnaire.id}
              questionnaire={questionnaire}
              onMapped={mapped}
              onCancel={remapping ? () => setRemapping(false) : undefined}
            />
          ) : (
            <QuestionsView key={notice ?? 'q'} questionnaire={questionnaire} onRemap={() => setRemapping(true)} />
          )}
        </>
      )}
    </>
  )
}
