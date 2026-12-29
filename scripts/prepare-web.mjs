import { cpSync, existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { execSync } from 'node:child_process'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const ROOT_DIR = path.resolve(__dirname, '..')
const FRONTEND_DIR = path.join(ROOT_DIR, 'frontend')
const WEB_DIST_DIR = path.join(ROOT_DIR, 'web-dist')
const MOBILE_WWW_DIR = path.join(ROOT_DIR, 'mobile', 'www')

export const ENV_URLS = {
  prod: 'https://api.hermes.elysiummcz.qd.je',
  homolog: 'https://api-homolog.hermes.elysiummcz.qd.je',
  local: 'http://localhost:3000',
}

export const PUBLIC_WEB_URLS = {
  prod: 'https://hermes.elysiummcz.qd.je',
  homolog: 'https://homolog.hermes.elysiummcz.qd.je',
  local: 'http://localhost:5173',
}

/**
 * Resolve API, Socket.IO, and public web URLs for the target environment.
 */
export function resolveBuildUrls(env = process.env) {
  const target = env.HERMES_ENV && env.HERMES_ENV in ENV_URLS ? env.HERMES_ENV : 'prod'
  const fallbackUrl = ENV_URLS[target]
  const apiUrl = env.VITE_API_URL || fallbackUrl
  const socketUrl = env.VITE_SOCKET_URL || apiUrl
  const publicUrl = env.VITE_PUBLIC_URL || PUBLIC_WEB_URLS[target]
  return { target, apiUrl, socketUrl, publicUrl }
}

const NATIVE_ENTRY_REDIRECT_SCRIPT = `<script>
  ;(() => {
    const isLanding = (url) => {
      try {
        return new URL(String(url ?? ''), location.origin).pathname === '/'
      } catch {
        return false
      }
    }
    if (location.pathname === '/') {
      history.replaceState(null, '', '/login')
    }
    const wrapHistory = (method) => {
      const original = history[method].bind(history)
      history[method] = (state, title, url) => {
        if (url && isLanding(url)) {
          location.replace('/login')
          return
        }
        return original(state, title, url)
      }
    }
    wrapHistory('pushState')
    wrapHistory('replaceState')
    window.addEventListener('popstate', () => {
      if (location.pathname === '/') {
        location.replace('/login')
      }
    })
  })()
</script>`

const ANDROID_DISPLAY_MEDIA_POLYFILL = `<script>
  ;(() => {
    const cap = window.Capacitor
    if (!cap || typeof cap.isNativePlatform !== 'function' || !cap.isNativePlatform()) {
      return
    }
    const md = navigator.mediaDevices
    if (!md || typeof md.getDisplayMedia === 'function') {
      return
    }
    md.getDisplayMedia = async () => {
      const plugin = window.Capacitor?.Plugins?.ScreenShare
      if (!plugin) {
        throw new DOMException('ScreenShare plugin unavailable', 'NotSupportedError')
      }
      let size
      try {
        size = await plugin.startCapture()
      } catch (err) {
        throw new DOMException(String(err?.message || err || 'Permission denied'), 'NotAllowedError')
      }

      const canvas = document.createElement('canvas')
      canvas.width = size?.width || 720
      canvas.height = size?.height || 1280
      canvas.style.cssText =
        'position:fixed;bottom:0;right:0;width:2px;height:2px;opacity:0.05;pointer-events:none;z-index:9999;'
      document.body.appendChild(canvas)

      const ctx = canvas.getContext('2d')
      if (ctx) {
        ctx.fillStyle = '#121212'
        ctx.fillRect(0, 0, canvas.width, canvas.height)
      }

      const stream = canvas.captureStream(15)
      const videoTrack = stream.getVideoTracks()[0]
      let stopped = false
      let hasImage = false
      const img = new Image()
      img.onload = () => {
        if (!hasImage) {
          hasImage = true
          console.info('[HermesScreenShare] first frame drawn', canvas.width, canvas.height)
        }
        if (!stopped && ctx) {
          ctx.drawImage(img, 0, 0, canvas.width, canvas.height)
          videoTrack?.requestFrame?.()
        }
      }

      // Garante que o CanvasCaptureMediaStreamTrack receba frames contínuos no Android WebView.
      const pumpTimer = setInterval(() => {
        if (stopped || !ctx) return
        if (hasImage) {
          ctx.drawImage(img, 0, 0, canvas.width, canvas.height)
          videoTrack?.requestFrame?.()
        }
      }, 100)

      const frameHandle = await plugin.addListener('frame', (payload) => {
        if (!stopped && payload?.dataUrl) {
          img.src = payload.dataUrl
        }
      })

      // Áudio interno do celular (AudioPlaybackCapture, Android 10+): PCM16 mono 16 kHz -> MediaStreamTrack.
      let audioCtx = null
      let audioHandle = null
      if (size?.audio) {
        try {
          const AudioCtor = window.AudioContext || window.webkitAudioContext
          audioCtx = new AudioCtor({ sampleRate: 16000 })
          const dest = audioCtx.createMediaStreamDestination()
          let playHead = 0
          audioHandle = await plugin.addListener('audio', (payload) => {
            if (stopped || !audioCtx || !payload?.pcmBase64) return
            const bin = atob(payload.pcmBase64)
            const samples = bin.length >> 1
            if (!samples) return
            const buffer = audioCtx.createBuffer(1, samples, 16000)
            const channel = buffer.getChannelData(0)
            for (let i = 0; i < samples; i++) {
              let v = bin.charCodeAt(i * 2) | (bin.charCodeAt(i * 2 + 1) << 8)
              if (v & 0x8000) v -= 0x10000
              channel[i] = v / 32768
            }
            const node = audioCtx.createBufferSource()
            node.buffer = buffer
            node.connect(dest)
            const now = audioCtx.currentTime
            playHead = Math.max(playHead, now + 0.05)
            node.start(playHead)
            playHead += buffer.duration
          })
          void audioCtx.resume?.()
          const audioTrack = dest.stream.getAudioTracks()[0]
          if (audioTrack) {
            stream.addTrack(audioTrack)
          }
        } catch (err) {
          console.warn('[HermesScreenShare] audio capture unavailable', err)
        }
      }

      const cleanup = () => {
        if (stopped) return
        stopped = true
        clearInterval(pumpTimer)
        canvas.remove()
        void frameHandle?.remove?.()
        void audioHandle?.remove?.()
        void stopHandle?.remove?.()
        void audioCtx?.close?.()
        void plugin.stopCapture().catch(() => {})
      }

      const stopHandle = await plugin.addListener('stopped', () => {
        stream.getTracks().forEach((t) => t.stop())
      })

      stream.getTracks().forEach((track) => {
        const originalStop = track.stop.bind(track)
        track.stop = () => {
          cleanup()
          originalStop()
        }
      })

      return stream
    }
  })()
</script>`

/**
 * Injects native wrapper adjustments into index.html:
 * 1) Always open on /login (or /servers when authenticated) instead of landing page (/).
 * 2) Polyfill navigator.mediaDevices.getDisplayMedia on Capacitor Android using ScreenShare plugin.
 */
export function injectNativeLoginRedirect(html) {
  let result = html
  if (!result.includes("history.replaceState(null, '', '/login')")) {
    result = result.replace('<head>', `<head>\n    ${NATIVE_ENTRY_REDIRECT_SCRIPT}`)
  }
  if (!result.includes('ScreenShare plugin unavailable')) {
    result = result.replace('</body>', `    ${ANDROID_DISPLAY_MEDIA_POLYFILL}\n  </body>`)
  }
  return result
}

export function rewriteInviteOriginInJs(jsContent, publicUrl) {
  return jsContent.replaceAll('window.location.origin}/invite/', `${JSON.stringify(publicUrl)}}/invite/`)
}

function run(command, cwd, env = process.env) {
  execSync(command, { cwd, env, stdio: 'inherit' })
}

export function prepareWeb() {
  if (!existsSync(path.join(FRONTEND_DIR, 'package.json'))) {
    throw new Error(
      'Submódulo frontend/ não encontrado. Execute: git submodule update --init --recursive',
    )
  }

  const { target, apiUrl, socketUrl, publicUrl } = resolveBuildUrls()
  console.log(`[prepare-web] Ambiente: ${target} | API: ${apiUrl} | Socket: ${socketUrl} | Public: ${publicUrl}`)

  if (!existsSync(path.join(FRONTEND_DIR, 'node_modules'))) {
    console.log('[prepare-web] Instalando dependências do frontend...')
    run('npm install --no-audit --no-fund --no-package-lock', FRONTEND_DIR)
  }

  run('npm run build', FRONTEND_DIR, {
    ...process.env,
    VITE_API_URL: apiUrl,
    VITE_SOCKET_URL: socketUrl,
  })

  const frontendDist = path.join(FRONTEND_DIR, 'dist')
  rmSync(WEB_DIST_DIR, { recursive: true, force: true })
  mkdirSync(WEB_DIST_DIR, { recursive: true })
  cpSync(frontendDist, WEB_DIST_DIR, { recursive: true })

  const webIndex = path.join(WEB_DIST_DIR, 'index.html')
  writeFileSync(webIndex, injectNativeLoginRedirect(readFileSync(webIndex, 'utf8')))

  const assetsDir = path.join(WEB_DIST_DIR, 'assets')
  if (existsSync(assetsDir)) {
    for (const entry of readdirSync(assetsDir)) {
      if (entry.endsWith('.js')) {
        const assetPath = path.join(assetsDir, entry)
        const original = readFileSync(assetPath, 'utf8')
        const updated = rewriteInviteOriginInJs(original, publicUrl)
        if (updated !== original) {
          writeFileSync(assetPath, updated)
        }
      }
    }
  }

  rmSync(MOBILE_WWW_DIR, { recursive: true, force: true })
  mkdirSync(MOBILE_WWW_DIR, { recursive: true })
  cpSync(WEB_DIST_DIR, MOBILE_WWW_DIR, { recursive: true })

  console.log(`[prepare-web] Bundle copiado para ${WEB_DIST_DIR} e ${MOBILE_WWW_DIR}`)
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  prepareWeb()
}
