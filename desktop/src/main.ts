import {
  app,
  BrowserWindow,
  desktopCapturer,
  ipcMain,
  Menu,
  nativeImage,
  net,
  Notification,
  protocol,
  session,
  shell,
  Tray,
} from 'electron'
import { existsSync, statSync } from 'node:fs'
import path from 'node:path'
import { pathToFileURL } from 'node:url'

const APP_SCHEME = 'app'
const APP_HOST = 'hermes'
const APP_ORIGIN = `${APP_SCHEME}://${APP_HOST}`
const DEEP_LINK_SCHEME = 'hermes://'

let mainWindow: BrowserWindow | null = null
let tray: Tray | null = null
let isQuitting = false
let pendingDeepLinkRoute: string | null = extractDeepLinkRouteFromArgv(process.argv)

function extractDeepLinkRoute(rawUrl: string): string | null {
  if (!rawUrl.startsWith(DEEP_LINK_SCHEME)) return null
  try {
    const parsed = new URL(rawUrl)
    // hermes://invite/<token> -> host = "invite", pathname = "/<token>"
    if (parsed.host === 'invite' && parsed.pathname && parsed.pathname !== '/') {
      return `/invite${parsed.pathname}${parsed.search}`
    }
    if (parsed.pathname.startsWith('/invite/')) {
      return `${parsed.pathname}${parsed.search}`
    }
  } catch {
    return null
  }
  return null
}

function extractDeepLinkRouteFromArgv(argv: string[]): string | null {
  for (const arg of argv) {
    const route = extractDeepLinkRoute(arg)
    if (route) return route
  }
  return null
}

function navigateToDeepLink(route: string): void {
  if (!mainWindow) {
    pendingDeepLinkRoute = route
    return
  }
  if (mainWindow.isMinimized()) mainWindow.restore()
  mainWindow.focus()
  void mainWindow.loadURL(`${APP_ORIGIN}${route}`)
}

if (!app.isPackaged) {
  app.setName('Hermes')
}
if (process.platform === 'linux') {
  // Usa Wayland nativo no Fedora/GNOME quando disponível, evitando o ícone genérico do X11/XWayland.
  app.commandLine.appendSwitch('ozone-platform-hint', 'auto')
}

const gotSingleInstanceLock = app.requestSingleInstanceLock()
if (!gotSingleInstanceLock) {
  app.quit()
} else {
  app.on('second-instance', (_event, argv) => {
    const route = extractDeepLinkRouteFromArgv(argv)
    if (route) {
      navigateToDeepLink(route)
    } else if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore()
      mainWindow.focus()
    }
  })
}

app.on('open-url', (event, rawUrl) => {
  event.preventDefault()
  const route = extractDeepLinkRoute(rawUrl)
  if (route) {
    navigateToDeepLink(route)
  }
})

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
    title: APP_DISPLAY_NAME,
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

  win.webContents.setWindowOpenHandler(({ url, frameName }) => {
    if (frameName === 'hermes-pip' || url === '' || url === 'about:blank') {
      return {
        action: 'allow',
        overrideBrowserWindowOptions: {
          width: 420,
          height: 260,
          minWidth: 280,
          minHeight: 180,
          alwaysOnTop: true,
          autoHideMenuBar: true,
          title: `${APP_DISPLAY_NAME} — Miniplayer`,
          backgroundColor: '#0a0a0a',
          icon: nativeImage.createFromPath(iconPath),
        },
      }
    }
    if (url.startsWith('https://') || url.startsWith('http://')) {
      void shell.openExternal(url)
    }
    return { action: 'deny' }
  })

  win.webContents.on('did-create-window', (childWin, details) => {
    if (details.frameName === 'hermes-pip') {
      childWin.removeMenu()
      childWin.setAlwaysOnTop(true, 'floating')
    }
  })

  const initialRoute = pendingDeepLinkRoute ?? '/login'
  pendingDeepLinkRoute = null
  mainWindow = win
  win.on('close', (event) => {
    if (!isQuitting && tray) {
      event.preventDefault()
      win.hide()
    }
  })
  win.on('closed', () => {
    if (mainWindow === win) mainWindow = null
  })
  void win.loadURL(`${APP_ORIGIN}${initialRoute}`)
  return win
}

const APP_DISPLAY_NAME = app.isPackaged ? app.getName() : 'Hermes'

function showMainWindow(): void {
  if (!mainWindow) {
    createMainWindow()
    return
  }
  if (mainWindow.isMinimized()) mainWindow.restore()
  mainWindow.show()
  mainWindow.focus()
}

function createTray(): void {
  try {
    const iconPath = path.resolve(__dirname, '../build/icon.png')
    const icon = nativeImage.createFromPath(iconPath).resize({ width: 16, height: 16 })
    tray = new Tray(icon)
    tray.setToolTip(APP_DISPLAY_NAME)
    tray.setContextMenu(
      Menu.buildFromTemplate([
        { label: `Abrir ${APP_DISPLAY_NAME}`, click: () => showMainWindow() },
        { type: 'separator' },
        {
          label: 'Sair',
          click: () => {
            isQuitting = true
            app.quit()
          },
        },
      ]),
    )
    tray.on('click', () => showMainWindow())
  } catch {
    tray = null
  }
}

async function resolveNotificationIcon(avatarUrl?: string | null): Promise<Electron.NativeImage> {
  const fallback = nativeImage.createFromPath(path.resolve(__dirname, '../build/icon.png'))
  if (!avatarUrl || (!avatarUrl.startsWith('https://') && !avatarUrl.startsWith('http://'))) {
    return fallback
  }
  try {
    const controller = new AbortController()
    const timeout = setTimeout(() => controller.abort(), 2500)
    const response = await net.fetch(avatarUrl, { signal: controller.signal })
    clearTimeout(timeout)
    if (!response.ok) return fallback
    const buffer = Buffer.from(await response.arrayBuffer())
    const img = nativeImage.createFromBuffer(buffer)
    return img.isEmpty() ? fallback : img
  } catch {
    return fallback
  }
}

function registerNotificationIpc(): void {
  ipcMain.handle(
    'hermes:notify',
    async (
      _event,
      payload: {
        authorDisplayName?: string
        channelName?: string
        authorAvatarUrl?: string | null
        content?: string
        kind?: string
        url?: string
      },
    ) => {
      if (!Notification.isSupported()) return
      const author = payload?.authorDisplayName || 'Hermes'
      const title = payload?.channelName ? `${author} em #${payload.channelName}` : author
      const body =
        payload?.kind === 'AUDIO'
          ? 'Enviou uma mensagem de áudio'
          : payload?.content || 'Nova mensagem'
      const icon = await resolveNotificationIcon(payload?.authorAvatarUrl)
      const notification = new Notification({ title, body, icon })
      notification.on('click', () => {
        showMainWindow()
        if (payload?.url && mainWindow) {
          mainWindow.webContents.send('hermes:notification-click', payload.url)
        }
      })
      notification.show()
    },
  )
}

app.on('before-quit', () => {
  isQuitting = true
})

app.whenReady().then(() => {
  Menu.setApplicationMenu(null)
  app.setAsDefaultProtocolClient('hermes')
  const webDistDir = resolveWebDistDir()

  protocol.handle(APP_SCHEME, (request) => {
    const filePath = resolveSafeAssetPath(webDistDir, request.url)
    return net.fetch(pathToFileURL(filePath).toString())
  })

  configurePermissions()
  registerNotificationIpc()
  createTray()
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
