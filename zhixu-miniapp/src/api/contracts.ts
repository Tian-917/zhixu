export interface WechatLogin {
  code: string
}

export interface Me {
  id: string
  currentSemesterId: string | null
}

export interface LoginResult {
  accessToken: string
  expiresAt: string
  user: Me
}

export interface Course {
  id: string
  semesterId: string
  name: string
  teacher: string | null
  color: string | null
  location: string | null
  archivedAt: string | null
  revision: number
}

export type CoursePatch = Partial<Pick<Course, 'name' | 'teacher' | 'color' | 'location'>> & {
  archived?: boolean
}

export interface FileAccepted {
  file: {
    id: string
    originalName: string
    mediaType: 'PDF' | 'DOCX'
    sizeBytes: number | null
    status: 'UPLOADING' | 'READY' | 'PURGE_PENDING' | 'PURGED'
    expiresAt: string
  }
  job: {
    id: string
    fileId: string
    courseId: string
    status: 'QUEUED' | 'RUNNING' | 'REVIEW' | 'CONFIRMED' | 'FAILED' | 'CANCELLED'
    progressPercent: number
    attempt: number
    draftId: string | null
    failure: {
      code: 'SCAN_UNSUPPORTED' | 'INVALID_FILE' | 'ENCRYPTED_FILE' | 'STRUCTURE_LIMIT'
        | 'TIMEOUT' | 'CANCELLED' | 'PARSER_ERROR'
      message: string
      retryable: boolean
      source: ({
        kind: 'TEXT' | 'PDF' | 'DOCX'
        section: string | null
        originalNumber: string | null
        excerpt?: string | null
      } & Partial<Record<'firstPage' | 'lastPage' | 'firstParagraph' | 'lastParagraph'
        | 'firstLine' | 'lastLine', number | null>>) | null
    } | null
    updatedAt: string
  }
}

export interface Slot { slotNo: number, startsAt: string, endsAt: string }
export interface Semester {
  id: string
  name: string
  firstMonday: string
  totalWeeks: number
  slots: Slot[]
  isCurrent: boolean
  archived: boolean
  revision: number
}
export interface Schedule {
  id: string
  semesterId: string
  courseId: string
  weekday: number
  startSlot: number
  endSlot: number
  startWeek: number
  endWeek: number
  weekPattern: 'ALL' | 'ODD' | 'EVEN'
  location: string | null
  revision: number
}
export interface Lesson {
  courseId: string
  scheduleId: string
  courseName: string
  teacher: string | null
  color: string | null
  location: string | null
  onDate: string
  startSlot: number
  endSlot: number
  startsAt: string
  endsAt: string
  conflictScheduleIds: string[]
}
export interface Timetable {
  semesterId: string
  week: number
  firstDay: string
  lessons: Lesson[]
}
export interface Removal { archived: boolean }
export type SemesterInput = Pick<Semester, 'name' | 'firstMonday' | 'totalWeeks' | 'slots'>
export type CourseInput = Pick<Course, 'name' | 'teacher' | 'location' | 'color' | 'semesterId'>
export type ScheduleInput = Omit<Schedule, 'id' | 'courseId' | 'semesterId' | 'revision'>

export type Priority = 'LOW' | 'NORMAL' | 'HIGH'
export type TodoView = 'ACTIVE' | 'TODAY' | 'FUTURE' | 'NO_DEADLINE' | 'OVERDUE' | 'COMPLETED' | 'ALL'
export interface TodoTemplate {
  title: string
  note: string | null
  priority: Priority
  courseId: string | null
  paperId: string | null
  wrongItemId: string | null
}
export interface Todo extends TodoTemplate {
  id: string
  dueAt: string | null
  completedAt: string | null
  seriesId: string | null
  occurrenceAt: string | null
  overdue: boolean
  revision: number
}
export interface TodoSeries {
  id: string
  template: TodoTemplate
  firstDate: string
  localTime: string
  lastDate: string | null
  disabledAt: string | null
  revision: number
}
export interface PaperOption {
  id: string
  title: string
  courseId: string
  status: 'DRAFT' | 'ACTIVE' | 'ARCHIVED'
  currentVersionId: string | null
  archivedAt: string | null
}

export type ExamStatus = 'UPCOMING' | 'IN_PROGRESS' | 'ENDED' | 'CANCELLED'
export interface ExamInput {
  title: string
  courseId: string
  reviewPaperId: string | null
  startsAt: string
  endsAt: string
  location: string | null
  seat: string | null
  note: string | null
}
export interface Exam extends Omit<ExamInput, 'courseId'> {
  id: string
  courseId: string | null
  courseName: string | null
  cancelledAt: string | null
  status: ExamStatus
  remainingDays: number
  overlaps: boolean
  revision: number
}
export interface NextExams { upcomingExam: Exam | null, ongoingExams: Exam[] }
