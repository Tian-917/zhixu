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
