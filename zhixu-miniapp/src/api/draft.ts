import { Form, Question, form, question, unpack, letters } from './paper'

export const sample = `1．【单选题】函数 f(x)=x² 在 x=2 处的导数是多少？
A．2
B．4
2、[多选题] 哪些函数是偶函数？
A、x²
B、x
C、cos(x)
3. [判断题] 可导必连续。
参考答案：
1．B
2、A、C
3. 正确`

interface Location {
  firstPage?: number, lastPage?: number, firstParagraph?: number, lastParagraph?: number,
  kind: 'TEXT' | 'PDF' | 'DOCX', section: string | null, originalNumber: string | null, firstLine: number, lastLine: number
}
type Input = Omit<Question, 'position' | 'source'> & Partial<Pick<Question, 'position' | 'source'>>
export interface Candidate {
  key: string, question: Input | null, status: 'REVIEW' | 'READY' | 'EXCLUDED',
  source: Location, answerSource: Location | null, issues: string[]
}
export interface Summary {
  sourceType: 'TEXT' | 'FILE', parseJobId: string | null,
  id: string, title: string, courseId: string, status: 'REVIEW' | 'CONFIRMED', revision: number,
  paperId: string | null, expiresAt: string | null
}
export interface Draft extends Summary { candidates: Candidate[], sourceExcerpt: string | null }
export interface Receipt { draftId: string, paperId: string, paperVersionId: string }
export interface Row extends Omit<Candidate, 'question'> { q: Form, fragment: boolean }

export function excerpt(lines: string[], source: Location) {
  return lines.slice(source.firstLine - 1, source.lastLine).join('\n')
}

export function openRow({ question: item, ...meta }: Candidate, lines: string[]): Row {
  const q = item ? form(item.type, { position: 1, source: null, ...item }) : form('SHORT')
  if (!item) {
    const text = excerpt(lines, meta.source)
    if (text.length <= 10000) q.stem = text
  }
  return { ...meta, q, fragment: !item }
}

export function serialize({ q, fragment, ...meta }: Row, index: number): Candidate {
  return { ...meta, question: fragment ? null : question(q, index) }
}

function reset(row: Row, stem: string, reason: string): Row {
  const q = row.q
  return { ...row, fragment: false, status: 'REVIEW', issues: [reason], answerSource: null,
    q: { ...q, stem, ...unpack(null, q.options), exact: false } }
}

export function split(row: Row, at: number, key: string): Row[] {
  const parts = row.q.stem.split('\n')
  const left = reset(row, parts.slice(0, at).join('\n'), '拆分后请核对题型、选项和答案')
  const right = reset({ ...row, key, q: form('SHORT') }, parts.slice(at).join('\n'), '请核对拆出的题目')
  // Edits can change line counts. Both parts retain the original evidence range.
  return [left, right]
}

export function merge(a: Row, b: Row): Row {
  const stem = [a.q.stem, b.q.stem, ...b.q.options.map((o, i) => letters[i] + '. ' + o.body)].join('\n')
  const merged = reset(a, stem, '合并后请核对选项、分值和答案')
  merged.q.explanation = [a.q.explanation, b.q.explanation].filter(Boolean).join('\n')
  merged.source = { ...a.source, firstLine: Math.min(a.source.firstLine, b.source.firstLine),
    lastLine: Math.max(a.source.lastLine, b.source.lastLine) }
  if (a.source.kind === 'PDF') merged.source.lastPage = b.source.lastPage
  if (a.source.kind === 'DOCX') merged.source.lastParagraph = b.source.lastParagraph
  return merged
}
