// Gọi API backend. Mọi request đi qua `request` để gắn token và đọc lỗi RFC 9457 thống nhất.

export type QuestionnaireStatus = 'NEW' | 'UPLOADED' | 'MAPPED'
export type QuestionStatus = 'EMPTY' | 'DRAFT' | 'NEEDS_REVIEW' | 'APPROVED'

export type Me = {
  userId: number
  email: string
  tenantId: number
  tenantName: string
  role: Role
  /** Phiên demo: dữ liệu mẫu, tự xoá lúc demoExpiresAt */
  demo: boolean
  demoExpiresAt: string | null
}

export type DemoStatus = { enabled: boolean; ready: boolean; message: string | null }

export type Questionnaire = {
  id: number
  name: string
  status: QuestionnaireStatus
  originalFilename: string | null
  sheetName: string | null
  questionColumn: string | null
  answerColumn: string | null
  startRow: number | null
  createdAt: string
}

export type SheetPreview = {
  sheets: string[]
  sheet: string
  columns: string[]
  rows: { rowNumber: number; cells: string[] }[]
}

export type Mapping = {
  sheetName: string
  questionColumn: string
  answerColumn: string
  startRow: number
}

export type AnswerType = 'YES' | 'NO' | 'PARTIAL' | 'NOT_ENOUGH_INFORMATION'
export type Confidence = 'HIGH' | 'MEDIUM' | 'LOW'

export type Citation = {
  chunkId: number | null
  documentTitle: string
  heading: string
  quote: string
  pageStart: number | null
  pageEnd: number | null
}

export type Question = {
  id: number
  rowNumber: number
  location: string
  text: string
  answer: string | null
  status: QuestionStatus
  answerType: AnswerType | null
  confidence: Confidence | null
  answeredBy: 'AI' | 'HUMAN' | 'LIBRARY' | null
  warnings: string[]
  citations: Citation[]
  version: number
  assigneeId: number | null
}

export type Role = 'OWNER' | 'ANSWERER' | 'REVIEWER' | 'VIEWER'

export type Member = { userId: number; email: string; role: Role; you: boolean }

export type ReviewItem = {
  questionnaireId: number
  questionnaireName: string
  questionId: number
  location: string
  text: string
  answer: string | null
  status: QuestionStatus
  confidence: Confidence | null
  answeredBy: 'AI' | 'HUMAN' | 'LIBRARY' | null
  warningCount: number
  assigneeId: number | null
  version: number
}

export type ReviewPage = { items: ReviewItem[]; total: number; page: number; size: number }

export type Usage = {
  llmCalls: number
  libraryHits: number
  promptTokens: number
  outputTokens: number
  librarySavings: number
}

export type DraftJobStatus = 'RUNNING' | 'DONE' | 'CANCELLED'

/** Tiến độ job soạn nháp chạy nền (một câu = một việc). */
export type DraftJob = {
  id: number
  questionnaireId: number
  status: DraftJobStatus
  total: number
  pending: number
  running: number
  done: number
  skipped: number
  failed: number
  cancelled: number
  llmCalls: number
  libraryHits: number
  lastError: string | null
  createdAt: string
  finishedAt: string | null
}

export type Draft = {
  answer: string
  answerType: AnswerType
  confidence: Confidence
  status: QuestionStatus
  citations: Citation[]
  rejectedCitations: { chunkId: number; quote: string; reason: string }[]
  warnings: string[]
}

export type KnowledgeDocument = {
  id: number
  title: string
  originalFilename: string
  format: string
  chunkCount: number
  embedded: boolean
  embeddingError: string | null
  createdAt: string
}

export type SourceChunk = {
  id: number
  documentId: number
  documentTitle: string
  heading: string
  text: string
  pageStart: number | null
  pageEnd: number | null
}

export type Framework = 'SOC2' | 'ISO27001' | 'PCI_DSS'

export type Claim = {
  framework: Framework
  name: string
  held: boolean
  validUntil: string | null
  evidence: string | null
  valid: boolean
}

const TOKEN_KEY = 'trustdesk.token'

export function getToken(): string | null {
  try {
    return localStorage.getItem(TOKEN_KEY)
  } catch {
    return null
  }
}

export function setToken(token: string | null) {
  try {
    if (token) localStorage.setItem(TOKEN_KEY, token)
    else localStorage.removeItem(TOKEN_KEY)
  } catch {
    // Trình duyệt chặn localStorage: vẫn dùng được trong phiên hiện tại
  }
}

