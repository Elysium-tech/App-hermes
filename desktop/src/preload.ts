import { contextBridge, ipcRenderer } from 'electron'

export interface DesktopNotificationPayload {
  title?: string
  authorDisplayName?: string
  channelName?: string
  authorAvatarUrl?: string | null
  content?: string
  kind?: string
  url?: string
}

contextBridge.exposeInMainWorld('hermesDesktop', {
  isElectron: true,
  platform: process.platform,
  showNotification: (payload: DesktopNotificationPayload) =>
    ipcRenderer.invoke('hermes:notify', payload),
  onNotificationClick: (callback: (url: string) => void) => {
    const handler = (_event: Electron.IpcRendererEvent, url: string) => {
      callback(url)
    }
    ipcRenderer.on('hermes:notification-click', handler)
    return () => {
      ipcRenderer.removeListener('hermes:notification-click', handler)
    }
  },
})
