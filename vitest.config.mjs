import { defineConfig } from 'vitest/config'

export default defineConfig({
  test: {
    include: ['scripts/**/*.spec.{js,mjs,ts}'],
    exclude: ['frontend/**', 'desktop/**', 'mobile/**', 'node_modules/**'],
  },
})
