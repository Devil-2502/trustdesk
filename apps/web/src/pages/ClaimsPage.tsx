import { useEffect, useState } from 'react'
import { api, type Claim, type Framework } from '../api'

const FRAMEWORKS: { key: Framework; name: string; hint: string }[] = [
  { key: 'SOC2', name: 'SOC 2', hint: 'Thường là ngày cuối kỳ báo cáo + 12 tháng' },
  { key: 'ISO27001', name: 'ISO/IEC 27001', hint: 'Ngày hết hạn ghi trên chứng chỉ' },
  { key: 'PCI_DSS', name: 'PCI DSS', hint: 'Ngày hết hạn của Attestation of Compliance' },
]

type Form = { held: boolean; validUntil: string; evidence: string }

/**
 * Chứng nhận của công ty. AI chỉ được trả lời "Yes" ở mức tin cậy cao cho câu hỏi về chứng nhận
 * khi ở đây có bản ghi còn hạn: policy có thể đã cũ, bảng này mới là nguồn sự thật.
 */
export function ClaimsPage() {
  const [claims, setClaims] = useState<Claim[] | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    api.claims().then(setClaims).catch((e: Error) => setError(e.message))
  }, [])

  function saved(claim: Claim) {
    setClaims((prev) => [...(prev ?? []).filter((c) => c.framework !== claim.framework), claim])
  }

  function removed(framework: Framework) {
    setClaims((prev) => prev?.filter((c) => c.framework !== framework) ?? null)
  }

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Chứng nhận</h1>
          <p className="muted">
            Câu hỏi kiểu “Bạn có báo cáo SOC 2 không?” chỉ được AI trả lời Yes khi chứng nhận ở đây còn hạn.
            Thiếu hoặc hết hạn thì câu trả lời được chuyển cho người xem lại.
          </p>
        </div>
      </div>

      {error && <p className="error">{error}</p>}
      {!claims && !error && <p className="muted">Đang tải…</p>}

      {claims && (
        <div className="claims">
          {FRAMEWORKS.map((f) => (
            <ClaimCard
              key={f.key}
              framework={f}
              claim={claims.find((c) => c.framework === f.key) ?? null}
              onSaved={saved}
              onRemoved={removed}
            />
          ))}
        </div>
      )}
    </>
  )
}

type CardProps = {
  framework: (typeof FRAMEWORKS)[number]
  claim: Claim | null
  onSaved: (c: Claim) => void
  onRemoved: (f: Framework) => void
}

function ClaimCard({ framework, claim, onSaved, onRemoved }: CardProps) {
  const [form, setForm] = useState<Form>({
    held: claim?.held ?? true,
    validUntil: claim?.validUntil ?? '',
    evidence: claim?.evidence ?? '',
  })
  const [state, setState] = useState<'idle' | 'saving' | 'saved'>('idle')
  const [error, setError] = useState<string | null>(null)

  async function save() {
    setState('saving')
    setError(null)
    try {
      onSaved(
        await api.putClaim(framework.key, {
          held: form.held,
          validUntil: form.validUntil || null,
          evidence: form.evidence || null,
        }),
      )
      setState('saved')
    } catch (e) {
      setState('idle')
      setError(e instanceof Error ? e.message : 'Không lưu được.')
    }
  }

  async function remove() {
    try {
      await api.deleteClaim(framework.key)
      onRemoved(framework.key)
      setForm({ held: true, validUntil: '', evidence: '' })
      setState('idle')
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Không xoá được.')
    }
  }

  const status = !claim
    ? ['Chưa khai', 'grey']
    : claim.valid
      ? ['Còn hạn', 'green']
      : !claim.held
        ? ['Không có', 'grey']
        : claim.validUntil
          ? ['Đã hết hạn', 'red']
          : ['Thiếu ngày hết hạn', 'amber']

  return (
    <section className="panel claim">
      <header>
        <h2>{framework.name}</h2>
        <span className={`badge ${status[1]}`}>{status[0]}</span>
      </header>

      <label className="inline">
        <input
          type="checkbox"
          checked={form.held}
          onChange={(e) => setForm({ ...form, held: e.target.checked })}
        />
        Công ty có chứng nhận / báo cáo này
      </label>
      <label>
        Còn hiệu lực đến
        <input
          type="date"
          value={form.validUntil}
          onChange={(e) => setForm({ ...form, validUntil: e.target.value })}
          disabled={!form.held}
        />
        <span className="muted small">{framework.hint}</span>
      </label>
      <label>
        Bằng chứng
        <input
          value={form.evidence}
          maxLength={500}
          placeholder="Ví dụ: báo cáo kỳ 1–6/2026, lưu ở Drive/Audits"
          onChange={(e) => setForm({ ...form, evidence: e.target.value })}
        />
      </label>

      {error && <p className="error">{error}</p>}
      <div className="claim-actions">
        {claim && (
          <button type="button" className="ghost" onClick={remove}>
            Xoá
          </button>
        )}
        <button type="button" className="primary" onClick={save} disabled={state === 'saving'}>
          {state === 'saving' ? 'Đang lưu…' : state === 'saved' ? 'Đã lưu ✓' : 'Lưu'}
        </button>
      </div>
    </section>
  )
}
