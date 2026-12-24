# AdvGuard 2

App Android nativa (Kotlin + Jetpack Compose) para andar de mota offroad, bicicleta ou trotinete:
gravar percursos, seguir percursos existentes e voltar para trás sem te perderes.

## Estado

**Passo 1 (atual):** gravação em segundo plano, mapa (OpenStreetMap, topográfico, satélite),
lista de percursos guardados no telemóvel e exportação para GPX.

Próximos passos: seguir um GPX com alarme de desvio, deteção de quedas com SMS e chamada,
e partilha de percursos e posições com amigos (Supabase).

## Sensores e análise das voltas

Com cada ponto GPS da volta fica guardado o que os sensores sentiram desde o ponto anterior:
a maior inclinação lateral, a subida/descida média, a pancada mais forte (em g) e a trepidação.
No ficheiro da volta são 4 colunas a mais no fim; as voltas antigas continuam a abrir.

Em **Percursos**, o ícone de gráfico abre a análise: gráficos ao longo do tempo, ligados entre si e ao mapa.
Passa o dedo num gráfico e o mapa mostra onde foi. A linha tracejada dos impactos é o limite da
deteção de quedas que tens escolhido em Segurança.

Para a inclinação bater certo, o telemóvel tem de ir no suporte e com o zero acertado
(toca no inclinómetro com a mota direita). As voltas do relógio e os GPX importados não têm estes dados.

## Altitude ao nível do mar

O GPS dá a altura em relação a um modelo matemático da Terra, que no Porto fica uns 55 m abaixo do nível
do mar. A app corrige isso com a tabela mundial EGM96, que vai dentro da APK (funciona sem internet).

O ficheiro de cada volta guarda sempre a altitude original do GPS; a correção é feita ao ler. Por isso as
voltas já gravadas, no telemóvel e no relógio, também aparecem certas. Os GPX importados ficam com a
altitude que trazem, porque pode já estar corrigida.

## Como obter a APK

Cada push compila a app no GitHub Actions. Abre o separador **Actions**, escolhe a última
execução de "Build APK" e descarrega o artefacto `AdvGuard-apk`. Lá dentro está o ficheiro
`.apk` para instalar no telemóvel.

## Relógio (Wear OS)

A pasta `wear/` é uma app à parte para relógios Wear OS (testada a pensar no Galaxy Watch 5 Pro e
Watch Ultra). Só faz duas coisas: **gravar** o percurso e **seguir** um percurso com alarme (vibração)
quando te afastas da linha. Tem também "Voltar ao início" pelo caminho que fizeste.

- **Bateria:** em Definições escolhes de quantos em quantos segundos o GPS dá uma posição
  (1, 3, 5, 10, 20 ou 30 s; por omissão 5 s, bom para andar a pé). Com o telemóvel por perto,
  o relógio pode usar a posição do telemóvel e poupar o seu GPS.
- **Percursos para seguir:** na app do telemóvel, Percursos ⋮ **Enviar para o relógio**.
- **Voltas gravadas no relógio:** ao parar, vão sozinhas para a lista do telemóvel (dá para desligar).

O GitHub Actions compila as duas APKs: `AdvGuard-apk` (telemóvel) e `AdvGuard-relogio-apk` (relógio).

### Instalar no relógio (adb por Wi-Fi)

1. No relógio: Definições > Acerca do relógio > Software > toca 7 vezes em "Versão do software"
   para ligar as Opções de programador.
2. Definições > Opções de programador: liga **Depuração ADB** e **Depurar por Wi-Fi**.
   O relógio e o PC têm de estar na mesma rede Wi-Fi.
3. Em "Depurar por Wi-Fi" toca em **Emparelhar novo dispositivo**: aparece um IP:porta e um código.
4. No PC (pasta `platform-tools` do Android SDK):
   ```
   adb pair IP:PORTA_DE_EMPARELHAR CODIGO
   adb connect IP:PORTA_QUE_APARECE_NO_ECRA_DEPURAR_POR_WIFI
   adb install -r AdvGuard-relogio.apk
   ```
5. Desliga "Depurar por Wi-Fi" no fim (gasta bateria).

## Estrutura

```
core/src/main/java/com/advguard/app/   código partilhado telemóvel + relógio
  data/                   pontos GPS, ficheiros dos percursos, GPX
  tracking/RouteFollower  contas do "estou na linha?" e "quanto falta?"
  sync/                   envio de percursos entre telemóvel e relógio
wear/src/main/java/com/advguard/wear/   app do relógio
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

### Pedido de ajuda
Um SMS só conta como enviado quando o telemóvel confirma que saiu. Sem rede, a app repete até sair
(durante 2 horas, com a gravação ligada) e volta a ligar quando houver rede. Com um auricular ligado a chamada
sai por ele; sem auricular, sai em alta voz. O volume vai para o máximo e, se o auricular ficar fora de alcance
a meio, a app pede alta voz (há telemóveis que não deixam; o registo diz se resultou). As horas de tudo ficam em Segurança > Registo dos pedidos de ajuda.

### Trajeto no SMS de queda
Corre `supabase/emergency.sql` uma vez no SQL Editor. Quando há uma queda e tens conta iniciada,
a app põe o trajeto feito até ali na nuvem e junta ao SMS um link `WEB_URL/?s=código`
(o `webUrl` está em `gradle.properties`). A página abre esse link sem login, com o trajeto,
o ponto da queda, navegação no Google Maps e o GPX para descarregar. O link dura 7 dias.

Para o botão "Instalar a app" da página funcionar, põe o APK na pasta do site com o nome `AdvGuard.apk`
(no IIS, o tipo MIME `.apk` = `application/vnd.android.package-archive`).
