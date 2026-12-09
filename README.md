# LuBrowser

Navegador Android com o motor **GeckoView** (o mesmo do Firefox), compilado pelo GitHub Actions.

## Como usar
1. Suba esta pasta inteira para um repositório no GitHub (branch `main`).
2. O Actions roda sozinho a cada push (aba **Actions**). Em ~5-10 min o APK aparece em **Releases**.
3. Baixe o `.apk` no celular e instale.

## O que já vem
- Abas, abas privadas, favoritos, histórico, downloads, localizar na página
- Modo desktop, tela cheia de vídeo, compartilhar, copiar link, ver código-fonte
- Upload de arquivos, listas de seleção, alertas, permissões (localização, câmera, microfone)
- Modo somente HTTPS, proteção contra rastreamento, `about:config` liberado
- Extensões embutidas: **uBlock Origin**, I still don't care about cookies, ClearURLs,
  SponsorBlock, Return YouTube Dislike, Decentraleyes
- Restaura as abas ao reabrir; pode ser definido como navegador padrão

## Sem ficar atualizando
- Toda segunda-feira o Actions baixa as extensões mais novas e publica uma Release nova.
- O app verifica sozinho se há versão nova (precisa de repositório **público**) e oferece baixar.
- Para trocar/adicionar extensões: edite a lista `EXTS` em `scripts/fetch-extensions.sh`.
- Para atualizar o GeckoView: Actions → Build APK → Run workflow → marque "gecko_latest".

## Observações
- A chave de assinatura (`app/release.keystore`) está no repositório de propósito: assim todo
  APK novo instala por cima do anterior. Se publicar para outras pessoas, troque por uma sua.
- O APK é só arm64 (quase todos os celulares atuais).
- Nome/pacote: `com.lu.browser` em `app/build.gradle.kts` e `strings.xml`.
