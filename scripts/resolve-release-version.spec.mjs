import { describe, expect, it } from 'vitest'
import { resolveReleaseVersion } from './resolve-release-version.mjs'

describe('resolveReleaseVersion', () => {
  it('gera versão e tag de produção baseadas no runNumber', () => {
    expect(
      resolveReleaseVersion({
        ref: 'refs/heads/main',
        refName: 'main',
        env: 'prod',
        runNumber: '42',
      }),
    ).toEqual({
      version: '0.1.42',
      tag: 'v0.1.42',
    })
  })

  it('gera versão e tag de homolog com sufixo -homolog', () => {
    expect(
      resolveReleaseVersion({
        ref: 'refs/heads/homolog',
        refName: 'homolog',
        env: 'homolog',
        runNumber: '42',
      }),
    ).toEqual({
      version: '0.1.42-homolog',
      tag: 'v0.1.42-homolog',
    })
  })

  it('respeita tags explícitas refs/tags/v*', () => {
    expect(
      resolveReleaseVersion({
        ref: 'refs/tags/v0.2.0',
        refName: 'v0.2.0',
        env: 'prod',
        runNumber: '99',
      }),
    ).toEqual({
      version: '0.2.0',
      tag: 'v0.2.0',
    })
  })
})
