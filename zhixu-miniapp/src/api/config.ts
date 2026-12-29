import { ApiError } from './http'
import { origins } from './origins'

export function environment() {
  const { envVersion, appId } = wx.getAccountInfoSync().miniProgram
  const origin = origins[envVersion]
  return {
    storageKey: ['zhixu', appId, envVersion, origin, 'session'].join(':'),
    baseUrl() {
      if (!origin) throw new ApiError('config')
      return origin + '/api/v1'
    },
  }
}
