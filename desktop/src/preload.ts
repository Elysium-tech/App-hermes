import { contextBridge } from 'electron'

contextBridge.exposeInMainWorld('hermesDesktop', {
  isElectron: true,
  platform: process.platform,
})
