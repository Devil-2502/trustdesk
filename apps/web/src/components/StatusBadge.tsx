import type { QuestionStatus, QuestionnaireStatus } from '../api'

const LABELS: Record<QuestionnaireStatus | QuestionStatus, [string, string]> = {
  NEW: ['Mới', 'grey'],
  UPLOADED: ['Chưa chọn cột', 'amber'],
  MAPPED: ['Sẵn sàng', 'green'],
  EMPTY: ['Chưa trả lời', 'grey'],
  DRAFT: ['Bản nháp', 'blue'],
  NEEDS_REVIEW: ['Cần duyệt', 'amber'],
  APPROVED: ['Đã duyệt', 'green'],
}

export function StatusBadge({ status }: { status: QuestionnaireStatus | QuestionStatus }) {
  const [label, tone] = LABELS[status] ?? [status, 'grey']
  return <span className={`badge ${tone}`}>{label}</span>
}
