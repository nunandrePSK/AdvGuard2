# AdvGuard 2

App Android nativa (Kotlin + Jetpack Compose) para andar de mota offroad, bicicleta ou trotinete:
gravar percursos, seguir percursos existentes e voltar para trás sem te perderes.

## Estado

**Passo 1 (atual):** gravação em segundo plano, mapa (OpenStreetMap, topográfico, satélite),
lista de percursos guardados no telemóvel e exportação para GPX.

Próximos passos: seguir um GPX com alarme de desvio, deteção de quedas com SMS e chamada,
e partilha de percursos e posições com amigos (Supabase).

## Como obter a APK

Cada push compila a app no GitHub Actions. Abre o separador **Actions**, escolhe a última
execução de "Build APK" e descarrega o artefacto `AdvGuard-apk`. Lá dentro está o ficheiro
`.apk` para instalar no telemóvel.

## Estrutura

```
app/src/main/java/com/advguard/app/
  AdvGuardApp.kt          arranque da app (MapLibre, canal de notificações)
  MainActivity.kt         ecrã principal, permissões, navegação
  data/                   pontos GPS, gravação em ficheiro, exportação GPX
  tracking/               serviço que grava o GPS com o ecrã desligado
  ui/                     mapa (MapLibre) e ecrãs em Compose
```

Para abrir no Android Studio: File > Open e escolhe esta pasta.

## Nuvem (Supabase)

1. Cria um projeto em supabase.com e, no SQL Editor, corre `supabase/schema.sql`.
2. Em `gradle.properties`, preenche `supabaseUrl` e `supabaseKey` (a *publishable key*, nunca a secreta).
3. Em `web/index.html`, preenche as mesmas duas linhas e abre o ficheiro no browser para ver as voltas e os amigos no PC.

Em Authentication > Sign In / Providers podes desligar "Confirm email" para as contas ficarem ativas logo.

### Trajeto no SMS de queda
Corre `supabase/emergency.sql` uma vez no SQL Editor. Quando há uma queda e tens conta iniciada,
a app põe o trajeto feito até ali na nuvem e junta ao SMS um link `WEB_URL/?s=código`
(o `webUrl` está em `gradle.properties`). A página abre esse link sem login, com o trajeto,
o ponto da queda, navegação no Google Maps e o GPX para descarregar. O link dura 7 dias.

Para o botão "Instalar a app" da página funcionar, põe o APK na pasta do site com o nome `AdvGuard.apk`
(no IIS, o tipo MIME `.apk` = `application/vnd.android.package-archive`).
