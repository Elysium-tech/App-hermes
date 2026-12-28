import { cpSync, existsSync, mkdirSync, rmSync } from 'node:fs'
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

/**
 * Resolve API and Socket.IO URLs for the target environment.
 * Explicit `VITE_API_URL` / `VITE_SOCKET_URL` override `HERMES_ENV`.
 */
export function resolveBuildUrls(env = process.env) {
  const target = env.HERMES_ENV && env.HERMES_ENV in ENV_URLS ? env.HERMES_ENV : 'prod'
  const fallbackUrl = ENV_URLS[target]
  const apiUrl = env.VITE_API_URL || fallbackUrl
  const socketUrl = env.VITE_SOCKET_URL || apiUrl
  return { target, apiUrl, socketUrl }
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

  const { target, apiUrl, socketUrl } = resolveBuildUrls()
  console.log(`[prepare-web] Ambiente: ${target} | API: ${apiUrl} | Socket: ${socketUrl}`)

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

  rmSync(MOBILE_WWW_DIR, { recursive: true, force: true })
  mkdirSync(MOBILE_WWW_DIR, { recursive: true })
  cpSync(frontendDist, MOBILE_WWW_DIR, { recursive: true })

  console.log(`[prepare-web] Bundle copiado para ${WEB_DIST_DIR} e ${MOBILE_WWW_DIR}`)
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  prepareWeb()
}
