import { session } from './api/session'

App({
  onLaunch() {
    // The account panel presents failures and offers a manual retry.
    session.restore().catch(() => {})
  },
})
