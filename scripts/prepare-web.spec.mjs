import { describe, it, expect } from 'vitest'
import {
  ENV_URLS,
  PUBLIC_WEB_URLS,
  injectNativeLoginRedirect,
  resolveBuildUrls,
  rewriteInviteOriginInJs,
} from './prepare-web.mjs'

describe('resolveBuildUrls', () => {
  it('usa prod por padrão quando HERMES_ENV não é informado', () => {
    expect(resolveBuildUrls({})).toEqual({
      target: 'prod',
      apiUrl: ENV_URLS.prod,
      socketUrl: ENV_URLS.prod,
      publicUrl: PUBLIC_WEB_URLS.prod,
    })
  })

  it('usa homolog quando HERMES_ENV=homolog', () => {
    expect(resolveBuildUrls({ HERMES_ENV: 'homolog' })).toEqual({
      target: 'homolog',
      apiUrl: ENV_URLS.homolog,
      socketUrl: ENV_URLS.homolog,
      publicUrl: PUBLIC_WEB_URLS.homolog,
    })
  })

  it('permite sobrescrever via VITE_API_URL e VITE_SOCKET_URL', () => {
    expect(
      resolveBuildUrls({
        HERMES_ENV: 'homolog',
        VITE_API_URL: 'https://custom-api.test',
        VITE_SOCKET_URL: 'https://custom-ws.test',
      }),
    ).toEqual({
      target: 'homolog',
      apiUrl: 'https://custom-api.test',
      socketUrl: 'https://custom-ws.test',
      publicUrl: PUBLIC_WEB_URLS.homolog,
    })
  })
})

describe('rewriteInviteOriginInJs', () => {
  it('substitui window.location.origin em links /invite/ pela URL pública', () => {
    const input = 'a=`${window.location.origin}/invite/${e.token}`'
    expect(rewriteInviteOriginInJs(input, 'https://hermes.elysiummcz.qd.je')).toBe(
      'a=`${"https://hermes.elysiummcz.qd.je"}/invite/${e.token}`',
    )
  })
})

describe('injectNativeLoginRedirect', () => {
  it('injeta redirect de / para /login e polyfill getDisplayMedia de forma idempotente', () => {
    const html = '<!doctype html><html><head><title>Hermes</title></head><body></body></html>'
    const once = injectNativeLoginRedirect(html)
    expect(once).toContain("history.replaceState(null, '', '/login')")
    expect(once).toContain('md.getDisplayMedia')
    expect(injectNativeLoginRedirect(once)).toBe(once)
  })
})
