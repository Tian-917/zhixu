import { Answer, Kind, Question } from './paper'
import { Grade } from './practice'

export interface WrongItem {
  id: string, courseId: string, courseName: string, paperId: string, paperTitle: string,
  paperVersionId: string, versionNo: number, historical: boolean, archived: boolean,
  questionVersionId: string, type: Kind, stem: string, count: number, lastWrongAt: string,
  status: 'LEARNING' | 'MASTERED', note: string | null, revision: number
}
export interface WrongDetail { wrongItem: WrongItem, question: Question & { id: string } }
export interface WrongSummary { learning: number, mastered: number }
export interface WrongAttempt {
  practiceId: string, practiceItemId: string, submittedAt: string, answer: Answer, grade: Grade
}

export function localTime(value: string) {
  return new Date(Date.parse(value) + 8 * 3600000).toISOString().slice(0, 16).replace('T', ' ')
}