/** Lỗi từ API, đã đọc sẵn thông điệp dễ hiểu. */
export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

/** Gọi khi token hết hạn hoặc không hợp lệ (401), để App đưa người dùng về trang đăng nhập. */
let onUnauthorized: () => void = () => {}

export function setUnauthorizedHandler(handler: () => void) {
  onUnauthorized = handler
}

async function send(path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers)
  const token = getToken()
  if (token) headers.set('Authorization', `Bearer ${token}`)
  if (init.body && !(init.body instanceof FormData)) headers.set('Content-Type', 'application/json')

  let res: Response
  try {
    res = await fetch(path, { ...init, headers })
  } catch {
    throw new ApiError(0, 'Không kết nối được tới máy chủ.')
  }
  if (res.ok) return res

  if (res.status === 401 && token) onUnauthorized()
  throw new ApiError(res.status, await errorMessage(res))
}

async function errorMessage(res: Response): Promise<string> {
  try {
    const problem = await res.json()
    if (problem?.detail) return String(problem.detail)
    if (problem?.title) return String(problem.title)
  } catch {
    // Body không phải JSON
  }
  if (res.status === 413) return 'File quá lớn (tối đa 10 MB).'
  return `Lỗi ${res.status}`
}

async function json<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await send(path, init)
  return (await res.json()) as T
}

export const api = {
  async login(email: string, password: string) {
    const res = await json<{ accessToken: string }>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    })
    return res.accessToken
  },

  async register(email: string, password: string, tenantName: string) {
    const res = await json<{ accessToken: string }>('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify({ email, password, tenantName }),
    })
    return res.accessToken
  },

  me: () => json<Me>('/api/me'),

  demoStatus: () => json<DemoStatus>('/api/demo'),

  /** Mở một phiên demo: một công ty mẫu riêng, không cần đăng ký. */
  async startDemo() {
    const res = await json<{ accessToken: string }>('/api/demo/session', { method: 'POST' })
    return res.accessToken
  },

  list: () => json<Questionnaire[]>('/api/questionnaires'),

  get: (id: number) => json<Questionnaire>(`/api/questionnaires/${id}`),

  upload(file: File) {
    const form = new FormData()
    form.append('file', file)
    return json<Questionnaire>('/api/questionnaires/upload', { method: 'POST', body: form })
  },

  preview(id: number, sheet?: string) {
    const params = new URLSearchParams({ rows: '30' })
    if (sheet) params.set('sheet', sheet)
    return json<SheetPreview>(`/api/questionnaires/${id}/preview?${params}`)
  },

  map: (id: number, mapping: Mapping) =>
    json<{ questionCount: number }>(`/api/questionnaires/${id}/mapping`, {
      method: 'PUT',
      body: JSON.stringify(mapping),
    }),

  questions: (id: number) => json<Question[]>(`/api/questionnaires/${id}/questions`),

  /** version: phiên bản câu hỏi lúc mở ra; có người khác sửa trước thì API trả 409. */
  answer: (id: number, questionId: number, answer: string, version?: number) =>
    json<Question>(`/api/questionnaires/${id}/questions/${questionId}/answer`, {
      method: 'PUT',
      body: JSON.stringify({ answer, version }),
    }),

  draft: (id: number, questionId: number) =>
    json<Draft>(`/api/questionnaires/${id}/questions/${questionId}/draft`, { method: 'POST' }),

  setStatus: (id: number, questionId: number, status: QuestionStatus, version?: number) =>
    json<Question>(`/api/questionnaires/${id}/questions/${questionId}/status`, {
      method: 'PUT',
      body: JSON.stringify({ status, version }),
    }),

  usage: (id: number) => json<Usage>(`/api/questionnaires/${id}/usage`),

  /** Tạo job soạn mọi câu chưa trả lời; đang có job chạy thì nhận lại job đó. */
  startDraftJob: (questionnaireId: number) =>
    json<DraftJob>(`/api/questionnaires/${questionnaireId}/draft-jobs`, { method: 'POST' }),

  async latestDraftJob(questionnaireId: number): Promise<DraftJob | null> {
    const res = await send(`/api/questionnaires/${questionnaireId}/draft-jobs/latest`)
    return res.status === 204 ? null : ((await res.json()) as DraftJob)
  },

  cancelDraftJob: (jobId: number) => json<DraftJob>(`/api/draft-jobs/${jobId}`, { method: 'DELETE' }),

  watchDraftJob,

  members: () => json<Member[]>('/api/team/members'),

  addMember: (member: { email: string; role: Role; password?: string }) =>
    json<Member>('/api/team/members', { method: 'POST', body: JSON.stringify(member) }),

  changeRole: (userId: number, role: Role) =>
    json<Member>(`/api/team/members/${userId}`, { method: 'PUT', body: JSON.stringify({ role }) }),

  async removeMember(userId: number) {
    await send(`/api/team/members/${userId}`, { method: 'DELETE' })
  },

  review(params: { statuses: QuestionStatus[]; assignee: string; page: number }) {
    const query = new URLSearchParams({ assignee: params.assignee, page: String(params.page), size: '50' })
    params.statuses.forEach((s) => query.append('status', s))
    return json<ReviewPage>(`/api/review?${query}`)
  },

  assign: (questionId: number, userId: number | null, version: number) =>
    json<ReviewItem>(`/api/questions/${questionId}/assignee`, {
      method: 'PUT',
      body: JSON.stringify({ userId, version }),
    }),

  documents: () => json<KnowledgeDocument[]>('/api/documents'),

  uploadDocument(file: File) {
    const form = new FormData()
    form.append('file', file)
    return json<KnowledgeDocument>('/api/documents', { method: 'POST', body: form })
  },

  async deleteDocument(id: number) {
    await send(`/api/documents/${id}`, { method: 'DELETE' })
  },

  chunk: (chunkId: number) => json<SourceChunk>(`/api/documents/chunks/${chunkId}`),

  claims: () => json<Claim[]>('/api/claims'),

  putClaim: (framework: Framework, claim: { held: boolean; validUntil: string | null; evidence: string | null }) =>
    json<Claim>(`/api/claims/${framework}`, { method: 'PUT', body: JSON.stringify(claim) }),

  async deleteClaim(framework: Framework) {
    await send(`/api/claims/${framework}`, { method: 'DELETE' })
  },

  /** Tải file đã điền. Dùng fetch thay vì thẻ <a href> vì cần gửi kèm header Authorization. */
  async download(id: number, fallbackName: string) {
    const res = await send(`/api/questionnaires/${id}/export`)
    const blob = await res.blob()
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = filenameFrom(res.headers.get('Content-Disposition')) ?? fallbackName
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
  },
}

