import { app, BrowserWindow, desktopCapturer, Menu, nativeImage, net, protocol, session, shell } from 'electron'
import { existsSync, statSync } from 'node:fs'
import path from 'node:path'
import { pathToFileURL } from 'node:url'

const APP_SCHEME = 'app'
const APP_HOST = 'hermes'
const APP_ORIGIN = `${APP_SCHEME}://${APP_HOST}`

app.setName('Hermes')
if (process.platform === 'linux') {
  // Usa Wayland nativo no Fedora/GNOME quando disponível, evitando o ícone genérico do X11/XWayland.
  app.commandLine.appendSwitch('ozone-platform-hint', 'auto')
}

// Deve ser registrado antes do evento 'ready' para habilitar localStorage, Fetch e WebRTC.
protocol.registerSchemesAsPrivileged([
  {
    scheme: APP_SCHEME,
    privileges: {
      standard: true,
      secure: true,
      supportFetchAPI: true,
      corsEnabled: true,
      stream: true,
    },
  },
])

function resolveWebDistDir(): string {
  if (app.isPackaged) {
    return path.join(process.resourcesPath, 'web-dist')
  }
  return path.resolve(__dirname, '../../web-dist')
}

function resolveSafeAssetPath(webDistDir: string, requestUrl: string): string {
  const url = new URL(requestUrl)
  const decodedPath = decodeURIComponent(url.pathname)
  const relativePath = decodedPath.replace(/^\/+/, '') || 'index.html'
  const candidate = path.resolve(webDistDir, relativePath)

  // Impede path traversal fora de web-dist e faz fallback SPA para Vue Router (createWebHistory).
  const isInsideDist = candidate.startsWith(webDistDir + path.sep) || candidate === webDistDir
  if (isInsideDist && existsSync(candidate) && statSync(candidate).isFile()) {
    return candidate
  }

  return path.join(webDistDir, 'index.html')
}

function configurePermissions(): void {
  const allowedPermissions = new Set(['media', 'display-capture', 'notifications', 'clipboard-sanitized-write'])

  session.defaultSession.setPermissionRequestHandler((webContents, permission, callback) => {
    const origin = webContents.getURL()
    const isTrustedOrigin = origin.startsWith(APP_ORIGIN)
    callback(isTrustedOrigin && allowedPermissions.has(permission))
  })

  // Habilita navigator.mediaDevices.getDisplayMedia() no Linux e Windows via desktopCapturer.
  session.defaultSession.setDisplayMediaRequestHandler(async (_request, callback) => {
    try {
      const sources = await desktopCapturer.getSources({ types: ['screen', 'window'] })
      const primary = sources[0]
      if (!primary) {
        callback({})
        return
      }
      callback({ video: primary })
    } catch {
      callback({})
    }
  })
}

function createMainWindow(): BrowserWindow {
  const iconPath = path.resolve(__dirname, '../build/icon.png')
  const win = new BrowserWindow({
    width: 1280,
    height: 820,
    minWidth: 960,
    minHeight: 620,
    title: 'Hermes',
    autoHideMenuBar: true,
    backgroundColor: '#0f1115',
    icon: nativeImage.createFromPath(iconPath),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  })

  win.removeMenu()

  win.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('https://') || url.startsWith('http://')) {
      void shell.openExternal(url)
    }
    return { action: 'deny' }
  })

  void win.loadURL(`${APP_ORIGIN}/login`)
  return win
}

app.whenReady().then(() => {
  Menu.setApplicationMenu(null)
  const webDistDir = resolveWebDistDir()

  protocol.handle(APP_SCHEME, (request) => {
    const filePath = resolveSafeAssetPath(webDistDir, request.url)
    return net.fetch(pathToFileURL(filePath).toString())
  })

  configurePermissions()
  createMainWindow()

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) {
      createMainWindow()
    }
  })
})

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') {
    app.quit()
  }
})
