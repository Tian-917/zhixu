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
