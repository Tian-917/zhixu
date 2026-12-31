import { PaperOption } from './contracts'
import { feedback } from './academic'
import { ApiError } from './http'

export const names = {
  SINGLE: '单选', MULTIPLE: '多选', TRUE_FALSE: '判断', FILL: '填空',
  SHORT: '简答', CALCULATION: '计算', ESSAY: '论述',
}
export type Kind = keyof typeof names
export const types = Object.keys(names) as Kind[]
export const letters = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('').concat(['27', '28', '29', '30'])
export const judgments = ['无答案', '正确', '错误']
export const statuses = { DRAFT: '草稿', ACTIVE: '可练习', ARCHIVED: '已归档' }
export interface Paper extends PaperOption {
  revision: number, draftVersionId: string | null, updatedAt: string
}
export interface Version {
  id: string, paperId: string, versionNo: number, title: string, publishedAt: string | null,
  questionCount: number, revision: number
}
export interface Option { key: string, body: string }
export type Answer = { optionKeys: string[] } | { value: boolean } | { blanks: string[] } | { text: string } | null
interface Face { type: Kind, stem: string, maxScore: number, options: Option[], position: number }
export interface Question extends Face {
  referenceAnswer: Answer, autoRule: 'EXACT' | 'SET_EQUAL' | null, explanation: string | null, source: object | null
}
export interface Detail { version: Version, instructions: string | null, questions: (Question & { id: string })[] }
export interface Practice {
  courseId: string, mode: 'ORDERED' | 'RANDOM' | 'BY_TYPE' | 'WRONG_RETRY', status: 'IN_PROGRESS' | 'SUBMITTED'
  currentPosition: number, revision: number, updatedAt: string
  id: string, paperId: string, paperTitle: string, paperVersionId: string, itemCount: number, answeredCount: number
}
export interface Item extends Face { id: string, selfReview: boolean, answer: Answer, answerRevision: number }
export interface Run { practice: Practice, items: Item[] }
export interface PageResult<T> { items: T[], nextCursor: string | null }

export function paperError(error: unknown) {
  if (error instanceof ApiError) {
    if (error.code === 'DRAFT_CONFIRMED') return '草稿已确认，请到题库查看试卷'
    if (error.code === 'RESOURCE_GONE') return '内容已过期或已删除，请返回刷新'
    if (error.code === 'VERSION_CONFLICT') return '试卷已在别处更新，请核对最新版本后再编辑'
    if (error.code === 'ANSWER_VERSION_CONFLICT') return '该题已在别处保存，请返回后重新打开'
    if (error.code === 'STATE_CONFLICT') return '请检查试卷、课程和学期是否已归档，或是否已有可练版本'
    if (error.details.length) return error.details[0]
  }
  return feedback(error)
}

let sequence = 0
export function option(existing: Option[]) {
  let key: string
  do { key = 'o' + Date.now().toString(36) + '_' + (++sequence).toString(36) }
  while (existing.some(o => o.key === key))
  return { key, body: '', selected: false }
}

export function unpack(answer: Answer, options: Option[]) {
  const keys = answer && 'optionKeys' in answer ? answer.optionKeys : []
  return {
    options: options.map(o => ({ ...o, selected: keys.includes(o.key) })),
    judgment: answer && 'value' in answer ? (answer.value ? 1 : 2) : 0,
    text: answer && 'text' in answer ? answer.text : answer && 'blanks' in answer ? answer.blanks.join('\n') : '',
  }
}

export function isChoice(type: Kind) {
  return type === 'SINGLE' || type === 'MULTIPLE'
}

export function pack(type: Kind, form: ReturnType<typeof unpack>): Answer {
  if (isChoice(type)) {
    const optionKeys = form.options.filter(o => o.selected).map(o => o.key)
    return optionKeys.length ? { optionKeys } : null
  }
  if (type === 'TRUE_FALSE') return form.judgment ? { value: form.judgment === 1 } : null
  if (!form.text.trim()) return null
  return type === 'FILL' ? { blanks: form.text.split('\n') } : { text: form.text.trim() }
}

