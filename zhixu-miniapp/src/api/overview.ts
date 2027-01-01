import { Course, Exam, Lesson, NextExams, Schedule, Todo } from './contracts'
import { Paper, Practice } from './paper'
import { localMinute } from './todo'
import { WrongSummary } from './wrong'

export interface Home extends NextExams {
  today: string, semesterId: string | null, week: number, lessons: Lesson[], todos: Todo[],
  resumePractice: Practice | null, paperProgress: Practice[]
}
export interface CourseSummary {
  course: Course, schedules: Schedule[], papers: Paper[], wrongItems: WrongSummary,
  todos: Todo[], exams: Exam[], focusExam: Exam | null, reviewPaper: Paper | null
}
export interface Statistics {
  hasData: boolean, submittedPractices: number, answeredItems: number, gradedItems: number,
  fullScoreItems: number, correctRate: number | null, wrongItems: number, pendingSelfItems: number,
  unansweredItems: number, latestPaperPractice: Practice | null, paperProgress: Practice[]
}

export function progress(row: Practice) {
  return { ...row, time: localMinute(row.updatedAt), state: row.status === 'SUBMITTED' ? '已交卷' : '进行中' }
}

export function task(todo: Todo) {
  const target = todo.paperId ? '/pages/paper/index?review=1&id=' + todo.paperId :
    todo.wrongItemId ? '/pages/wrong-item/index?id=' + todo.wrongItemId : ''
  return { id: todo.id, title: todo.title, overdue: todo.overdue, target,
    due: todo.dueAt ? localMinute(todo.dueAt) : '无期限' }
}