/**
 * Theo dõi tiến độ job qua Server-Sent Events.
 *
 * Dùng fetch đọc stream thay vì EventSource: EventSource không gửi được header Authorization, mà đưa token
 * lên URL thì token sẽ nằm trong log của proxy. Mất kết nối giữa chừng thì tự nối lại; job kết thúc thì dừng.
 */
async function watchDraftJob(jobId: number, onProgress: (job: DraftJob) => void, signal: AbortSignal) {
  let last: DraftJob | null = null
  for (let attempt = 0; !signal.aborted && attempt < 20; attempt++) {
    try {
      const res = await send(`/api/draft-jobs/${jobId}/events`, { signal })
      const reader = res.body!.pipeThrough(new TextDecoderStream()).getReader()
      let buffer = ''
      for (;;) {
        const { value, done } = await reader.read()
        if (done) break
        buffer += value
        // Mỗi sự kiện kết thúc bằng một dòng trống
        let end: number
        while ((end = buffer.search(/\r?\n\r?\n/)) >= 0) {
          const block = buffer.slice(0, end)
          buffer = buffer.slice(end).replace(/^\r?\n\r?\n/, '')
          const data = block
            .split(/\r?\n/)
            .filter((line) => line.startsWith('data:'))
            .map((line) => line.slice(5))
            .join('\n')
          if (data) {
            last = JSON.parse(data) as DraftJob
            onProgress(last)
          }
        }
      }
      if (last && last.status !== 'RUNNING') return
    } catch (e) {
      if (signal.aborted) return
      if (e instanceof ApiError && e.status !== 0) throw e
    }
    // Rớt mạng hoặc API khởi động lại: chờ chút rồi nối lại, server gửi lại trạng thái mới nhất
    await new Promise((resolve) => setTimeout(resolve, Math.min(1000 * 2 ** attempt, 10_000)))
  }
}

/** Ưu tiên filename* (UTF-8, giữ được tên tiếng Việt), không có thì dùng filename. */
function filenameFrom(header: string | null): string | null {
  if (!header) return null
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(header)
  if (encoded) {
    try {
      return decodeURIComponent(encoded[1])
    } catch {
      // Bỏ qua, thử filename thường
    }
  }
  const plain = /filename="([^"]+)"/i.exec(header)
  return plain && !plain[1].startsWith('=?') ? plain[1] : null
}
