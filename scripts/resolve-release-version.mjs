import { fileURLToPath } from 'node:url'

/**
 * Resolve the semantic version and GitHub Release tag for Hermes builds.
 * Keeps desktop (AppImage/NSIS), Android, and GitHub Release tags in sync.
 */
export function resolveReleaseVersion(input = {}) {
  const ref = String(input.ref ?? process.env.GITHUB_REF ?? '')
  const refName = String(input.refName ?? process.env.GITHUB_REF_NAME ?? '')
  const env = String(input.env ?? process.env.HERMES_ENV ?? 'prod')
  const rawRunNumber = String(input.runNumber ?? process.env.GITHUB_RUN_NUMBER ?? '1').trim()
  const runNumber = /^\d+$/.test(rawRunNumber) ? rawRunNumber : '1'

  if (ref.startsWith('refs/tags/v') && refName) {
    return {
      tag: refName,
      version: refName.replace(/^v/, ''),
    }
  }

  const version = env === 'homolog' ? `0.1.${runNumber}-homolog` : `0.1.${runNumber}`
  return {
    version,
    tag: `v${version}`,
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const { version, tag } = resolveReleaseVersion()
  process.stdout.write(`hermes_version=${version}\nrelease_tag=${tag}\n`)
}
