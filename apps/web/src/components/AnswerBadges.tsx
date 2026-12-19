import type { AnswerType, Confidence } from '../api'

const TYPE: Record<AnswerType, [string, string]> = {
  YES: ['Yes', 'green'],
  NO: ['No', 'grey'],
  PARTIAL: ['Một phần', 'amber'],
  NOT_ENOUGH_INFORMATION: ['Không đủ thông tin', 'red'],
}

const CONFIDENCE: Record<Confidence, [string, string]> = {
  HIGH: ['Tin cậy cao', 'green'],
  MEDIUM: ['Tin cậy vừa', 'amber'],
  LOW: ['Tin cậy thấp', 'red'],
}

export function AnswerTypeBadge({ type }: { type: AnswerType | null }) {
  if (!type) return null
  const [label, tone] = TYPE[type]
  return <span className={`badge outline ${tone}`}>{label}</span>
}

export function ConfidenceBadge({ confidence }: { confidence: Confidence | null }) {
  if (!confidence) return null
  const [label, tone] = CONFIDENCE[confidence]
  return (
    <span className={`badge ${tone}`} title="Tính từ kết quả kiểm tra trích dẫn, không do AI tự chấm">
      {label}
    </span>
  )
}
