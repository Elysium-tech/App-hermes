# App-hermes

Cliente multiplataforma oficial do **Hermes** (Elysium-tech) empacotando o [`Frontend-hermes`](https://github.com/Elysium-tech/Frontend-hermes) para:
- **Linux**: `.AppImage` (Electron)
- **Windows**: `.exe` instalador NSIS (Electron)
- **Android**: `.apk` (Capacitor)

## Arquitetura

- `frontend/` — Submódulo git apontando para `Elysium-tech/Frontend-hermes` (sem duplicação de código).
- `desktop/` — Wrapper Electron com protocolo customizado `app://hermes` (compatível com `createWebHistory` e `localStorage`) e handler `desktopCapturer` para compartilhamento de tela (`getDisplayMedia`).
- `mobile/` — Wrapper Capacitor (`https://localhost`) com projeto Android Gradle configurado para permissões de microfone/câmera em chamadas WebRTC.
- `scripts/prepare-web.mjs` — Compila `frontend/` para o ambiente alvo (`prod`, `homolog`, `local`) e distribui o `dist/` para `web-dist/` e `mobile/www/`.

## Uso Local

```bash
# 1. Instalar dependências raiz, desktop e mobile
npm install
npm --prefix desktop install
npm --prefix mobile install

# 2. Buildar frontend (homolog, prod ou local) e testar Desktop em dev
HERMES_ENV=homolog npm run dev:desktop

# 3. Gerar AppImage no Linux
HERMES_ENV=prod npm run pack:linux

# 4. Gerar .exe no Windows (ou via CI windows-latest)
HERMES_ENV=prod npm run pack:win

# 5. Sincronizar e gerar APK Android (requer JDK 21 + Android SDK)
HERMES_ENV=prod npm run build:android:debug
```

## CI/CD

O workflow [`.github/workflows/release-builds.yml`](.github/workflows/release-builds.yml) compila em paralelo:
- `ubuntu-latest` → `.AppImage`
- `windows-latest` → `.exe`
- `ubuntu-latest` (Java 21 + Android SDK) → `.apk`

Em pushes para `main` ou tags `v*`, os 3 binários são anexados automaticamente a uma **GitHub Release**.