export function toggle(type: Kind, options: ReturnType<typeof unpack>['options'], key: string) {
  return options.map(o => ({ ...o, selected: o.key === key ? !o.selected : type === 'MULTIPLE' && o.selected }))
}

export function form(type: Kind, q?: Question) {
  return {
    type, stem: q?.stem || '', score: String(q?.maxScore ?? 1), explanation: q?.explanation || '',
    exact: q?.autoRule === 'EXACT' && type === 'FILL', source: q?.source || null,
    ...unpack(q?.referenceAnswer || null, q?.options || (isChoice(type) ? [option([]), option([])] : [])),
  }
}
export type Form = ReturnType<typeof form>

export function validate(q: Form) {
  if (!q.stem.trim()) return '请填写题干'
  if (!/^\d+(\.\d{1,2})?$/.test(q.score) || Number(q.score) <= 0 || Number(q.score) > 99999.99)
    return '分值应为 0.01 至 99999.99，最多两位小数'
  if (isChoice(q.type)) {
    if (q.options.length < 2 || q.options.length > 30) return '请保留 2 至 30 个选项'
    if (new Set(q.options.map(o => o.key)).size !== q.options.length) return '选项标识重复'
    const empty = q.options.findIndex(o => !o.body.trim())
    if (empty >= 0) return '请填写选项 ' + letters[empty]
    if (q.type === 'SINGLE' && q.options.filter(o => o.selected).length > 1) return '单选题仅可选一个答案'
  }
  if (q.type === 'FILL' && q.text.trim()) {
    const blanks = q.text.split('\n')
    if (blanks.length > 30 || blanks.some(s => !s.trim() || s.length > 4000)) return '每行填写一空，每空最多 4000 字，共 1 至 30 空'
  }
  return ''
}

export function question(q: Form, index: number): Question {
  const answer = pack(q.type, q)
  return { position: index + 1, type: q.type, stem: q.stem.trim(), maxScore: Number(q.score),
    options: q.options.map(o => ({ key: o.key, body: o.body.trim() })), referenceAnswer: answer,
    autoRule: !answer ? null : q.type === 'MULTIPLE' ? 'SET_EQUAL'
      : q.type === 'SINGLE' || q.type === 'TRUE_FALSE' || q.exact ? 'EXACT' : null,
    explanation: q.explanation.trim() || null, source: q.source }
}

export function describe(a: Answer, options: Option[], missing: string) {
  return !a ? missing : 'value' in a ? judgments[a.value ? 1 : 2] : 'text' in a ? a.text
    : 'blanks' in a ? a.blanks.map(s => s.trim() ? s : '（空）').join(' ／ ')
      : options.map((o, i) => a.optionKeys.includes(o.key) ? letters[i] : '').filter(Boolean).join('、')
}

export function preview(q: Question) {
  const answer = describe(q.referenceAnswer, q.options, '未提供答案')
  return { position: q.position, maxScore: q.maxScore, stem: q.stem, explanation: q.explanation,
    label: names[q.type], answer, selfReview: !q.autoRule,
    choices: q.options.map((o, i) => ({ ...o, letter: letters[i] })) }
}

// Keep previews bounded on the mini program's setData bridge.
export function previewPages(questions: Question[]) {
  const pages: ReturnType<typeof preview>[][] = [[]]
  let size = 0
  for (const question of questions) {
    const row = preview(question)
    const length = JSON.stringify(row).length
    const current = pages[pages.length - 1]
    if (current.length && (size + length > 120000 || current.length >= 10)) {
      pages.push([])
      size = 0
    }
    pages[pages.length - 1].push(row)
    size += length
  }
  return pages
}

export function move<T>(items: T[], from: number, to: number) {
  const rows = items.slice()
  if (to >= 0 && to < rows.length) rows.splice(to, 0, ...rows.splice(from, 1))
  return rows
}
